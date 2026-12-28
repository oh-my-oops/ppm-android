package dev.ohmyoops.ppm.app.ui.remotedesktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.Separator
import dev.ohmyoops.ppm.app.ui.SettingsButton
import dev.ohmyoops.ppm.app.ui.SettingsSectionTitle
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.consoleHostOff
import dev.ohmyoops.ppm.client.consoleHostStatus
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.remotedesktop.AdminUnlockState
import dev.ohmyoops.ppm.state.remotedesktop.CONSOLE_HOST_DESCRIPTION
import dev.ohmyoops.ppm.state.remotedesktop.CONSOLE_HOST_TITLE
import dev.ohmyoops.ppm.state.remotedesktop.ConsoleHostOverview
import dev.ohmyoops.ppm.state.remotedesktop.consoleHostFacts
import dev.ohmyoops.ppm.state.remotedesktop.consoleHostServiceLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/*
 * Settings → Remote Desktop → the Console Host service (`console-host-settings-section.tsx`): its state,
 * versions, addresses, lockout and how recent openings went, and the emergency off. Installing, switching
 * back on and removing need an administrator, so the pane shows the commands instead of buttons.
 * Not here: the web's "Restart machine", which the server offers only to PPM's own page. A PPM from
 * before the service (no such route) shows nothing.
 */

/** What the section knows: still reading, read, the route missing (hidden), or unreadable. */
internal sealed interface ConsoleHostSettingsLoad {
    data object Reading : ConsoleHostSettingsLoad
    data object NoRoute : ConsoleHostSettingsLoad
    data object Failed : ConsoleHostSettingsLoad
    data class Read(val status: ConsoleHostOverview) : ConsoleHostSettingsLoad
}

