package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.ui.rememberPrefersReducedMotion
import dev.ohmyoops.ppm.client.ReplyRequestAction
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.kit.Chip
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.CardFollowUp
import dev.ohmyoops.ppm.protocol.CardReplyRequest
import dev.ohmyoops.ppm.state.assistant.cardTime
import kotlinx.coroutines.launch

/** The label over an answer that has its reply drawn above it. */
const val FOLLOWUP_ANSWER_LABEL = "The manager's answer"

/** The label over an answer whose reply was not kept (an older card, or a reply of images only). */
const val FOLLOWUP_ANSWER_ALONE_LABEL = "The manager's answer to your reply"
const val FOLLOWUP_REPLY_LABEL = "Your reply"
const val FOLLOWUP_WAITING_NOTE = "waiting for the manager's answer"
const val FOLLOWUP_STOPPED_NOTE = "The manager's turn stopped before it answered. See the manager chat."
const val FOLLOWUP_UNANSWERED_NOTE = "No answer came back to this card. See the manager chat."

/**
 * Under a card the user replied to: every round of reply and answer the card keeps, in the order the
 * replies were sent (`card-followup-thread.tsx`). Each round is one box, the user's reply on top and
 * the manager's answer under it. A reply shows from the moment it is sent, marked as waiting; a round
 * that ended without an answer says why; a round answered with new cards names them.
 */
@Composable
internal fun CardFollowUpThread(model: AppModel, card: AssistantCard) {
    val rounds = card.followUpRounds
    if (rounds.isEmpty() && card.replyRequests.isEmpty()) return
    Column(
        Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp).fillMaxWidth().testTag("assistant-card-followup"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rounds.forEachIndexed { i, round -> FollowUpRound(model, round, i) }
        card.replyRequests.forEach { ReplyRequest(model, card, it) }
    }
}

@Composable
private fun FollowUpRound(model: AppModel, round: CardFollowUp, index: Int) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    val reply = round.reply?.trim()?.takeIf { it.isNotEmpty() }
    val waiting = round.state == "waiting"
    val note = when (round.state) {
        "stopped" -> FOLLOWUP_STOPPED_NOTE
        "unanswered" -> FOLLOWUP_UNANSWERED_NOTE
        else -> null
    }
    val label = ppmText(11f, FontWeight.Medium).copy(color = tokens.text3.color)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .cssBorder(tokens.border.color, shape)
            .testTag("assistant-followup-round-" + index + "-" + (round.state ?: "answered")),
    ) {
        if (reply != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(tokens.panel.color)
                    .then(if (waiting) Modifier else Modifier.cssBorder(tokens.border.color, sides = CssSides.Bottom))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("assistant-followup-reply"),
            ) {
                Row(Modifier.padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    BasicText(FOLLOWUP_REPLY_LABEL + (round.repliedAt?.let { " · " + cardTime(it) } ?: ""), style = label)
                    if (waiting) {
                        BasicText("·", style = label)
                        WaitingDot()
                        BasicText(FOLLOWUP_WAITING_NOTE, Modifier.testTag("assistant-followup-waiting"), style = ppmText(11f, FontWeight.Medium).copy(color = tokens.accent.color))
                    }
                }
                CardText(reply, fold = true)
            }
        }
        if (!waiting) {
            Column(
                Modifier.fillMaxWidth().background(tokens.panel2.color).padding(horizontal = 10.dp, vertical = 8.dp).testTag("assistant-followup-answer"),
            ) {
                when {
                    note != null -> BasicText(note, Modifier.testTag("assistant-followup-note"), style = ppmText(12f).copy(color = tokens.text3.color))
                    round.newCards.isNotEmpty() -> FollowUpNewCards(model, round.newCards, round.at)
                    else -> {
                        BasicText((if (reply != null) FOLLOWUP_ANSWER_LABEL else FOLLOWUP_ANSWER_ALONE_LABEL) + " · " + cardTime(round.at), Modifier.padding(bottom = 4.dp), style = label)
                        CardText(round.text, fold = true)
                        if (round.truncated) BasicText("The rest is in the manager chat.", Modifier.padding(top = 4.dp), style = ppmText(12f).copy(color = tokens.text3.color))
                    }
                }
            }
        }
    }
}

