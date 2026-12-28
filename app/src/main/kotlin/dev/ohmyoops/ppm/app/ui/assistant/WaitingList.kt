package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.kit.Chip
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.state.assistant.WaitingType
import dev.ohmyoops.ppm.state.assistant.isExtraKind
import dev.ohmyoops.ppm.state.assistant.rowTime
import dev.ohmyoops.ppm.state.assistant.typeCounts
import dev.ohmyoops.ppm.state.assistant.waitingSections
import dev.ohmyoops.ppm.state.assistant.WaitingSort
import dev.ohmyoops.ppm.state.assistant.waitingView

/** The look of a request in the list and over its detail (`waiting-kind-look.tsx`). */
internal fun waitingLook(card: AssistantCard): CardLook {
    val replies = card.replyRequests.filter { it.state != "closed" }
    if (card.status != "open" && replies.isNotEmpty()) {
        val label = when {
            replies.any { it.unread } -> "New result"
            replies.all { it.state == "result" } -> "Result"
            else -> "Waiting for result"
        }
        return CardLook(label, ProductIcon.MessageSquare, CardTone.INFO)
    }
    return when (card.kind) {
        "urgent" -> CardLook("Urgent decision", ProductIcon.TriangleAlert, CardTone.FAIL)
        "needs_decision" -> CardLook("Decision", ProductIcon.GitBranch, CardTone.NEED)
        "approval" -> CardLook("Approval", ProductIcon.ShieldAlert, CardTone.INFO)
        "question" -> CardLook("Question", ProductIcon.CircleHelp, CardTone.INFO)
        "rules_change" -> CardLook("Rules change", ProductIcon.FileText, CardTone.INFO)
        "done" -> CardLook("Done", ProductIcon.CheckCircle, CardTone.OK)
        "failed" -> CardLook("Failed", ProductIcon.XCircle, CardTone.FAIL)
        "budget" -> CardLook(if (card.payload.mcpServer == null) "AI chats paused" else "Messaging paused", ProductIcon.BellRing, CardTone.NEED)
        else -> CardLook("Request", ProductIcon.BellRing, CardTone.INFO)
    }
}

@Composable
private fun KindTile(look: CardLook) {
    val (fill, ink) = toneColors(look.tone)
    Box(Modifier.size(28.dp).background(fill.color, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
        PpmIcon(look.icon, 14.dp, ink.color)
    }
}

/** The narrow column of a medium width: one tile a request, and the button that shows the list. */
@Composable
internal fun WaitingRail(rows: List<AssistantCard>, currentId: String?, unread: Set<String>, onOpenList: () -> Unit, onSelect: (String) -> Unit) {
    val tokens = LocalPpmTokens.current
    Column(Modifier.width(56.dp).fillMaxHeight().testTag("waiting-rail"), horizontalAlignment = Alignment.CenterHorizontally) {
        HeadIconButton(ProductIcon.List, "Show the list", onOpenList, tag = "waiting-rail-list")
        LazyColumn(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            items(rows, key = { it.id }) { card ->
                val look = waitingLook(card)
                Box(
                    Modifier
                        .padding(vertical = 3.dp)
                        .background(if (card.id == currentId) tokens.panel.color else Color.Transparent, RoundedCornerShape(10.dp))
                        .cssBorder(if (card.id == currentId) tokens.accent.color else Color.Transparent, RoundedCornerShape(10.dp))
                        .ppmClickable { onSelect(card.id) }
                        .semantics { contentDescription = card.title }
                        .padding(6.dp),
                ) {
                    KindTile(look)
                    if (card.id in unread) UnreadDot(card.id, Modifier.align(Alignment.TopEnd))
                }
            }
        }
    }
}

/** The filters over the rows, and the rows in their groups. */
@Composable
internal fun WaitingList(
    pick: WaitingPick,
    waiting: List<AssistantCard>,
    rows: List<AssistantCard>,
    currentId: String?,
    loaded: Boolean,
    now: Long,
    sort: WaitingSort,
    onSort: (WaitingSort) -> Unit,
    unread: Set<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier,
    footer: @Composable () -> Unit,
    tools: @Composable () -> Unit = {},
) {
    val tokens = LocalPpmTokens.current
    Column(modifier.testTag("waiting-list")) {
        WaitingFilters(pick, waiting)
        // One chip that steps through the orders: the web's select, without a popup on a narrow list.
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            tools()
            Spacer(Modifier.weight(1f))
            Chip(
                "Sort: ${sort.label}",
                onClick = { onSort(WaitingSort.entries[(sort.ordinal + 1) % WaitingSort.entries.size]) },
                modifier = Modifier.testTag("waiting-sort"),
            )
        }
        val sections = waitingSections(rows, sort, now)
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            for (group in sections) {
                val id = group.id
                if (id != null) {
                    item(key = "group-${id.name}") {
                        BasicText(
                            "${group.label.uppercase()}  ${group.rows.size}",
                            Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp),
                            style = ppmText(11f, FontWeight.Medium).copy(color = tokens.text3.color),
                        )
                    }
                }
                items(group.rows, key = { it.id }) { card -> WaitingRow(card, card.id == currentId, card.id in unread, now, onSelect) }
            }
            if (rows.isEmpty()) {
                item(key = "none") {
                    val filtered = pick.project != null || pick.kind != null
                    BasicText(
                        when {
                            !loaded -> "Loading\u2026"
                            filtered -> "Nothing matches these filters."
                            else -> "Nothing waiting."
                        },
                        Modifier.padding(14.dp),
                        style = ppmText(12f).copy(color = tokens.text3.color),
                    )
                }
            }
            item(key = "side") { footer() }
        }
    }
}

