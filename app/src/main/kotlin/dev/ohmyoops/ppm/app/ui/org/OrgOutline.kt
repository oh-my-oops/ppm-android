package dev.ohmyoops.ppm.app.ui.org

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.tasks.IconBtn
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.state.org.OrgNode
import dev.ohmyoops.ppm.state.org.OrgNodeKind
import dev.ohmyoops.ppm.state.org.OrgTreeModel
import dev.ohmyoops.ppm.state.org.groupReports
import dev.ohmyoops.ppm.state.org.nodeCountsText
import dev.ohmyoops.ppm.state.org.nodeNeeds
import dev.ohmyoops.ppm.state.org.splitChats
import dev.ohmyoops.ppm.state.schedules.relativeAgo

/** One line of the outline; [depth] is how far it is indented. */
private sealed class OutlineRow(val key: String, val depth: Int) {
    class Agent(val node: OrgNode, depth: Int, val foldable: Boolean, val open: Boolean) : OutlineRow("n:${node.id}", depth)
    class Heading(key: String, val text: String, depth: Int) : OutlineRow(key, depth)
    class Note(key: String, val text: String, depth: Int) : OutlineRow(key, depth)
    class Chat(val node: OrgNode, val superior: OrgNode, depth: Int) : OutlineRow("c:${node.id}", depth)
    class Older(val superior: String, val text: String, val button: String?, depth: Int) : OutlineRow("o:$superior", depth)
}

private fun outlineRows(model: OrgTreeModel, expanded: Set<String>, allChats: Set<String>): List<OutlineRow> {
    val rows = mutableListOf<OutlineRow>()
    fun branch(node: OrgNode, depth: Int) {
        val split = splitChats(node)
        val foldable = node.reports.isNotEmpty() || split.total > 0
        val open = foldable && node.id in expanded
        rows += OutlineRow.Agent(node, depth, foldable, open)
        if (!open) return
        val below = depth + 1
        val isRoot = node === model.root
        if (!isRoot) {
            rows += OutlineRow.Heading("a:${node.id}", "Agents · ${node.reports.size}", below)
            if (node.reports.isEmpty()) {
                rows += OutlineRow.Note(
                    "e:${node.id}",
                    "${node.name} has no agents yet. A chat that keeps doing one job can stay on as an agent: press Keep as agent on it.",
                    below,
                )
            }
        }
        groupReports(node, model.departments).forEach { group ->
            group.department?.let { rows += OutlineRow.Heading("d:${node.id}:${it.id}", it.name, below) }
            group.nodes.forEach { branch(it, below) }
        }
        if (split.total == 0) return
        rows += OutlineRow.Heading("h:${node.id}", "Chats · ${node.activeChats} in use", below)
        split.inUse.forEach { rows += OutlineRow.Chat(it, node, below) }
        val olderCount = split.older.size + split.notListed
        val all = node.id in allChats
        if (split.inUse.isEmpty() && olderCount > 0 && !all) {
            rows += OutlineRow.Note("q:${node.id}", "None of its chats is in use right now.", below)
        }
        if (all) split.older.forEach { rows += OutlineRow.Chat(it, node, below) }
        if (olderCount > 0) {
            val text = if (all) "${split.total} chat${if (split.total == 1) "" else "s"} in all · ${split.notListed} not listed here"
            else "+$olderCount older chat" + if (olderCount == 1) "" else "s"
            val button = if (split.older.isEmpty()) null else if (all) "Hide older" else "Show all"
            rows += OutlineRow.Older(node.id, text, button, below)
        }
    }
    branch(model.root, 0)
    return rows
}

/**
 * The team as an indented list (`org-tree-outline.tsx`): every agent under its superior, its chats
 * after its agents. Nothing scrolls sideways; a tap on a row opens its details.
 */
@Composable
fun OrgOutline(
    model: OrgTreeModel,
    expanded: Set<String>,
    onToggle: (String) -> Unit,
    /** Nodes whose older chats are listed too. */
    allChats: Set<String>,
    onToggleAllChats: (String) -> Unit,
    selectedId: String?,
    onSelect: (String) -> Unit,
    onDialog: (OrgDialog) -> Unit,
    phone: Boolean,
    modifier: Modifier = Modifier,
) {
    val line = LocalPpmTokens.current.border.color
    val step = if (phone) 12.dp else 22.dp
    val now = System.currentTimeMillis()
    LazyColumn(
        modifier.testTag("org-outline"),
        // Room at the bottom for the floating Add agent button on a phone.
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = if (phone) 72.dp else 12.dp),
    ) {
        items(outlineRows(model, expanded, allChats), key = { it.key }) { row ->
            Box(Modifier.fillMaxWidth().indentLines(row.depth, step, line).padding(start = step * row.depth, bottom = 6.dp)) {
                when (row) {
                    is OutlineRow.Agent -> AgentRow(row, row.node.id == selectedId, phone, onToggle, onSelect)
                    is OutlineRow.Heading -> T(row.text, 11f, LocalPpmTokens.current.text3.color, weight = FontWeight.SemiBold)
                    is OutlineRow.Note -> T(row.text, 11f, LocalPpmTokens.current.text3.color)
                    is OutlineRow.Chat -> ChatRow(row, row.node.id == selectedId, now, onSelect, onDialog)
                    is OutlineRow.Older -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        T(row.text, 11f, LocalPpmTokens.current.text3.color)
                        row.button?.let { OrgButton(it, null, Modifier.testTag("org-older-${row.superior}")) { onToggleAllChats(row.superior) } }
                    }
                }
            }
        }
    }
}

