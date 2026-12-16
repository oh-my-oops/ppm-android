package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard

/**
 * The chat doing the work a manager's report is about, as one row on the card (`card-working-chat.tsx`):
 * which chat it is (the one the report named, or the one working on the card's task) and Open chat,
 * which opens it the way every card opens a chat, under that chat's own provider. Shown whatever the
 * card's status; a card that names no chat has no row.
 */
@Composable
internal fun CardWorkingChat(model: AppModel, card: AssistantCard) {
    val chat = card.openChat ?: return
    val project = card.projectName ?: return
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .background(tokens.panel2.color, shape)
            .cssBorder(tokens.border.color, shape)
            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            .testTag("assistant-card-working-chat"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.MessageCircle, 14.dp, tokens.text3.color)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(chat.caption, style = ppmText(13f).copy(color = tokens.text3.color), maxLines = 1)
            BasicText(chat.title, Modifier.weight(1f, fill = false), style = ppmText(13f).copy(color = tokens.text.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        CardButton(
            "Open chat",
            onClick = { model.assistant.openManagerChat(project, chat.sessionId, chat.title, chat.providerId) },
            modifier = Modifier.testTag("assistant-card-open-working-chat"),
            icon = ProductIcon.ExternalLink,
        )
    }
}
