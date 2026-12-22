package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.ohmyoops.ppm.app.ui.phone.settings.PhonePillButton
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.kit.Sheet
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.state.CapsView
import dev.ohmyoops.ppm.state.UsageCapsEditor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The account a tablet's caps form is open for (ppm/236). */
internal data class CapsEditTarget(val id: String, val label: String, val view: CapsView)

/**
 * Set one account's usage caps (ppm/236; the web's `account-usage-caps-dialog.tsx`): a bottom sheet on a phone
 * ([asSheet]), a centred dialog on a tablet. One field per window of [view] with presets under it, for one account, or for
 * one Antigravity model group when [view] names it. Save sends only the windows that changed since it opened (none: it
 * just closes); the server's refusal is shown as it came and the form stays open with what was typed.
 * [onSave] returns once the caps are saved and throws the reason otherwise.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountCapsEditor(
    accountName: String,
    view: CapsView,
    asSheet: Boolean,
    onSave: suspend (Map<CapWindow, Int?>) -> Unit,
    onCancel: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    // What the form opened on stays the baseline: a reload meanwhile must not move it under what the person typed.
    val opened = remember { view }
    var texts by remember { mutableStateOf(UsageCapsEditor.initialTexts(opened.caps, opened.windows)) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val valid = UsageCapsEditor.isValid(texts, opened.windows)
    val title = listOfNotNull(accountName, opened.name).joinToString(" · ")
    val dismiss = { if (!saving) onCancel() }

    val fields: @Composable ColumnScope.() -> Unit = {
        BasicText(
            "PPM stops giving this account new turns at the cap. A chat already on it moves to another account at its next " +
                "message; a turn that is running finishes. The per-day caps count from midnight and lift at the next one.",
            style = ppmText(12f, lineHeight = 17f).copy(color = tokens.text2.color),
        )
        for (window in opened.windows) {
            val text = texts[window].orEmpty()
            val problem = UsageCapsEditor.inputError(text, window)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText("${window.label} cap", style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text.color))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    SettingsTextInput(
                        value = text,
                        onValueChange = { if (!saving) texts = texts + (window to it.take(6)) },
                        placeholder = "",
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.width(96.dp).testTag("cap-input-${window.key}"),
                    )
                    BasicText("%", style = ppmText(12f).copy(color = tokens.text3.color))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (preset in UsageCapsEditor.presets(window)) {
                        CapPresetChip(
                            label = preset.label,
                            selected = text == preset.text,
                            onClick = { if (!saving) texts = texts + (window to preset.text) },
                            modifier = Modifier.testTag("cap-preset-${window.key}-${preset.text.ifEmpty { "off" }}"),
                        )
                    }
                }
                UsageCapsEditor.hint(window)?.let { BasicText(it, style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color)) }
                if (problem.isNotEmpty()) {
                    BasicText(problem, Modifier.testTag("cap-error-${window.key}"), style = ppmText(11f, lineHeight = 15f).copy(color = tokens.error.color))
                }
            }
        }
    }

    val bottom: @Composable ColumnScope.() -> Unit = {
        error?.let { BasicText(it, Modifier.testTag("cap-save-error"), style = ppmText(12f, lineHeight = 16f).copy(color = tokens.error.color)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PhonePillButton("Cancel", onClick = dismiss, enabled = !saving, modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("cap-cancel"))
            PhonePillButton(
                label = if (saving) "Saving…" else "Save",
                primary = true,
                enabled = valid && !saving,
                onClick = {
                    val changes = UsageCapsEditor.changes(opened.caps, opened.windows, texts)
                    if (changes.isEmpty()) {
                        onCancel()
                    } else {
                        saving = true
                        error = null
                        scope.launch {
                            try {
                                onSave(changes)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.message?.takeIf { it.isNotBlank() } ?: "Could not save the caps"
                                saving = false
                            }
                        }
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("cap-save"),
            )
        }
    }

    if (asSheet) {
        Sheet(title = title, subtitle = "Usage caps", onDismiss = dismiss, forceBottomSheet = true, modifier = Modifier.testTag("cap-editor")) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                content = fields,
            )
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = bottom)
        }
    } else {
        Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            val shape = RoundedCornerShape(12.dp)
            Column(
                Modifier
                    .imePadding()
                    .widthIn(max = 440.dp)
                    .fillMaxWidth(0.92f)
                    .heightIn(max = 600.dp)
                    .testTag("cap-editor")
                    .clip(shape)
                    .background(tokens.bgSolid.color)
                    .cssBorder(tokens.border.color, shape)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column {
                    BasicText(title, style = ppmText(14f, FontWeight.SemiBold, lineHeight = 20f).copy(color = tokens.text.color), maxLines = 1)
                    BasicText("Usage caps", style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color))
                }
                // The fields scroll; the buttons stay under them, so the keyboard never hides Save.
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp), content = fields)
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), content = bottom)
            }
        }
    }
}

/** A preset under a cap field: filled when it is what the field holds. */
@Composable
private fun CapPresetChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .heightIn(min = if (LocalPpmMobile.current) 40.dp else 28.dp)
            .clip(shape)
            .background((if (selected) tokens.accent else tokens.panel2).color)
            .cssBorder((if (selected) tokens.accent else tokens.border).color, shape)
            .ppmClickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = (if (selected) tokens.accentFg else tokens.text).color, fontFeatureSettings = "tnum"))
    }
}