@Composable
internal fun ConsoleHostSettingsSection(model: AppModel) {
    val api = model.api ?: return
    val scope = rememberCoroutineScope()
    var load by remember(api) { mutableStateOf<ConsoleHostSettingsLoad>(ConsoleHostSettingsLoad.Reading) }
    var confirming by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    suspend fun reload() {
        load = try {
            ConsoleHostOverview.from(api.consoleHostStatus())?.let { ConsoleHostSettingsLoad.Read(it) } ?: ConsoleHostSettingsLoad.Failed
        } catch (e: CancellationException) {
            throw e
        } catch (_: PpmError.OutdatedServer) {
            ConsoleHostSettingsLoad.NoRoute
        } catch (e: PpmError.Server) {
            if (e.status == 404) ConsoleHostSettingsLoad.NoRoute else ConsoleHostSettingsLoad.Failed
        } catch (_: Exception) {
            ConsoleHostSettingsLoad.Failed
        }
    }

    LaunchedEffect(api) { reload() }

    ConsoleHostSettingsContent(
        load = load,
        confirming = confirming,
        busy = busy,
        onAskSwitchOff = { confirming = true },
        onCancel = { confirming = false },
        adminUnlock = { state -> AdminUnlockRow(model, state) { reload() } },
        onSwitchOff = {
            busy = true
            scope.launch {
                try {
                    api.consoleHostOff()
                    model.toast(
                        ErrorToastMessage(
                            "The service is off",
                            "Remote Desktop uses the old path until an administrator switches it back on.",
                            kind = ErrorToastMessage.Kind.SUCCESS,
                        ),
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    model.toast(ErrorToastMessage("Could not switch the service off", e.message ?: e.toString()))
                } finally {
                    busy = false
                    confirming = false
                    reload()
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConsoleHostSettingsContent(
    load: ConsoleHostSettingsLoad,
    confirming: Boolean,
    busy: Boolean,
    onAskSwitchOff: () -> Unit,
    onCancel: () -> Unit,
    onSwitchOff: () -> Unit,
    adminUnlock: @Composable (AdminUnlockState) -> Unit = {},
) {
    if (load is ConsoleHostSettingsLoad.NoRoute) return
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val note = ppmText(11f, lineHeight = 16f).copy(color = tokens.text3.color)
    // Above the WebRTC relay, with a rule between them (`<Separator />` in the web's pane).
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
    Column(Modifier.fillMaxWidth().testTag("console-host-settings"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SettingsSectionTitle(CONSOLE_HOST_TITLE)
            when (load) {
                ConsoleHostSettingsLoad.Reading -> BasicText("Reading the service's state…", style = note)
                ConsoleHostSettingsLoad.Failed -> BasicText("Could not read the service's state.", style = note)
                else -> BasicText(CONSOLE_HOST_DESCRIPTION, style = ppmText(11f, lineHeight = 17f).copy(color = tokens.text3.color))
            }
        }
        val status = (load as? ConsoleHostSettingsLoad.Read)?.status ?: return@Column
        val (label, ok) = consoleHostServiceLabel(status)

        Row(
            Modifier.testTag("console-host-service-state"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (ok) {
                PpmIcon(ProductIcon.Check, 16.dp, tokens.success.color)
            } else {
                PpmIcon(ProductIcon.Monitor, 16.dp, tokens.text3.color)
            }
            BasicText(label, style = ppmText(13f).copy(color = tokens.text.color))
        }
        if (status.coreVersion != null || status.uiVersion != null) {
            BasicText(
                "core ${status.coreVersion ?: "?"} · viewer ${status.uiVersion ?: "?"}",
                Modifier.testTag("console-host-versions"),
                style = note,
            )
        }

        if (status.service == "on") {
            FlowRow(
                Modifier.testTag("console-host-actions"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                if (confirming) {
                    BasicText("Switch it off now?", style = ppmText(11f).copy(color = tokens.text.color))
                    SettingsButton(
                        "Switch off",
                        danger = true,
                        enabled = !busy,
                        modifier = Modifier.testTag("console-host-switch-off-confirm"),
                        onClick = onSwitchOff,
                    )
                    SettingsButton("Cancel", enabled = !busy, modifier = Modifier.testTag("console-host-switch-off-cancel"), onClick = onCancel)
                } else {
                    SettingsButton("Switch off", modifier = Modifier.testTag("console-host-switch-off"), onClick = onAskSwitchOff)
                }
            }
        }

        if (status.service == "error" && status.error != null) {
            BasicText(status.error!!, Modifier.testTag("console-host-error"), style = ppmText(11f, lineHeight = 16f).copy(color = tokens.error.color))
        }

        Column(Modifier.fillMaxWidth().testTag("console-host-facts"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((name, value) in consoleHostFacts(status)) {
                val danger = name == "Locked out"
                if (mobile) {
                    // A phone is too narrow for two columns: the label over its value.
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        BasicText(name, style = note)
                        FactValue(name, value, danger)
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        BasicText(name, Modifier.width(112.dp), style = note)
                        Column(Modifier.weight(1f)) { FactValue(name, value, danger) }
                    }
                }
            }
        }

        status.adminUnlock?.takeIf { status.service == "on" }?.let { adminUnlock(it) }

        if (status.supported) {
            AdminCommands()
        }
    }
    Separator()
    }
}

@Composable
private fun FactValue(name: String, value: String, danger: Boolean) {
    val tokens = LocalPpmTokens.current
    val tag = when (name) {
        "Own address" -> "console-host-tunnel"
        "Old path needed" -> "console-host-fallbacks"
        "Locked out" -> "console-host-lockout"
        else -> null
    }
    BasicText(
        value,
        if (tag != null) Modifier.testTag(tag) else Modifier,
        style = ppmText(11f, lineHeight = 16f).copy(color = if (danger) tokens.error.color else tokens.text.color),
    )
}

/** The administrator commands, in place of buttons that could not work from PPM. */
@Composable
private fun AdminCommands() {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    val style = ppmText(11f, lineHeight = 17f).copy(color = tokens.text.color)
    val code = SpanStyle(fontFamily = ppmText(11f, kind = FontKind.MONO).fontFamily)
    Column(
        Modifier
            .fillMaxWidth()
            .background(tokens.panel2.color, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("console-host-admin-commands"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText(
            "Installing, switching back on and removing need an administrator. Run these in PowerShell opened " +
                "as administrator, from the Console Host folder:",
            style = style,
        )
        Bullet(
            buildAnnotatedString {
                append("Install or switch back on: ")
                withStyle(code) { append(".\\install.ps1") }
                append(" (add ")
                withStyle(code) { append("-Relay off") }
                append(" to allow Tailscale only)")
            },
        )
        Bullet(
            buildAnnotatedString {
                append("Remove: ")
                withStyle(code) { append(".\\uninstall.ps1") }
            },
        )
    }
}

@Composable
private fun Bullet(text: androidx.compose.ui.text.AnnotatedString) {
    val tokens = LocalPpmTokens.current
    val style = ppmText(11f, lineHeight = 17f).copy(color = tokens.text.color)
    Row(Modifier.padding(start = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText("•", style = style)
        BasicText(text, Modifier.weight(1f), style = style)
    }
}
