package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AiMessageRow
import dev.ohmyoops.ppm.protocol.ChatAiMessages

/**
 * The messages other chats' AIs wrote to the PPM Assistant (`ai-messages-line.tsx`), one row each
 * under the line PPM woke it with. A row opens to the whole message.
 */
@Composable
internal fun AiMessagesLine(opener: String, rows: List<AiMessageRow>, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.panel.opacity(0.4).color, shape)
            .cssBorder(tokens.border.opacity(0.4).color, shape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag("ai-messages"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PpmIcon(ProductIcon.MessageSquare, 12.dp, tokens.text3.color)
            BasicText(opener.trim(), style = ppmText(11f, lineHeight = 16f).copy(color = tokens.text3.color))
        }
        rows.forEachIndexed { index, row -> AiMessage(row, row.id.ifEmpty { "$index" }) }
    }
}

@Composable
private fun AiMessage(row: AiMessageRow, key: String) {
    val tokens = LocalPpmTokens.current
    val assistant = LocalAssistantShortName.current
    // Kept when the list scrolls the message away and back.
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .ppmClickable(shape = shape, onClickLabel = if (open) "Hide the message" else "Show the whole message") { open = !open }
                .padding(horizontal = 6.dp, vertical = 4.dp)
                .testTag("ai-message-$key"),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PpmIcon(ProductIcon.ChevronRight, 12.dp, tokens.text2.color, Modifier.padding(top = 2.dp).rotate(if (open) 90f else 0f))
            BasicText(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(row.fromTitle) }
                    withStyle(SpanStyle(color = tokens.text3.color)) { append(" → $assistant: ") }
                    if (!open) append(ChatAiMessages.firstLine(row.text))
                },
                Modifier.weight(1f),
                style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (row.urgent) {
                BasicText(
                    "urgent",
                    Modifier
                        .background(tokens.warning.opacity(0.15).color, RoundedCornerShape(50))
                        .padding(horizontal = 6.dp),
                    style = ppmText(10f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.warning.color),
                )
            }
        }
        if (row.blockedCard) {
            BasicText("from a blocked card", Modifier.padding(start = 24.dp), style = ppmText(11f, lineHeight = 16f).copy(color = tokens.text3.color))
        }
        if (open) {
            SelectionContainer(Modifier.padding(start = 24.dp, bottom = 4.dp)) {
                BasicText(row.text.trim(), style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text.color))
            }
        }
    }
}
