package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.ui.BottomSheet
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.state.assistant.AssistantView
import dev.ohmyoops.ppm.state.assistant.WaitingKind
import dev.ohmyoops.ppm.state.assistant.hasUnseenWaitingCards

/**
 * The Assistant's "Waiting" chip with the Waiting screen on: one count, one press
 * (`assistant-waiting-chip.tsx`). Stepping through the cards stays with "Classic Waiting".
 */
@Composable
internal fun WaitingEntryChip(model: AppModel, view: AssistantView, outer: Modifier = Modifier) {
    val total = if (view.filter == null) view.waiting.total else view.waitingInOrder.size
    if (total <= 0) return
    val unseen = hasUnseenWaitingCards(view.open.orEmpty(), model.waitingPrefs.seenAt)
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(999.dp)
    Row(
        outer
            .heightIn(min = if (mobile) 32.dp else 26.dp)
            .background(tokens.error.opacity(0.08).color, shape)
            .cssBorder(tokens.error.opacity(0.3).color, shape)
            .ppmClickable(shape = shape) { model.assistant.openWaiting(project = view.filter) }
            .testTag("assistant-waiting-chip")
            .semantics(mergeDescendants = true) {
                contentDescription = "Waiting on you: $total" + if (unseen) " · new since you last looked" else ""
            }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box {
            PpmIcon(ProductIcon.BellRing, 12.dp, tokens.error.color)
            if (unseen) Box(Modifier.align(Alignment.TopEnd).size(5.dp).background(tokens.error.color, CircleShape))
        }
        BasicText("Waiting", style = ppmText(11f, if (unseen) FontWeight.Bold else FontWeight.Medium).copy(color = tokens.error.color))
        WaitingBadge(total)
    }
}

/**
 * The phone's Assistant button with the Waiting screen on (`assistant-mobile-pill.tsx`): what waits,
 * by kind, each row opening Waiting on that filter. It opens even when nothing waits, as it is also
 * the way into the Assistant.
 */
@Composable
internal fun WaitingEntrySheet(model: AppModel, onOpenAssistant: () -> Unit, onDismiss: () -> Unit) {
    val view = model.assistant.view
    val counts = view?.waiting
    val total = counts?.total ?: 0
    val tokens = LocalPpmTokens.current
    val open = { kind: WaitingKind? ->
        onDismiss()
        model.assistant.openWaiting(kind = kind)
    }
    BottomSheet(onDismiss, Modifier.testTag("waiting-entry-sheet")) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).ppmClickable { open(null) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText("Waiting on you", Modifier.weight(1f), style = ppmText(15f, FontWeight.SemiBold).copy(color = tokens.text.color))
                BasicText(if (total > 0) "$total open" else "All clear", style = ppmText(12f).copy(color = tokens.text2.color))
            }
            if (hasUnseenWaitingCards(view?.open.orEmpty(), model.waitingPrefs.seenAt)) {
                BasicText("• New since you last looked", style = ppmText(12f, FontWeight.Medium).copy(color = tokens.error.color))
            }
            WaitingEntryRow("Needs decision", counts?.decisions ?: 0, "waiting-entry-decisions") { open(WaitingKind.DECISIONS) }
            WaitingEntryRow("Waiting for result", counts?.replies ?: 0, "waiting-entry-replies") { open(WaitingKind.REPLIES) }
            WaitingEntryRow("Unread reports", counts?.reports ?: 0, "waiting-entry-reports") { open(WaitingKind.REPORTS) }
            BasicText(
                "Each row opens Waiting on you on that filter. A decision stays until you answer it.",
                Modifier.padding(vertical = 4.dp),
                style = ppmText(11f).copy(color = tokens.text2.color),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardButton(
                    "Open PPM Assistant",
                    {
                        onDismiss()
                        onOpenAssistant()
                    },
                    icon = ProductIcon.BotMessageSquare,
                    modifier = Modifier.weight(1f).testTag("waiting-entry-assistant"),
                )
                CardButton("Open Waiting on you", { open(null) }, icon = ProductIcon.BellRing, modifier = Modifier.weight(1f).testTag("waiting-entry-open"))
            }
        }
    }
}

@Composable
private fun WaitingEntryRow(label: String, count: Int, tag: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).ppmClickable(onClick = onClick).testTag(tag).alpha(if (count > 0) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(label, Modifier.weight(1f), style = ppmText(14f).copy(color = tokens.text.color))
        BasicText("$count", style = ppmText(13f, FontWeight.Medium).copy(color = tokens.text2.color))
    }
}
