package dev.ohmyoops.ppm.app.ui.remotedesktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.Separator
import dev.ohmyoops.ppm.app.ui.SettingsButton
import dev.ohmyoops.ppm.app.ui.SettingsSectionTitle
import dev.ohmyoops.ppm.client.remoteDesktopHeadlessHelper
import dev.ohmyoops.ppm.client.remoteDesktopHeadlessHelperStart
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.app.ui.assistant.AssistantSheet
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.remotedesktop.HeadlessHelperStatus
import dev.ohmyoops.ppm.state.remotedesktop.describeHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/*
 * Settings → Remote Desktop → "Run without a monitor (Windows)" (`remote-desktop-headless-helper.tsx`):
 * installs or removes the SYSTEM helper that lets PPM bring its own disconnected Windows session back
 * to the console. Shows nothing off Windows or when the host will not answer (an older server, auth off).
 */

internal const val HEADLESS_HELPER_TITLE = "Run without a monitor (Windows)"
internal const val HEADLESS_HELPER_DESCRIPTION =
    "When a Remote Desktop (RDP) window closes, Windows leaves your session disconnected and draws nothing, " +
        "so there is no picture to capture; with no monitor plugged in there is no screen at all. This helper lets " +
        "PPM bring the session back to this PC's own screen and turn on a virtual display for the session, from " +
        "the Remote Desktop checklist, without TeamViewer. Setting it up needs one administrator prompt on the PC."
internal const val HEADLESS_HELPER_CONFIRM_TITLE = "Set up the headless helper"

@Composable
internal fun HeadlessHelperSection(model: AppModel) {
    val api = model.api
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<HeadlessHelperStatus?>(null) }
    var confirming by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    suspend fun load() {
        val client = model.api ?: return
        status = try {
            HeadlessHelperStatus.from(client.remoteDesktopHeadlessHelper())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    LaunchedEffect(api) { load() }
    val running = status?.running == true
    LaunchedEffect(api, running) {
        if (!running) return@LaunchedEffect
        while (isActive) {
            delay(2_000L)
            load()
        }
    }

    fun start(kind: String) {
        confirming = false
        error = null
        val client = api ?: return
        scope.launch {
            try {
                client.remoteDesktopHeadlessHelperStart(kind)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            }
            load()
        }
    }

    val current = status ?: return
    if (!current.supported) return
    HeadlessHelperContent(
        status = current,
        error = error,
        onSetUp = { confirming = true },
        onRemove = { start("uninstall") },
    )
    if (confirming) {
        HeadlessHelperConfirm(onConfirm = { start("install") }, onCancel = { confirming = false })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeadlessHelperContent(
    status: HeadlessHelperStatus,
    error: String?,
    onSetUp: () -> Unit,
    onRemove: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val running = status.running
    val jobFailed = status.job?.takeIf { it.state == "error" }?.message
    Separator()
    Column(Modifier.fillMaxWidth().testTag("headless-helper-section"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            SettingsSectionTitle(HEADLESS_HELPER_TITLE)
            BasicText(HEADLESS_HELPER_DESCRIPTION, style = ppmText(11f, lineHeight = 17f).copy(color = tokens.text3.color))
        }
        Row(
            Modifier.testTag("headless-helper-status"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (running) {
                PpmIcon(ProductIcon.Loader2, 14.dp, tokens.text2.color, spinning = true)
            } else if (status.usable) {
                PpmIcon(ProductIcon.Check, 14.dp, Color(0xFF10B981))
            }
            BasicText(describeHelper(status), style = ppmText(11f, lineHeight = 16f).copy(color = tokens.text.color))
        }
        (error ?: jobFailed)?.let { text ->
            BasicText(
                text,
                Modifier.testTag("headless-helper-error"),
                style = ppmText(11f, lineHeight = 16f).copy(color = tokens.error.color),
            )
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsButton(
                if (status.installed) "Reinstall" else "Set up",
                primary = true,
                enabled = !running,
                modifier = Modifier.testTag("headless-helper-install"),
                onClick = onSetUp,
            )
            if (status.installed) {
                SettingsButton(
                    "Remove",
                    enabled = !running,
                    modifier = Modifier.testTag("headless-helper-remove"),
                    onClick = onRemove,
                )
            }
        }
    }
}

/** What setting up the helper does, said before the administrator prompt: a bottom sheet on a phone, a dialog on a tablet. */
@Composable
private fun HeadlessHelperConfirm(onConfirm: () -> Unit, onCancel: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val note = ppmText(11f, lineHeight = 16f).copy(color = tokens.text3.color)
    // In a window of its own, as every Settings sheet is: the pane scrolls, a sheet in it would not fit.
    AssistantSheet(title = HEADLESS_HELPER_CONFIRM_TITLE, onDismiss = onCancel) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag("headless-helper-confirm"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(
                "Windows will show an administrator prompt on this PC. After you approve it, PPM installs:",
                style = ppmText(13f, lineHeight = 19f).copy(color = tokens.text.color),
            )
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (item in HEADLESS_HELPER_INSTALLS) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        BasicText("•", style = note)
                        BasicText(item, Modifier.weight(1f), style = note)
                    }
                }
            }
            val warnShape = RoundedCornerShape(6.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Color(0xFFF59E0B).copy(alpha = 0.10f), warnShape)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PpmIcon(ProductIcon.AlertTriangle, 14.dp, Color(0xFFF59E0B))
                BasicText(
                    "When PPM brings your session back, it is signed in at this PC's own screen and left unlocked: " +
                        "anyone at the PC, or anyone who plugs a monitor in, sees and can use your desktop. " +
                        "Some antivirus tools flag SYSTEM tasks like this one.",
                    Modifier.weight(1f),
                    style = ppmText(11f, lineHeight = 17f).copy(color = tokens.text.color),
                )
            }
            BasicText(
                "The prompt appears on the PC itself, so do this while you are at it or connected with RDP or TeamViewer.",
                style = note,
            )
            val cancel = @Composable { m: Modifier -> SettingsButton("Cancel", modifier = m, onClick = onCancel) }
            val install = @Composable { m: Modifier ->
                SettingsButton(
                    "Install (admin prompt on the PC)",
                    primary = true,
                    modifier = m.testTag("headless-helper-confirm-install"),
                    onClick = onConfirm,
                )
            }
            if (mobile) {
                // The web's `flex-col-reverse`: the action on top, full width.
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    install(Modifier.fillMaxWidth())
                    cancel(Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    cancel(Modifier)
                    install(Modifier)
                }
            }
        }
    }
}

private val HEADLESS_HELPER_INSTALLS = listOf(
    "A small script in Program Files\\PPM\\RemoteDesktopHelper that only administrators can change.",
    "Scheduled tasks under \\PPM-RemoteDesktop that run that script as SYSTEM. They take no input, " +
        "only your Windows user can start them, they only ever move your own session, and they make at most a few " +
        "changes per half hour.",
    "A safety net: after PPM brings your session back or turns the virtual display on, you have 5 minutes to " +
        "confirm you can still reach the PC. If you don't, Windows turns the virtual display on for the session at " +
        "the PC's screen. It never signs you out. PPM also never turns the virtual display off while it is the " +
        "only screen of someone signed in at the PC.",
    "A virtual display driver (Virtual Display Driver 25.7.23, MIT, signed by SignPath Foundation). PPM checks its " +
        "signature and the hash of every file before installing it, leaves it off, and turns it on only while a Remote " +
        "Desktop session needs a screen. Windows may ask once more whether to trust the publisher.",
)
