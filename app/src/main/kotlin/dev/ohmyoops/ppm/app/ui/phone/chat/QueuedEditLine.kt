package dev.ohmyoops.ppm.app.ui.phone.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.kit.KitSpec
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.QueuedMessage
import dev.ohmyoops.ppm.state.ChatController
import dev.ohmyoops.ppm.state.QueuedEditStatus

/** The banner over the box while a queued message is rewritten in place (`QueuedEditBanner`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun QueuedEditLine(tab: ChatTab, chat: ChatController?, queue: List<QueuedMessage>) {
    val edit = tab.queuedEdit
    val status = edit.status(queue) ?: return
    val tokens = LocalPpmTokens.current
    val images = queue.firstOrNull { it.id == edit.link?.id }?.imageCount ?: 0
    val kept = when {
        status != QueuedEditStatus.EDITING || images <= 0 -> ""
        images == 1 -> " · 1 image kept"
        else -> " · $images kept"
    }
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).testTag("queued-edit-line"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        BasicText(
            text = queuedEditText(status) + kept,
            modifier = Modifier.weight(1f).align(Alignment.CenterVertically).padding(vertical = 4.dp),
            style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color),
        )
        if (status == QueuedEditStatus.EDITING) {
            LineButton("Cancel edit") { tab.cancelQueuedEdit(queue)?.let { chat?.cancelQueuedEdit(it) } }
            return@FlowRow
        }
        if (status == QueuedEditStatus.RETURNED || status == QueuedEditStatus.PAUSED) {
            LineButton("Edit again") { tab.editQueuedAgain()?.let { chat?.startQueuedEdit(it) } }
        }
        val shape = RoundedCornerShape(8.dp)
        Box(
            Modifier
                .size(KitSpec.MinTouchTarget)
                .clip(shape)
                .ppmClickable(shape = shape, onClickLabel = "Dismiss", onClick = tab::dismissQueuedEdit)
                .semantics { contentDescription = "Dismiss" },
            contentAlignment = Alignment.Center,
        ) { PpmIcon(ProductIcon.X, 14.dp, tokens.text3.color) }
    }
}

private fun queuedEditText(status: QueuedEditStatus): String = when (status) {
    QueuedEditStatus.EDITING -> "Editing a queued message"
    QueuedEditStatus.SENT -> "The original was already sent; Send adds this as a new message."
    QueuedEditStatus.RETURNED -> "The original went back to the queue as it was; Send adds this as a new message."
    QueuedEditStatus.PAUSED -> "The edit time ran out; the original is paused in the queue"
    QueuedEditStatus.READING -> "The original is already being read; Send adds this as a new message."
}

@Composable
private fun LineButton(label: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .heightIn(min = KitSpec.MinTouchTarget)
            .clip(shape)
            .ppmClickable(shape = shape, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text.color))
    }
}