/** A vertical rule under each superior, as the web's left border on an indented branch. */
private fun Modifier.indentLines(depth: Int, step: Dp, color: androidx.compose.ui.graphics.Color) = drawBehind {
    for (level in 0 until depth) {
        val x = (step * level).toPx() + 4.dp.toPx()
        drawLine(color, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
    }
}

@Composable
private fun AgentRow(row: OutlineRow.Agent, selected: Boolean, phone: Boolean, onToggle: (String) -> Unit, onSelect: (String) -> Unit) {
    val tokens = LocalPpmTokens.current
    val node = row.node
    val needs = nodeNeeds(node)
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().alpha(if (node.archived) 0.6f else 1f).clip(shape)
            .border(1.dp, if (selected) tokens.accent.color else tokens.border.color, shape).background(tokens.panel.color)
            .padding(end = 8.dp).testTag("org-line-${node.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (row.foldable) {
            IconBtn(
                if (row.open) ProductIcon.ChevronDown else ProductIcon.ChevronRight,
                (if (row.open) "Fold " else "Unfold ") + node.name,
                size = 44.dp,
            ) { onToggle(node.id) }
        } else {
            Box(Modifier.size(44.dp))
        }
        Row(
            Modifier.weight(1f).heightIn(min = 44.dp).ppmClickable(onClickLabel = node.name, onClick = { onSelect(node.id) }).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OrgAvatar(node.kind, node.icon, OrgAvatarSize.MD)
            Column(Modifier.weight(1f)) {
                T(node.name, 13f, tokens.text.color, weight = FontWeight.SemiBold)
                if (node.subtitle != null && node.subtitle != node.name) T(node.subtitle.orEmpty(), 11f, tokens.text2.color)
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StateLine(node)
                    if (node.schedules > 0) Schedules(node.schedules)
                    if (!phone) node.currentTask?.let { T(it.ref, 10.5f, tokens.text3.color) }
                    nodeCountsText(node, withChats = !phone)?.let { T(it, 10.5f, tokens.text3.color) }
                }
            }
        }
        if (needs > 0) NeedsBadge(needs, Modifier.testTag("org-needs-${node.id}"))
    }
}

@Composable
private fun Schedules(count: Int) {
    val color = LocalPpmTokens.current.text3.color
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        PpmIcon(ProductIcon.CalendarClock, 12.dp, color)
        T("$count", 10.5f, color)
    }
}

@Composable
private fun ChatRow(row: OutlineRow.Chat, selected: Boolean, now: Long, onSelect: (String) -> Unit, onDialog: (OrgDialog) -> Unit) {
    val tokens = LocalPpmTokens.current
    val chat = row.node
    val needs = nodeNeeds(chat)
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).border(1.dp, if (selected) tokens.accent.color else tokens.border.color, shape)
            .padding(horizontal = 8.dp).testTag("org-line-${chat.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 44.dp).ppmClickable(onClickLabel = chat.name, onClick = { onSelect(chat.id) }).padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OrgAvatar(chat.kind, chat.icon, OrgAvatarSize.SM)
            Column(Modifier.weight(1f)) {
                T(chat.name, 12f, tokens.text.color)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StateLine(chat)
                    if (chat.schedules > 0) Schedules(chat.schedules)
                    chat.lastActiveAt?.let { T(relativeAgo(it, now), 10.5f, tokens.text3.color) }
                }
            }
        }
        if (needs > 0) NeedsBadge(needs, Modifier.testTag("org-needs-${chat.id}"))
        OrgButton("Keep as agent", null, Modifier.testTag("org-keep-${chat.id}")) {
            val superior = row.superior.takeIf { it.kind != OrgNodeKind.ASSISTANT }?.id
            onDialog(OrgDialog.Add(chat.projectName, chat.id, superior, chat.name, chat.providerId))
        }
    }
}
