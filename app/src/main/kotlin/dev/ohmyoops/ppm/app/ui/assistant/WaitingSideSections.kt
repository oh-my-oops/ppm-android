package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import dev.ohmyoops.ppm.state.assistant.AssistantView
import dev.ohmyoops.ppm.state.assistant.cardTime
import dev.ohmyoops.ppm.state.assistant.owedReplies
import dev.ohmyoops.ppm.state.assistant.snoozeBackText
import kotlinx.coroutines.launch

/**
 * The two lists under the requests that wait, as the web has them: answered requests whose manager
 * still owes a result, and requests snoozed for later. Each is hidden while it has nothing in it.
 */
@Composable
internal fun WaitingSideSections(
    model: AppModel,
    store: AssistantStore,
    view: AssistantView,
    currentId: String?,
    now: Long,
    onSelect: (String) -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val prefs = model.waitingPrefs
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxWidth()) {
        if (view.awaiting.isNotEmpty()) {
            SectionHeader("Answered, waiting for the manager", view.awaiting.size, prefs.awaitingOpen, "waiting-awaiting-toggle", prefs::toggleAwaiting)
            if (prefs.awaitingOpen) for (card in view.awaiting) {
                val replies = owedReplies(card)
                val last = replies.lastOrNull() ?: continue
                SideRow(card, card.id == currentId, "waiting-awaiting-${card.id}", onSelect) {
                    Line("\u201C" + last.reply.ifEmpty { "Attached files" } + "\u201D")
                    val state = when {
                        last.state == "blocked" -> "Blocked"
                        last.userNotified -> "Still waiting"
                        last.managerReminded -> "Manager reminded"
                        else -> "Waiting for the manager"
                    }
                    val parts = listOfNotNull(
                        card.projectName,
                        cardTime(last.createdAt, now),
                        state,
                        "${replies.size} replies".takeIf { replies.size > 1 },
                    )
                    Line(parts.joinToString(" \u00B7 "), if (last.state == "blocked") tokens.error.color else null)
                }
            }
        }
        if (view.snoozed.isNotEmpty()) {
            SectionHeader("Snoozed", view.snoozed.size, prefs.snoozedOpen, "waiting-snoozed-toggle", prefs::toggleSnoozed)
            if (prefs.snoozedOpen) for (card in view.snoozed) {
                val until = card.snooze?.until ?: continue
                SideRow(card, card.id == currentId, "waiting-snoozed-${card.id}", onSelect) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.weight(1f)) {
                            Line(listOfNotNull(card.projectName, snoozeBackText(until, now, view.snoozeZone)).joinToString(" \u00B7 "))
                        }
                        CardButton(
                            "Show now",
                            { scope.launch { store.unsnooze(card.id)?.let { model.toast(ErrorToastMessage(it)) } } },
                            Modifier.testTag("waiting-unsnooze-${card.id}"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int, open: Boolean, tag: String, onToggle: () -> Unit) {
    val tokens = LocalPpmTokens.current
    Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
    Row(
        Modifier.fillMaxWidth().ppmClickable { onToggle() }.testTag(tag).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(if (open) ProductIcon.ChevronDown else ProductIcon.ChevronRight, 14.dp, tokens.text3.color)
        BasicText(
            "${title.uppercase()}  $count",
            style = ppmText(11f, FontWeight.Medium).copy(color = tokens.text3.color),
        )
    }
}

@Composable
private fun SideRow(card: AssistantCard, selected: Boolean, tag: String, onSelect: (String) -> Unit, details: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .background(if (selected) tokens.panel.color else Color.Transparent)
            .ppmClickable { onSelect(card.id) }
            .testTag(tag)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicText(card.title, style = ppmText(13f).copy(color = tokens.text.color), maxLines = 2, overflow = TextOverflow.Ellipsis)
        details()
    }
}

@Composable
private fun Line(text: String, color: Color? = null) {
    val tokens = LocalPpmTokens.current
    BasicText(text, style = ppmText(12f).copy(color = color ?: tokens.text3.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
}
