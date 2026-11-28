package dev.ohmyoops.ppm.app.ui.database

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.kit.Sheet
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal const val CONNECTION_EXPORT_TITLE = "Export connections?"
internal const val CONNECTION_EXPORT_EXPLANATION =
    "The export holds every saved password, in plain text. Type PPM's password to confirm it is you."

/**
 * PPM's password, typed before every saved connection leaves the machine with its credentials in plain
 * text (`connection-export-password-dialog.tsx`). The server checks it; a wrong one, or the lock after
 * too many, keeps the dialog open with the server's words. A dialog on a tablet, a bottom sheet on a phone.
 */
@Composable
internal fun ConnectionExportPasswordDialog(
    onCancel: () -> Unit,
    /** Runs the export; a throw is shown here and the dialog stays open, a return closes it. */
    onConfirm: suspend (ppmPassword: String) -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val canExport = password.isNotEmpty() && !busy
    val submit = submit@{
        if (!canExport) return@submit
        busy = true
        error = null
        scope.launch {
            try {
                onConfirm(password)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
                busy = false
            }
        }
        Unit
    }

    // In a window of its own: the database sidebar is a column, and a sheet inside it would not cover the screen.
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window) { window?.setDimAmount(0f) }
        Sheet(
            title = CONNECTION_EXPORT_TITLE,
            onDismiss = onCancel,
            forceBottomSheet = mobile,
            modifier = Modifier.testTag("db-export-password-dialog"),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BasicText(CONNECTION_EXPORT_EXPLANATION, style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text2.color))
                val shape = RoundedCornerShape(6.dp)
                // `h-11 md:h-9`, 16 px on a phone.
                val text = if (mobile) ppmText(16f, lineHeight = 24f) else ppmText(14f, lineHeight = 20f)
                BasicTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        error = null
                    },
                    singleLine = true,
                    textStyle = text.copy(color = tokens.text.color),
                    cursorBrush = SolidColor(tokens.accent.color),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (mobile) 44.dp else 36.dp)
                        .clip(shape)
                        .background(tokens.bgSolid.color)
                        .cssBorder(tokens.border.color, shape)
                        .padding(horizontal = 12.dp)
                        .semantics { contentDescription = "PPM password" }
                        .testTag("db-export-password-input"),
                    decorationBox = { inner ->
                        Box(Modifier.heightIn(min = if (mobile) 44.dp else 36.dp), contentAlignment = Alignment.CenterStart) {
                            if (password.isEmpty()) BasicText("PPM password", style = text.copy(color = tokens.text3.color))
                            inner()
                        }
                    },
                )
                error?.let {
                    BasicText(it, Modifier.testTag("db-export-password-error"), style = ppmText(12f, lineHeight = 16f).copy(color = tokens.error.color))
                }
                // `flex flex-col-reverse gap-2 pt-1 md:flex-row md:justify-end`
                if (mobile) {
                    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ExportDialogButton("Export", primary = true, enabled = canExport, tag = "db-export-password-submit", onClick = submit)
                        ExportDialogButton("Cancel", primary = false, enabled = true, tag = "db-export-password-cancel", onClick = onCancel)
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        ExportDialogButton("Cancel", primary = false, enabled = true, tag = "db-export-password-cancel", onClick = onCancel)
                        ExportDialogButton("Export", primary = true, enabled = canExport, tag = "db-export-password-submit", onClick = submit)
                    }
                }
            }
        }
    }
}

/** The dialog's `outline` / default button: `min-h-11 md:min-h-9`, full width on a phone. */
@Composable
private fun ExportDialogButton(label: String, primary: Boolean, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(6.dp)
    val bg = if (primary) tokens.accent.color else tokens.panel.color
    val fg = if (primary) tokens.accentFg.color else tokens.text.color
    Box(
        modifier = Modifier
            .testTag(tag)
            .then(if (mobile) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = if (mobile) 44.dp else 36.dp)
            .clip(shape)
            .background(if (enabled) bg else bg.copy(alpha = 0.5f))
            .ppmClickable(enabled = enabled, shape = shape, onClickLabel = label, onClick = onClick)
            .then(if (primary) Modifier else Modifier.cssBorder(tokens.border.color, shape))
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = ppmText(14f, FontWeight.Medium, lineHeight = 20f).copy(color = if (enabled) fg else fg.copy(alpha = 0.5f)))
    }
}