/** The cards the manager answered with, each one a way to it. */
@Composable
private fun FollowUpNewCards(model: AppModel, cards: List<Pair<String, String>>, at: Long) {
    val tokens = LocalPpmTokens.current
    val n = cards.size
    BasicText(
        "The manager answered with " + n + " new card" + (if (n == 1) "" else "s") + " · " + cardTime(at),
        style = ppmText(11f, FontWeight.Medium).copy(color = tokens.text3.color),
    )
    for ((id, title) in cards) {
        BasicText(
            title,
            Modifier.padding(top = 4.dp).ppmClickable { model.assistant.store?.jumpTo(id) },
            style = ppmText(13f, FontWeight.Medium).copy(color = tokens.accent.color),
        )
    }
}

/** A reply whose result is still tracked (`card-reply-requests.tsx`); nothing here answers the card again. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReplyRequest(model: AppModel, card: AssistantCard, request: CardReplyRequest) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    var busy by remember(request.id) { mutableStateOf(false) }
    var failed by remember(request.id) { mutableStateOf<String?>(null) }
    val shape = RoundedCornerShape(6.dp)
    val small = ppmText(12f).copy(color = tokens.text3.color)
    val state = when (request.state) {
        "closed" -> "Closed"
        "result" -> "The manager's result"
        "blocked" -> "Result blocked"
        else -> "Waiting for result"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(tokens.panel2.color, shape)
            .cssBorder(tokens.border.color, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("assistant-reply-request-" + request.id),
    ) {
        BasicText("Your request · " + cardTime(request.createdAt), style = small)
        CardText(request.reply.ifEmpty { "Attached files" }, fold = true)
        BasicText(
            state + if (request.unread) " · New" else "",
            Modifier.padding(top = 8.dp),
            style = ppmText(12f, FontWeight.Medium).copy(color = tokens.accent.color),
        )
        request.result?.takeIf { it.isNotEmpty() }?.let { CardText(it, fold = true) }
        request.resultCard?.let { FollowUpNewCards(model, listOf(it to "Linked result card"), request.updatedAt) }
        if (request.userNotified && request.state != "result" && request.state != "closed") {
            BasicText("Still waiting. Automatic reminders have stopped.", Modifier.padding(top = 6.dp), style = small)
        }
        failed?.let { BasicText("Could not update this request: " + it, Modifier.padding(top = 6.dp), style = small.copy(color = tokens.error.color)) }
        if (request.state != "closed") {
            fun change(action: ReplyRequestAction) {
                val store = model.assistant.store ?: return
                busy = true
                scope.launch {
                    failed = store.replyRequest(card.id, request.id, action)
                    busy = false
                }
            }
            val stalled = request.managerReminded || request.userNotified || request.state == "blocked"
            FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (request.unread) {
                    Chip("Mark read", onClick = { if (!busy) change(ReplyRequestAction.READ) }, modifier = Modifier.testTag("assistant-reply-read-" + request.id))
                }
                if (request.state != "result" && stalled) {
                    Chip("Ask again", onClick = { if (!busy) change(ReplyRequestAction.RETRY) }, modifier = Modifier.testTag("assistant-reply-retry-" + request.id))
                }
                Chip("Close request", onClick = { if (!busy) change(ReplyRequestAction.CLOSE) }, modifier = Modifier.testTag("assistant-reply-close-" + request.id))
            }
        }
    }
}

/** The pulsing dot of a reply still waiting for its answer; still when the device asks for less motion. */
@Composable
internal fun WaitingDot() {
    val tokens = LocalPpmTokens.current
    val reduced = rememberPrefersReducedMotion()
    val pulse = if (reduced) 1f else rememberInfiniteTransition(label = "followup").animateFloat(1f, 0.4f, infiniteRepeatable(tween(1_000), RepeatMode.Reverse), label = "followup").value
    Box(Modifier.size(6.dp).alpha(pulse).background(tokens.accent.color, CircleShape))
}
