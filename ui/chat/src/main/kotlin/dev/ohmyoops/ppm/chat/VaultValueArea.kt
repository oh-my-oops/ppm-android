package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.VAULT_MAX_VALUE_LENGTH
import dev.ohmyoops.ppm.protocol.vaultValueSizeLabel

/**
 * Every character a disc except line breaks (`-webkit-text-security: disc` on a textarea): a hidden
 * value of many lines keeps its shape, never its content. Offsets map one to one.
 */
object VaultDiscs : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(AnnotatedString(text.text.map { if (it == '\n') '\n' else '•' }.joinToString("")), OffsetMapping.Identity)
}

/**
 * A value of one or many lines (an address, recovery codes, a key), hidden until the user asks to
 * see it (`VaultValueField` of `vault-fields.tsx`): drawn as discs, line breaks kept, with its size
 * ("4 lines · 52 / 8,000") under it. Line breaks are stored as `\n`.
 */
@Composable
internal fun VaultValueArea(value: String, onChange: (String) -> Unit, placeholder: String, enabled: Boolean, masked: Boolean) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    // Public values are shown as typed; locked ones start hidden.
    var visible by remember { mutableStateOf(!masked) }
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val shape = RoundedCornerShape(8.dp)
    val text = (if (mobile) ppmText(16f, kind = FontKind.MONO, lineHeight = 24f) else ppmText(14f, kind = FontKind.MONO, lineHeight = 20f))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicTextField(
                value,
                { onChange(it.replace("\r\n", "\n").replace('\r', '\n').take(VAULT_MAX_VALUE_LENGTH)) },
                Modifier
                    .weight(1f)
                    .heightIn(min = 96.dp, max = 288.dp)
                    .cardTextField(focused)
                    .semantics { contentDescription = "Value" }
                    .background(Color.Transparent, shape)
                    .cssBorder((if (focused) tokens.accent else tokens.border).color, shape)
                    .testTag(if (visible) "vault-value-field" else "vault-value-field-masked"),
                enabled = enabled,
                textStyle = text.copy(color = tokens.text.color),
                cursorBrush = SolidColor(tokens.accent.color),
                singleLine = false,
                minLines = 3,
                visualTransformation = if (visible) VisualTransformation.None else VaultDiscs,
                // A keyboard that offers Enter for a new line, and no corrections to learn from the value.
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, autoCorrectEnabled = false),
                interactionSource = source,
                decorationBox = { field ->
                    Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        if (value.isEmpty()) BasicText(placeholder, style = text.copy(color = tokens.text3.color))
                        field()
                    }
                },
            )
            val label = if (visible) "Hide value" else "Show value"
            Box(
                Modifier
                    .size(if (mobile) 44.dp else 32.dp)
                    .cssBorder(tokens.border.color, shape)
                    .ppmClickable(shape = shape, onClickLabel = label) { visible = !visible }
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) { PpmIcon(if (visible) ProductIcon.EyeOff else ProductIcon.Eye, 16.dp, tokens.text2.color) }
        }
        if (value.isNotEmpty()) {
            BasicText(
                vaultValueSizeLabel(value),
                Modifier.fillMaxWidth().testTag("vault-value-size"),
                style = ppmText(11f).copy(color = tokens.text3.color, textAlign = TextAlign.End),
            )
        }
    }
}
