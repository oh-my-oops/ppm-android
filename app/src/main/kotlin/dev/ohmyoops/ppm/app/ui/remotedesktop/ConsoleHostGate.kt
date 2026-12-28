package dev.ohmyoops.ppm.app.ui.remotedesktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.SettingsButton
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.consoleHostPathUsed
import dev.ohmyoops.ppm.client.consoleHostStatus
import dev.ohmyoops.ppm.client.probeConsoleHostPage
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.remotedesktop.AppPathChoice
import dev.ohmyoops.ppm.state.remotedesktop.AppPathInput
import dev.ohmyoops.ppm.state.remotedesktop.CONSOLE_HOST_BROWSER_TEXT
import dev.ohmyoops.ppm.state.remotedesktop.CONSOLE_HOST_DIRECT_PROBE_MS
import dev.ohmyoops.ppm.state.remotedesktop.ConsoleHostOverview
import dev.ohmyoops.ppm.state.remotedesktop.chooseAppPath
import dev.ohmyoops.ppm.state.remotedesktop.consoleHostBlockedText
import dev.ohmyoops.ppm.state.remotedesktop.consoleHostProbeOrigin
import dev.ohmyoops.ppm.state.remotedesktop.consoleHostStripLabel
import dev.ohmyoops.ppm.state.remotedesktop.isStablePasskeyHost
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.coroutineScope

/*
 * PPM's Remote Desktop box (`console-host-container.tsx`, `use-console-host-path.ts`): before the old
 * viewer, ask PPM whether the Console Host service runs on the machine, and pick the way in. With no
 * service (another platform, not installed, switched off, or a PPM older than the service) it is the
 * old Remote Desktop, exactly as before. With the service on, every opening starts on PPM's own
 * viewer (the ordinary door), without probing the service. The service's ways in are used only after
 * "Unlock admin screens", which has a way back, or when that viewer cannot work at all. Both of those
 * ways need a passkey bound to a web address, which this app cannot use, so the app hands the person
 * to the browser where it can (the service's own page when this device reaches it over Tailscale)
 * and otherwise says why it cannot open.
 */

/** One opening's outcome: the choice, the service's page when it answered, and whether PPM has the route at all. */
internal data class ConsoleHostDecision(
    val choice: AppPathChoice,
    val origin: String?,
    val routeKnown: Boolean,
    /** The service is on, so PPM's own viewer may offer "Unlock admin screens". */
    val adminAvailable: Boolean = false,
)

private val LEGACY_NO_SERVER = ConsoleHostDecision(AppPathChoice("legacy", "no-service-here", false), null, routeKnown = false)

/**
 * Reads the status, tries the service's page for up to [CONSOLE_HOST_DIRECT_PROBE_MS], and decides.
 * [probe] is the reachability check, swapped in tests.
 */
internal suspend fun decideConsoleHostPath(
    api: ApiClient,
    probe: suspend (String) -> Boolean = { probeConsoleHostPage(it, CONSOLE_HOST_DIRECT_PROBE_MS) },
    adminDoor: Boolean = false,
    ordinaryUnavailable: Boolean = false,
): ConsoleHostDecision {
    val status = try {
        ConsoleHostOverview.from(api.consoleHostStatus())
    } catch (e: CancellationException) {
        throw e
    } catch (e: PpmError.OutdatedServer) {
        return LEGACY_NO_SERVER
    } catch (e: PpmError.Server) {
        // A PPM from before the service has no such route: the old Remote Desktop, nothing to count.
        if (e.status == 404) return LEGACY_NO_SERVER
        null
    } catch (_: Exception) {
        null
    }
    // `UNKNOWN` of `useConsoleHostPath`: an unreadable status takes the old path and is counted.
    val overview = status ?: ConsoleHostOverview(supported = true, service = "error")
    // PPM's own viewer needs no page of the service's: nothing to try.
    val origin = if (adminDoor || ordinaryUnavailable) consoleHostProbeOrigin(overview) else null
    val ready = origin?.let { probe(it) }
    val choice = chooseAppPath(
        AppPathInput(
            supported = overview.supported,
            service = overview.service,
            directReady = ready,
            secureServer = api.baseUrl.isHttps,
            stableHost = isStablePasskeyHost(api.baseUrl.host),
            relayEnabled = overview.relayEnabled,
            adminDoor = adminDoor,
            ordinaryUnavailable = ordinaryUnavailable,
            relayCapped = overview.relayRights == "user",
        ),
    )
    return ConsoleHostDecision(
        choice,
        origin.takeIf { ready == true },
        routeKnown = true,
        adminAvailable = overview.supported && overview.service == "on",
    )
}

