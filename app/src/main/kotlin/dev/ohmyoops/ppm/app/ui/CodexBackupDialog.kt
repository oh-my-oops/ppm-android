package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.codexExportEncrypted
import dev.ohmyoops.ppm.client.codexImportEncrypted
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import kotlinx.coroutines.launch

/** Settings → Accounts → Codex → Backup / Restore (`codex-backup-dialog.tsx`), in a window of its own. */
@Composable
internal fun CodexBackupDialog(api: ApiClient?, onImported: suspend () -> Unit, onClose: () -> Unit) {
    var busy by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = { if (!busy) onClose() }) {
        CodexBackupPanel(api = api, onBusyChange = { busy = it }, onImported = onImported, onClose = onClose)
    }
}

/**
 * The dialog's body: an encrypted export (copied to the clipboard) and its import. An export also takes
 * PPM's own password when PPM signs in with one (`eab1476eb`): the backup's password only encrypts the file.
 */
@Composable
internal fun CodexBackupPanel(api: ApiClient?, onBusyChange: (Boolean) -> Unit, onImported: suspend () -> Unit, onClose: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var bundleText by remember { mutableStateOf("") }
    var ppmPassword by remember { mutableStateOf("") }
    var showPpmPassword by remember { mutableStateOf(false) }
    val needsPpmPassword = !api?.token.isNullOrEmpty()
    var dialogMsg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(busy) { onBusyChange(busy) }
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.bgSolid.color)
            .cssBorder(tokens.border.color, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SettingsSectionTitle("Backup / Restore Codex Accounts")
        SettingsPasswordInput(
            value = password,
            onValueChange = { password = it },
            placeholder = "Encryption password (required)",
            visible = showPassword,
            onToggleVisible = { showPassword = !showPassword },
            modifier = Modifier.fillMaxWidth(),
            inputTestTag = "codex-backup-password-input",
        )
        if (needsPpmPassword) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText("PPM password", style = ppmText(12f, FontWeight.Medium).copy(color = tokens.text.color))
                SettingsPasswordInput(
                    value = ppmPassword,
                    onValueChange = {
                        ppmPassword = it
                        dialogMsg = null
                    },
                    placeholder = "The password you sign in to PPM with",
                    visible = showPpmPassword,
                    onToggleVisible = { showPpmPassword = !showPpmPassword },
                    modifier = Modifier.fillMaxWidth(),
                    inputTestTag = "codex-backup-ppm-password-input",
                )
                BasicText(
                    "Confirms it is you before logins leave this machine.",
                    style = ppmText(10f).copy(color = tokens.text3.color),
                )
            }
        }
        SettingsTextInput(
            value = bundleText,
            onValueChange = { bundleText = it },
            placeholder = "Encrypted backup JSON",
            mono = true,
            singleLine = false,
            modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
        )
        if (dialogMsg != null) {
            BasicText(dialogMsg!!, Modifier.testTag("codex-backup-message"), style = ppmText(11f).copy(color = tokens.text2.color))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsButton(
                label = "Export",
                enabled = !busy && password.isNotBlank() && (!needsPpmPassword || ppmPassword.isNotEmpty()),
                modifier = Modifier.testTag("codex-backup-export"),
                onClick = {
                    val client = api ?: return@SettingsButton
                    busy = true
                    scope.launch {
                        try {
                            val data = client.codexExportEncrypted(password.trim(), ppmPassword = ppmPassword.takeIf { needsPpmPassword })
                            ppmPassword = ""
                            bundleText = data
                            copySensitiveClip(context, "ppm-codex-accounts-backup.json", data)
                            dialogMsg = "Exported & copied to clipboard"
                        } catch (t: Throwable) {
                            dialogMsg = t.message ?: "Export failed"
                        } finally {
                            busy = false
                        }
                    }
                },
            )
            SettingsButton(
                label = "Import",
                primary = true,
                enabled = !busy && bundleText.isNotBlank() && password.isNotBlank(),
                onClick = {
                    val client = api ?: return@SettingsButton
                    busy = true
                    scope.launch {
                        try {
                            client.codexImportEncrypted(bundleText.trim(), password.trim())
                            onImported()
                            dialogMsg = "Imported successfully"
                        } catch (t: Throwable) {
                            dialogMsg = t.message ?: "Import failed"
                        } finally {
                            busy = false
                        }
                    }
                },
            )
            Spacer(Modifier.weight(1f))
            SettingsButton(label = "Close", enabled = !busy, onClick = onClose)
        }
    }
}
