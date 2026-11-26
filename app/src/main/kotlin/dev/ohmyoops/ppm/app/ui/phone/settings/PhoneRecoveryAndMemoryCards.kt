package dev.ohmyoops.ppm.app.ui.phone.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.asksForTextFocus
import dev.ohmyoops.ppm.app.ui.PpmSwitch
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AiSettings
import dev.ohmyoops.ppm.protocol.AiSettingsPatch
import dev.ohmyoops.ppm.state.settings.MemoryGuardSettings
import dev.ohmyoops.ppm.state.settings.ResumeRecoveryCopy
import dev.ohmyoops.ppm.state.settings.recoversLostChats
import kotlinx.serialization.json.JsonObject

/**
 * The phone's AI Provider cards after the leftover-process one: "Recover lost Claude chats" and the
 * memory guard's three numbers, as the web's AI Provider pane lists them after that field.
 */
@Composable
internal fun PhoneRecoveryAndMemoryCards(settings: AiSettings, save: (JsonObject, (AiSettings) -> AiSettings) -> Unit) {
    val tokens = LocalPpmTokens.current
    PhoneSectionCard {
        val on = settings.recoversLostChats()
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .ppmClickable(onClickLabel = ResumeRecoveryCopy.LABEL) {
                    save(AiSettingsPatch.resumeRecovery(!on)) { it.copy(resumeRecovery = !on) }
                }
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("phone-ai-resume-recovery"),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(ResumeRecoveryCopy.LABEL, style = ppmText(14f, FontWeight.Medium).copy(color = tokens.text.color))
                BasicText(ResumeRecoveryCopy.DESCRIPTION, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
            }
            PpmSwitch(on, { next -> save(AiSettingsPatch.resumeRecovery(next)) { it.copy(resumeRecovery = next) } })
        }
    }
    MemoryGuardSettings.fields.forEach { field ->
        val current = MemoryGuardSettings.current(settings, field)
        PhoneSectionCard {
            PhoneMemoryGuardField(field, current) { n ->
                save(AiSettingsPatch.memoryGuard(field.key, MemoryGuardSettings.wire(field, n))) { MemoryGuardSettings.applied(it, field, n) }
            }
        }
    }
}

/** One memory-guard number: saved as the field loses the focus or on Done, rounded and brought into range. */
@Composable
private fun PhoneMemoryGuardField(field: MemoryGuardSettings.Field, saved: Double, onSave: (Double) -> Unit) {
    val tokens = LocalPpmTokens.current
    val focusManager = LocalFocusManager.current
    var text by remember(field.key, saved) { mutableStateOf(MemoryGuardSettings.format(saved)) }
    var focused by remember(field.key) { mutableStateOf(false) }
    // Done clears focus, which commits again before [saved] has caught up: one save per value.
    var sent by remember(field.key, saved) { mutableStateOf<Double?>(null) }
    fun commit() {
        val value = MemoryGuardSettings.typed(text, field)
        text = MemoryGuardSettings.format(value ?: saved)
        if (value != null && value != saved && value != sent) {
            sent = value
            onSave(value)
        }
    }
    val shape = RoundedCornerShape(8.dp)
    val decimal = field.step < 1
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(field.label, style = ppmText(14f, FontWeight.Medium).copy(color = tokens.text.color))
        BasicTextField(
            value = text,
            onValueChange = { typed -> text = typed.filter { it.isDigit() || (decimal && it == '.') }.take(7) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { commit(); focusManager.clearFocus() }),
            textStyle = ppmText(13f).copy(color = tokens.text.color),
            cursorBrush = SolidColor(tokens.accent.color),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .asksForTextFocus()
                .onFocusChanged { state ->
                    if (focused && !state.isFocused) commit()
                    focused = state.isFocused
                }
                .clip(shape)
                .background(tokens.bgSolid.color)
                .cssBorder(tokens.border.color, shape)
                .padding(horizontal = 10.dp, vertical = 12.dp)
                .testTag("phone-${field.tag}"),
        )
        BasicText(field.description, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
    }
}