@Composable
internal fun ConsoleHostGate(
    model: AppModel,
    onClose: () -> Unit,
    probe: suspend (String) -> Boolean = { probeConsoleHostPage(it, CONSOLE_HOST_DIRECT_PROBE_MS) },
    legacy: @Composable () -> Unit,
) {
    val api = model.api
    var attempt by remember { mutableIntStateOf(0) }
    // With no server there is nothing to ask: straight to the old path, with no flash of "Connecting…".
    var decision by remember(api) { mutableStateOf(if (api == null) LEGACY_NO_SERVER else null) }

    // Every opening starts on PPM's own viewer.
    var adminDoor by remember(api) { mutableStateOf(false) }
    var ordinaryUnavailable by remember(api) { mutableStateOf(false) }

    LaunchedEffect(api, attempt, adminDoor, ordinaryUnavailable) {
        val client = api ?: return@LaunchedEffect
        decision = null
        val decided = decideConsoleHostPath(client, probe, adminDoor, ordinaryUnavailable)
        decision = decided
        if (decided.routeKnown) {
            // One report per decision; a failed report never blocks the viewer.
            coroutineScope {
                launch {
                    runCatching {
                        val choice = decided.choice
                        client.consoleHostPathUsed(choice.path, choice.countedAs ?: choice.reason, choice.fallback)
                    }
                }
            }
        }
    }

    val current = decision
    if (current?.choice?.path == "legacy") {
        val doors = remember(current.adminAvailable) {
            if (current.adminAvailable) {
                RemoteDesktopDoors(unlockAdmin = { adminDoor = true }, viewerCannotWork = { ordinaryUnavailable = true })
            } else {
                RemoteDesktopDoors()
            }
        }
        CompositionLocalProvider(LocalRemoteDesktopDoors provides doors, content = legacy)
        return
    }
    ConsoleHostShell(
        choice = current?.choice,
        origin = current?.origin,
        serverUrl = api?.baseUrl?.toString(),
        onClose = onClose,
        // A viewer that failed once gets another try: one bad read must not keep it closed.
        onRetry = { ordinaryUnavailable = false; attempt++ },
        onBack = if (adminDoor) ({ adminDoor = false }) else null,
    )
}

/** Everything outside the old path: PPM's strip, then what the box says. */
@Composable
internal fun ConsoleHostShell(
    choice: AppPathChoice?,
    origin: String?,
    serverUrl: String?,
    onClose: () -> Unit,
    onRetry: () -> Unit,
    onBack: (() -> Unit)? = null,
) {
    val uri = LocalUriHandler.current
    Column(Modifier.fillMaxSize().background(Color.Black).testTag("console-host-shell")) {
        ConsoleHostStrip(consoleHostStripLabel(choice), onClose, onBack)
        Box(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp).testTag("console-host-container"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.widthIn(max = 384.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val text = ppmText(13f, lineHeight = 19f).copy(color = Color.White, textAlign = TextAlign.Center)
                when {
                    choice == null -> {
                        PpmIcon(ProductIcon.Loader2, 24.dp, Color.White.copy(alpha = 0.7f), spinning = true)
                        BasicText("Connecting…", style = text)
                    }
                    choice.path == "direct-window" && origin != null -> {
                        BasicText(CONSOLE_HOST_BROWSER_TEXT, Modifier.testTag("console-host-browser-text"), style = text)
                        SettingsButton(
                            "Open Remote Desktop",
                            primary = true,
                            modifier = Modifier.testTag("console-host-open-window"),
                            onClick = { runCatching { uri.openUri(origin) } },
                        )
                    }
                    else -> {
                        PpmIcon(ProductIcon.MonitorX, 24.dp, Color.White.copy(alpha = 0.7f))
                        BasicText(consoleHostBlockedText(choice.reason), Modifier.testTag("console-host-blocked"), style = text)
                        if (choice.reason == "relay-needs-browser" && serverUrl != null) {
                            SettingsButton(
                                "Open PPM in browser",
                                primary = true,
                                modifier = Modifier.testTag("console-host-open-ppm"),
                                onClick = { runCatching { uri.openUri(serverUrl) } },
                            )
                        }
                        SettingsButton("Try again", modifier = Modifier.testTag("console-host-retry"), onClick = onRetry)
                    }
                }
            }
        }
    }
}

/**
 * `ConsoleHostBar`: which way the box goes, and on a phone the only way to close it (the tablet's tab
 * or window has its own). The web's "…" menu (files, restart) belongs to a session, which the app never runs.
 */
@Composable
private fun ConsoleHostStrip(label: String, onClose: () -> Unit, onBack: (() -> Unit)?) {
    val mobile = LocalPpmMobile.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (mobile) 44.dp else 28.dp)
            .background(Color(0xFF171717))
            .padding(start = 8.dp, end = if (mobile) 0.dp else 8.dp)
            .testTag("console-host-bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onBack != null) {
            // Text, because an arrow alone does not say back to what.
            Box(
                Modifier
                    .height(if (mobile) 36.dp else 24.dp)
                    .ppmClickable(shape = RoundedCornerShape(50), onClickLabel = "Back to normal view", onClick = onBack)
                    .background(Color.White.copy(alpha = 0.1f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp)
                    .testTag("console-host-back"),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("← Back to normal view", style = ppmText(11.5f).copy(color = Color.White), maxLines = 1)
            }
        }
        BasicText(
            label,
            Modifier.weight(1f),
            style = ppmText(11.5f).copy(color = Color.White.copy(alpha = 0.8f)),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (mobile) {
            Box(
                Modifier
                    .size(44.dp)
                    .ppmClickable(shape = RoundedCornerShape(6.dp), onClickLabel = "Close Remote Desktop", onClick = onClose)
                    .semantics { contentDescription = "Close Remote Desktop" }
                    .testTag("console-host-close"),
                contentAlignment = Alignment.Center,
            ) {
                PpmIcon(ProductIcon.X, 16.dp, Color.White.copy(alpha = 0.8f))
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.10f)))
}