@Composable
private fun WaitingFilters(pick: WaitingPick, waiting: List<AssistantCard>) {
    val kind = pick.kind
    val project = pick.project
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val counts = typeCounts(waiting, project)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (type in WaitingType.entries) {
                Chip(
                    "${type.label} ${counts[type] ?: 0}",
                    onClick = { pick.narrow(project, type.kind) },
                    modifier = Modifier.testTag("waiting-segment-${type.name.lowercase()}"),
                    selected = !isExtraKind(kind) && kind == type.kind,
                )
            }
        }
        val projects = waiting.mapNotNull { it.projectName }.distinct().sorted()
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Chip("All projects", onClick = { pick.narrow(null, kind) }, selected = project == null)
            for (name in projects) {
                Chip(
                    "$name ${waitingView(waiting, name, null).size}",
                    onClick = { pick.narrow(name.takeUnless { it == project }, kind) },
                    modifier = Modifier.testTag("waiting-project-$name"),
                    selected = name == project,
                )
            }
            if (kind != null && isExtraKind(kind)) {
                Chip("${kind.label} \u00D7", onClick = { pick.narrow(project, null) }, modifier = Modifier.testTag("waiting-kind-chip"), selected = true)
            }
        }
    }
}

@Composable
private fun WaitingRow(card: AssistantCard, selected: Boolean, unread: Boolean, now: Long, onSelect: (String) -> Unit) {
    val tokens = LocalPpmTokens.current
    val look = waitingLook(card)
    val time = rowTime(card, now)
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .background(if (selected) tokens.panel.color else Color.Transparent)
            .ppmClickable { onSelect(card.id) }
            .testTag("waiting-row-${card.id}"),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (selected) tokens.accent.color else Color.Transparent, CircleShape))
        Row(Modifier.weight(1f).padding(start = 8.dp, end = 12.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KindTile(look)
            Column(Modifier.weight(1f)) {
                BasicText(
                    card.title,
                    style = ppmText(13f, if (selected || unread) FontWeight.SemiBold else FontWeight.Normal).copy(color = tokens.text.color),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                BasicText(
                    "${card.projectName ?: "PPM"} \u2022 ${look.label}",
                    style = ppmText(11f).copy(color = tokens.text3.color),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BasicText(
                    time.text,
                    style = ppmText(11f, if (time.due) FontWeight.SemiBold else FontWeight.Normal).copy(color = (if (time.due) tokens.error else tokens.text3).color),
                )
                if (unread) UnreadDot(card.id)
            }
        }
    }
}

@Composable
private fun UnreadDot(id: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(7.dp)
            .background(LocalPpmTokens.current.accent.color, CircleShape)
            .testTag("waiting-unread-$id")
            .semantics { contentDescription = "Unread" },
    )
}
