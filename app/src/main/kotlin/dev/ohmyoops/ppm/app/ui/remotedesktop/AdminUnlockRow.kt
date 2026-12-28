package dev.ohmyoops.ppm.app.ui.remotedesktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.SettingsButton
import dev.ohmyoops.ppm.client.putConsoleHostAdminUnlock
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.remotedesktop.ADMIN_UNLOCK_ELEVATED_COMMAND
import dev.ohmyoops.ppm.state.remotedesktop.ADMIN_UNLOCK_PASSKEY
import dev.ohmyoops.ppm.state.remotedesktop.ADMIN_UNLOCK_RISK_TEXT
import dev.ohmyoops.ppm.state.remotedesktop.ADMIN_UNLOCK_TAILSCALE
import dev.ohmyoops.ppm.state.remotedesktop.AdminUnlockState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** "Admin screens": the chosen button is the person's preference, the sentence under it what is in force. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AdminUnlockRow(model: AppModel, state: AdminUnlockState, onChanged: suspend () -> Unit) {
    val tokens = LocalPpmTokens.current
    val note = ppmText(11f, lineHeight = 16f).copy(color = tokens.text3.color)
    val body = ppmText(12f, lineHeight = 16f).copy(color = tokens.text.color)
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    val allowed = state.ceiling == ADMIN_UNLOCK_TAILSCALE

    fun save(mode: String) {
        val api = model.api ?: return
        busy = true
        confirming = false
        scope.launch {
            try {
                api.putConsoleHostAdminUnlock(mode)
                val done = if (mode == ADMIN_UNLOCK_TAILSCALE) "Your own Tailscale devices open admin screens without a passkey" else "Admin screens need a passkey again"
                model.toast(ErrorToastMessage(done, kind = ErrorToastMessage.Kind.SUCCESS))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage("Could not change it", e.message ?: e.toString()))
            } finally {
                busy = false
                onChanged()
            }
        }
    }

    @Composable
    fun choice(mode: String, label: String, enabled: Boolean, onClick: () -> Unit) {
        val chosen = state.preference == mode
        SettingsButton(
            if (chosen) "✓ $label" else label,
            primary = chosen,
            enabled = enabled && !busy,
            modifier = Modifier.testTag("admin-unlock-$mode").semantics { selected = chosen },
            onClick = { if (!chosen) onClick() },
        )
    }

    Column(Modifier.fillMaxWidth().testTag("admin-unlock-row"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText("Admin screens", style = ppmText(12f, FontWeight.Medium).copy(color = tokens.text.color))
        BasicText(
            "The sign-in and lock screens, administrator prompts and Ctrl+Alt+Del, over Tailscale. Ordinary Remote Desktop needs none of this.",
            style = note,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            choice(ADMIN_UNLOCK_PASSKEY, "Passkey", enabled = true) { save(ADMIN_UNLOCK_PASSKEY) }
            choice(ADMIN_UNLOCK_TAILSCALE, "This Tailscale account's devices", enabled = allowed) { confirming = true }
        }
        BasicText(
            when {
                state.effective == ADMIN_UNLOCK_TAILSCALE -> "Your own Tailscale devices open admin screens without a passkey."
                !allowed -> "A passkey scan opens admin screens."
                else -> "A passkey scan opens admin screens. An administrator allowed Tailscale devices; this is off."
            },
            Modifier.testTag("admin-unlock-summary"),
            style = body,
        )
        if (!allowed) {
            Column(Modifier.testTag("admin-unlock-needs-admin"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(
                    "Your own Tailscale devices can only be let in once an administrator allows it on this machine. " +
                        "In PowerShell opened as administrator, from the Console Host folder, run .\\ followed by:",
                    style = note,
                )
                BasicText(ADMIN_UNLOCK_ELEVATED_COMMAND, style = body)
            }
        }
        if (confirming && allowed) {
            Column(Modifier.testTag("admin-unlock-confirm"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(ADMIN_UNLOCK_RISK_TEXT, style = body)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsButton(
                        "Skip the passkey on my devices",
                        danger = true,
                        enabled = !busy,
                        modifier = Modifier.testTag("admin-unlock-confirm-yes"),
                        onClick = { save(ADMIN_UNLOCK_TAILSCALE) },
                    )
                    SettingsButton("Cancel", enabled = !busy, modifier = Modifier.testTag("admin-unlock-confirm-no"), onClick = { confirming = false })
                }
            }
        }
    }
}
