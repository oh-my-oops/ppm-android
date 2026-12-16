package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.chat.CollabApprovalCard
import dev.ohmyoops.ppm.client.deferredApprovals
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.DeferredApproval
import kotlinx.coroutines.CancellationException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_CLOCK = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.getDefault())

/** "21:09", or "Thu 21:09" with [day]: a card waits a day, so its deadline names the day. */
internal fun deferredTime(ms: Long, day: Boolean, zone: ZoneId = ZoneId.systemDefault()): String =
    (if (day) DAY_CLOCK else CLOCK).format(Instant.ofEpochMilli(ms).atZone(zone))

/**
 * A chat's deferred cards, above its composer (`deferred-approvals-bar.tsx`): requests only PPM's own
 * screen can allow (a script schedule, whose whole script is read here) that hold nothing. The chat
 * went on the moment it asked; whatever is decided here reaches it later as a message from PPM. Each
 * card is the session tools' card, answered over the same route. Read when the chat opens and again
 * whenever the server says the list changed, so a card answered on another device leaves here too.
 * It scrolls itself, held to 60% of the screen, so a long script never pushes the chat away.
 */
@Composable
internal fun DeferredApprovalsBar(model: AppModel, sessionId: String?) {
    var cards by remember(sessionId) { mutableStateOf<List<DeferredApproval>>(emptyList()) }
    var reads by remember(sessionId) { mutableIntStateOf(0) }
    val api = model.api
    LaunchedEffect(api, sessionId, reads) {
        if (api == null || sessionId == null) {
            cards = emptyList()
            return@LaunchedEffect
        }
        try {
            cards = api.deferredApprovals(sessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Kept as it was; the next change reads it again.
        }
    }
    val events = model.events
    DisposableEffect(events, sessionId) {
        // Every change reads the list again: a chat its provider renamed is named by its new id in the event.
        val off = events?.onDeferredApprovalsChanged { reads++ }
        onDispose { off?.invoke() }
    }
    if (sessionId == null || cards.isEmpty()) return
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.6f).dp
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = if (mobile) 8.dp else 12.dp)
            .testTag("deferred-approvals"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val shape = RoundedCornerShape(12.dp)
        for (card in cards) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(tokens.panel.color, shape)
                    .cssBorder(tokens.border.color, shape)
                    .testTag("deferred-approval-" + card.id),
            ) {
                Row(
                    Modifier.fillMaxWidth().cssBorder(tokens.border.color, sides = CssSides.Bottom).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    PpmIcon(ProductIcon.Clock, 14.dp, tokens.text3.color)
                    BasicText(
                        "Asked at " + deferredTime(card.createdAt, day = false) + ", waits until " + deferredTime(card.expiresAt, day = true) +
                            ". The chat goes on meanwhile; PPM tells it your answer.",
                        style = ppmText(12f).copy(color = tokens.text3.color),
                    )
                }
                CollabApprovalCard(card.id, card.input)
            }
        }
    }
}
