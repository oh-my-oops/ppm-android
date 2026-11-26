package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import kotlinx.coroutines.launch

/*
 * The parts of a card that card withdrawal adds (`card-withdrawal-parts.tsx`, `card-withdrawal-toast.ts`):
 * Show new card and Restore under a card its author withdrew, the line naming what a card replaces,
 * the line on a waiting card whose task was closed, and the toast with Undo.
 */

/** The toast's words for a withdrawn card; null for any other card (`withdrawalToastText`). */
fun withdrawalToastText(card: AssistantCard): Pair<String, String>? {
    val withdrawn = card.withdrawal ?: return null
    val who = if (card.answer?.by == "assistant") "The Assistant" else "The " + (card.projectName ?: "project") + " manager"
    val next = withdrawn.supersededByTitle
    return if (next != null) {
        "$who replaced a card" to "“" + card.title + "” → “" + next + "”"
    } else {
        "$who withdrew a card" to "“" + card.title + "”: " + withdrawn.reason
    }
}

/** One toast when a card shown as waiting is withdrawn by its author, with Undo (`announceWithdrawal`). */
fun AppModel.announceWithdrawal(store: AssistantStore, card: AssistantCard) {
    val (title, description) = withdrawalToastText(card) ?: return
    scope.launch {
        toast(
            ErrorToastMessage(
                title, description,
                action = ErrorToastMessage.Action("Undo") {
                    scope.launch { if (store.restore(card.id) != null) toast(ErrorToastMessage("Could not bring the card back")) }
                },
                kind = ErrorToastMessage.Kind.PLAIN,
            ),
        )
    }
}

/** Show new card (while that one waits) and Restore, under a withdrawn card's status line. */
@Composable
fun WithdrawnCardActions(model: AppModel, card: AssistantCard) {
    val withdrawn = card.withdrawal ?: return
    val store = model.assistant.store ?: return
    val view by store.view.collectAsState()
    val action = rememberCardAction()
    val tokens = LocalPpmTokens.current
    val nextId = withdrawn.supersededById
    val nextWaits = nextId != null && view.open.orEmpty().any { it.id == nextId }
    Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).testTag("assistant-card-withdrawn-actions"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        action.error?.let { BasicText(it, style = ppmText(12f).copy(color = tokens.error.color)) }
        val mobile = LocalPpmMobile.current
        // On a phone the buttons share the row, the new card on the right under the thumb.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val share = if (mobile) Modifier.weight(1f) else Modifier
            val restore: @Composable () -> Unit = {
                CardButton("Restore", { action.run { store.restore(card.id) } }, share, icon = ProductIcon.RotateCcw, variant = CardButtonVariant.GHOST, secondary = true, enabled = !action.busy)
            }
            val show: @Composable () -> Unit = {
                CardButton("Show new card", { store.jumpTo(nextId!!) }, share, icon = ProductIcon.ArrowRight)
            }
            if (mobile) {
                restore()
                if (nextWaits) show()
            } else {
                if (nextWaits) show()
                restore()
            }
        }
    }
}

/** "Replaces an earlier card: “…”" on a card that took the place of earlier ones. */
@Composable
fun CardReplacesLine(card: AssistantCard) {
    val replaced = card.payload.supersedes
    if (replaced.isEmpty()) return
    val tokens = LocalPpmTokens.current
    val names = replaced.joinToString(", ") { "“" + it.title + "”" }
    BasicText(
        buildAnnotatedString {
            append("Replaces " + (if (replaced.size == 1) "an earlier card" else "${replaced.size} earlier cards") + ": ")
            withStyle(SpanStyle(color = tokens.text2.color)) { append(names) }
        },
        Modifier.testTag("assistant-card-replaces"),
        style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color),
    )
}

/** "Task ppm/76 was closed (done)." on a card that still waits. */
@Composable
fun CardTaskClosedLine(card: AssistantCard) {
    val closed = card.payload.taskClosed ?: return
    val task = card.payload.aboutTask ?: return
    if (card.status != "open") return
    val tokens = LocalPpmTokens.current
    BasicText(
        "Task " + task.ref + " was closed" + (closed.closedAs?.let { " ($it)" } ?: "") + ". If this no longer needs you, dismiss it.",
        Modifier.fillMaxWidth().background(tokens.panel2.color, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 6.dp).testTag("assistant-card-task-closed"),
        style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color),
    )
}
