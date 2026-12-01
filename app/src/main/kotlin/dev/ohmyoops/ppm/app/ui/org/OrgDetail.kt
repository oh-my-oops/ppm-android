package dev.ohmyoops.ppm.app.ui.org

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.tablet.dashedBorder
import dev.ohmyoops.ppm.app.ui.tasks.IconBtn
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.client.OrgChatState
import dev.ohmyoops.ppm.state.org.OrgLevel
import dev.ohmyoops.ppm.state.org.chatsPillText
import dev.ohmyoops.ppm.state.org.OrgNode
import dev.ohmyoops.ppm.state.org.OrgNodeKind
import dev.ohmyoops.ppm.state.org.OrgTreeModel
import dev.ohmyoops.ppm.state.org.ascend
import dev.ohmyoops.ppm.state.org.descend
import dev.ohmyoops.ppm.state.org.hasLevelBelow
import dev.ohmyoops.ppm.state.org.nodeNeeds

/** What the chart can open on top of itself, one at a time (`OrgDialog`). */
sealed interface OrgDialog {
    /** Add agent: for an existing chat, under a superior, in a project — each optional. */
    data class Add(
        val project: String? = null,
        val sessionId: String? = null,
        val superiorSessionId: String? = null,
        val title: String? = null,
        val providerId: String? = null,
        /** The chat is the project's manager: it keeps its place and only takes a title and an icon. */
        val manager: Boolean = false,
    ) : OrgDialog

    data class Profile(val id: String) : OrgDialog
    data class Superior(val id: String) : OrgDialog
    data class Department(val id: String) : OrgDialog
    data class Departments(val project: String) : OrgDialog
    data class Remove(val id: String) : OrgDialog
}

/** What a node's buttons do that is not a form (`OrgActions`). */
class OrgNodeActions(
    val openChat: (OrgNode) -> Unit,
    val openTask: (OrgNode) -> Unit,
    val archive: (OrgNode) -> Unit,
    val restore: (OrgNode) -> Unit,
)

/** Who made the node: the user, the Assistant or a chat; for a plain chat, who started it. */
fun orgCreatedBy(node: OrgNode, model: OrgTreeModel): String {
    if (node.kind == OrgNodeKind.CHAT) return model.nodes[node.parentId ?: ""]?.name ?: "A chat"
    val m = node.member ?: return if (node.kind == OrgNodeKind.ASSISTANT) "PPM" else "You"
    return when (m.createdByKind) {
        "assistant" -> "PPM Assistant"
        "session" -> m.createdBySession?.let { model.nodes[it]?.name }?.takeIf { it.isNotEmpty() } ?: "Another chat"
        else -> "You"
    }
}

@Composable
private fun DetailRow(label: String, content: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    Row(Modifier.fillMaxWidth().heightIn(min = 30.dp).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        T(label, 12f, tokens.text3.color, Modifier.width(88.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.borderSoft.color))
}

@Composable
private fun Tag(text: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
    BasicText(
        text,
        Modifier.height(17.dp).background(bg, RoundedCornerShape(5.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
        style = ppmText(10f).copy(color = fg),
        maxLines = 1,
    )
}

/**
 * The detail of one node (`OrgNodeDetail`), the same body in the tablet's side panel and the
 * phone's sheet. [onViewMergedRules] opens the node's merged rules — the rules screen provides it;
 * without one the button is off and a note says the view is coming.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrgNodeDetail(
    node: OrgNode,
    model: OrgTreeModel,
    actions: OrgNodeActions,
    onDialog: (OrgDialog) -> Unit,
    onSelect: (String) -> Unit,
    onViewMergedRules: ((OrgNode) -> Unit)?,
) {
    val tokens = LocalPpmTokens.current
    val member = node.member
    val parent = node.parentId?.let { model.nodes[it] }
    val dept = node.departmentId?.let { model.departments[it] }
    val isAgent = node.kind == OrgNodeKind.AGENT
    val canAddUnder = node.kind != OrgNodeKind.CHAT && !node.archived
    val project = node.projectName
    Column(Modifier.fillMaxWidth().testTag("org-detail-${node.id}"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OrgAvatar(node.kind, node.icon, OrgAvatarSize.LG)
            Column(Modifier.weight(1f)) {
                T(node.name, 15f, tokens.text.color, weight = FontWeight.SemiBold)
                node.subtitle?.let { T(it, 12f, tokens.text2.color) }
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    KindBadge(node.kind)
                    project?.let { Tag(it, tokens.surfaceHover.color, tokens.text2.color) }
                    dept?.let { Tag(it.name, tokens.info.opacity(0.12).color, tokens.info.color) }
                }
            }
        }

        Column {
            DetailRow("State") { StateLine(node) }
            if (node.kind != OrgNodeKind.ASSISTANT) {
                DetailRow(if (node.kind == OrgNodeKind.CHAT) "Started by" else "Reports to") {
                    T(parent?.name ?: "PPM Assistant", 12f, tokens.text.color, Modifier.weight(1f, fill = false))
                    if ((isAgent || (node.kind == OrgNodeKind.MANAGER && member != null)) && !node.archived) {
                        IconBtn(ProductIcon.Pencil, "Change superior", Modifier.testTag("org-change-superior"), size = 24.dp) { onDialog(OrgDialog.Superior(node.id)) }
                    }
                }
            }
            if (isAgent || member != null) {
                DetailRow("Department") {
                    T(dept?.name ?: "None", 12f, tokens.text.color, Modifier.weight(1f, fill = false))
                    if (isAgent && !node.archived) {
                        IconBtn(ProductIcon.Pencil, "Change department", Modifier.testTag("org-change-department"), size = 24.dp) { onDialog(OrgDialog.Department(node.id)) }
                    }
                }
            }
            DetailRow("Current task") {
                val task = node.currentTask
                if (task != null) {
                    Row(
                        Modifier.weight(1f, fill = false).clip(RoundedCornerShape(4.dp)).ppmClickable(onClickLabel = task.title) { actions.openTask(node) },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        PpmIcon(ProductIcon.ListTodo, 14.dp, tokens.text3.color)
                        T(task.ref, 12f, tokens.accent.color)
                        T(task.title, 12f, tokens.text.color)
                    }
                } else {
                    T("None", 12f, tokens.text3.color)
                }
            }
            DetailRow("Schedules") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    PpmIcon(ProductIcon.CalendarClock, 14.dp, tokens.text3.color)
                    T(if (node.schedules == 0) "None" else "${node.schedules} schedule" + if (node.schedules == 1) "" else "s", 12f, tokens.text.color)
                }
            }
            DetailRow("Created by") { T(orgCreatedBy(node, model), 12f, tokens.text.color) }
        }

        if (node.chats.isNotEmpty() || node.moreChats > 0) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T("CHATS IT STARTED · ${node.chats.size + node.moreChats}", 10.5f, tokens.text3.color, Modifier.padding(bottom = 4.dp), weight = FontWeight.SemiBold)
                for (c in node.chats) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).ppmClickable(onClickLabel = c.name) { onSelect(c.id) }
                            .padding(horizontal = 6.dp, vertical = 4.dp).testTag("org-detail-chat-${c.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OrgAvatar(c.kind, c.icon, OrgAvatarSize.SM)
                        T(c.name, 12f, tokens.text.color, Modifier.weight(1f))
                        StateLine(c)
                    }
                }
                if (node.moreChats > 0) T("+${node.moreChats} more", 11f, tokens.text3.color, Modifier.padding(horizontal = 6.dp))
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OrgButton(if (node.kind == OrgNodeKind.ASSISTANT) "Open Assistant" else "Open chat", ProductIcon.ExternalLink, Modifier.testTag("org-action-open-chat"), primary = true) { actions.openChat(node) }
            if (canAddUnder) {
                OrgButton(if (node.kind == OrgNodeKind.ASSISTANT) "Add agent" else "Add subordinate", ProductIcon.UserPlus, Modifier.testTag("org-action-add-subordinate")) {
                    onDialog(OrgDialog.Add(project = project, superiorSessionId = if (node.kind == OrgNodeKind.ASSISTANT) null else node.id))
                }
            }
            if (node.kind == OrgNodeKind.CHAT && project != null) {
                OrgButton("Turn into agent", ProductIcon.UserPlus, Modifier.testTag("org-action-turn-into-agent")) {
                    onDialog(OrgDialog.Add(project, node.id, node.parentId, node.name, node.providerId))
                }
            }
        }

        if (isAgent || (node.kind == OrgNodeKind.MANAGER && member != null)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.borderSoft.color))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OrgButton("Edit title and icon", ProductIcon.Pencil, Modifier.testTag("org-action-edit-profile")) { onDialog(OrgDialog.Profile(node.id)) }
                if (isAgent) {
                    if (node.archived) {
                        OrgButton("Restore", ProductIcon.Undo2, Modifier.testTag("org-action-restore")) { actions.restore(node) }
                    } else {
                        OrgButton("Archive", ProductIcon.Archive, Modifier.testTag("org-action-archive")) { actions.archive(node) }
                    }
                }
                OrgButton("Remove role", ProductIcon.Trash2, Modifier.testTag("org-action-remove-role"), danger = true) { onDialog(OrgDialog.Remove(node.id)) }
                OrgButton("View merged rules", ProductIcon.ScrollText, Modifier.testTag("org-action-merged-rules"), enabled = onViewMergedRules != null) { onViewMergedRules?.invoke(node) }
            }
            if (onViewMergedRules == null) T("The merged rules view arrives with the rules screen.", 11f, tokens.text3.color, Modifier.testTag("org-merged-rules-note"), maxLines = 2)
        }
    }
}

@Composable
private fun LevelRow(node: OrgNode, onGo: () -> Unit, onDetail: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val needs = nodeNeeds(node)
    // A node with chats leads down a level too: its chats are folded there until tapped.
    val below = node.kind != OrgNodeKind.CHAT && hasLevelBelow(node, showChats = true)
    val chatCount = node.chats.size + node.moreChats
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).border(1.dp, tokens.border.color, shape).background(tokens.panel.color).padding(end = 6.dp)
            .testTag("org-row-${node.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 44.dp).ppmClickable(onClickLabel = node.name, onClick = if (below) onGo else onDetail).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OrgAvatar(node.kind, node.icon, if (node.kind == OrgNodeKind.CHAT) OrgAvatarSize.SM else OrgAvatarSize.MD)
            Column(Modifier.weight(1f)) {
                T(node.name, 13f, tokens.text.color, weight = FontWeight.SemiBold)
                if (node.subtitle != null && node.subtitle != node.name) T(node.subtitle.orEmpty(), 11f, tokens.text2.color)
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StateLine(node)
                    if (node.schedules > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            PpmIcon(ProductIcon.CalendarClock, 12.dp, tokens.text3.color)
                            T("${node.schedules}", 10.5f, tokens.text3.color)
                        }
                    }
                    if (node.kind != OrgNodeKind.CHAT && chatCount > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            PpmIcon(ProductIcon.MessageSquare, 12.dp, tokens.text3.color)
                            T("$chatCount", 10.5f, tokens.text3.color)
                        }
                    }
                }
            }
            if (needs > 0) NeedsBadge(needs)
            if (below) PpmIcon(ProductIcon.ChevronRight, 16.dp, tokens.text3.color)
        }
        IconBtn(ProductIcon.Info, "Details of ${node.name}", Modifier.testTag("org-row-details-${node.id}"), size = 36.dp, onClick = onDetail)
    }
}

/**
 * The chart on a phone (`OrgPhoneLevels`): one level at a time, so nothing scrolls sideways. The node
 * in focus sits on top with its actions, its reports are listed under it by department, a tap on a
 * row goes down a level (or opens its sheet when nothing is below it), the breadcrumb climbs back.
 * The focus node's chats are folded into one "N chats" button and listed only once it is tapped.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrgPhoneLevels(
    level: OrgLevel,
    onPath: (List<String>) -> Unit,
    /** Nodes whose chats the reader unfolded; every other node's chats stay one button. */
    openChats: Set<String>,
    onToggleChats: (String) -> Unit,
    onDetail: (String) -> Unit,
    onDialog: (OrgDialog) -> Unit,
    actions: OrgNodeActions,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val current = level.current
    val chatCount = current.chats.size + current.moreChats
    val chatsOpen = chatCount > 0 && current.id in openChats
    val total = current.reports.size
    val needs = nodeNeeds(current)
    androidx.compose.foundation.lazy.LazyColumn(
        modifier.testTag("org-phone"),
        // Room at the bottom for the floating Add agent button.
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 72.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "crumbs") {
            FlowRow(verticalArrangement = Arrangement.Center, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (level.path.isNotEmpty()) {
                    IconBtn(ProductIcon.ArrowLeft, "Up one level", Modifier.testTag("org-up"), size = 32.dp, tint = tokens.text2.color) { onPath(ascend(level.path)) }
                }
                level.crumbs.forEachIndexed { i, c ->
                    Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (i > 0) PpmIcon(ProductIcon.ChevronRight, 12.dp, tokens.text3.color)
                        if (i == level.crumbs.size - 1) {
                            T(c.name, 12f, tokens.text.color, Modifier.padding(start = 4.dp), weight = FontWeight.SemiBold)
                        } else {
                            T(
                                c.name, 12f, tokens.text2.color,
                                Modifier.clip(RoundedCornerShape(50)).ppmClickable(onClickLabel = c.name) { onPath(level.path.take(i)) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp).testTag("org-crumb-${c.id}"),
                            )
                        }
                    }
                }
            }
        }
        item(key = "focus") {
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier.fillMaxWidth().padding(top = 6.dp).border(3.dp, tokens.accentWash.color, RoundedCornerShape(18.dp)).padding(2.dp)
                    .clip(shape).border(1.dp, tokens.accent.color, shape).background(tokens.panel.color).padding(12.dp)
                    .testTag("org-focus-${current.id}"),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OrgAvatar(current.kind, current.icon, OrgAvatarSize.LG)
                    Column(Modifier.weight(1f)) {
                        T(current.name, 14f, tokens.text.color, weight = FontWeight.SemiBold)
                        current.subtitle?.let { T(it, 12f, tokens.text2.color) }
                    }
                    KindBadge(current.kind)
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StateLine(current)
                    if (current.schedules > 0) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            PpmIcon(ProductIcon.CalendarClock, 12.dp, tokens.text3.color)
                            T("${current.schedules}", 11f, tokens.text3.color)
                        }
                    }
                    if (needs > 0) T("$needs waiting on you", 11f, tokens.error.color)
                }
                FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OrgButton(if (current.kind == OrgNodeKind.ASSISTANT) "Open Assistant" else "Open chat", ProductIcon.ExternalLink, primary = true) { actions.openChat(current) }
                    OrgButton(if (current.kind == OrgNodeKind.ASSISTANT) "Add agent" else "Add", ProductIcon.UserPlus, Modifier.testTag("org-focus-add")) {
                        onDialog(OrgDialog.Add(project = current.projectName, superiorSessionId = if (current.kind == OrgNodeKind.ASSISTANT) null else current.id))
                    }
                    if (current.kind != OrgNodeKind.ASSISTANT) {
                        OrgButton("Details", ProductIcon.Info, Modifier.testTag("org-focus-details")) { onDetail(current.id) }
                    }
                }
            }
        }
        item(key = "reports-head") {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                T("REPORTS · $total", 10.5f, tokens.text3.color, weight = FontWeight.SemiBold)
            }
        }
        if (total == 0 && chatCount == 0) {
            item(key = "empty") {
                T("Nothing reports to ${current.name} yet.", 12f, tokens.text3.color, Modifier.fillMaxWidth().padding(vertical = 24.dp), maxLines = 2)
            }
        }
        for (g in level.groups) {
            val dept = g.department
            if (dept != null) {
                item(key = "dept-" + dept.id) {
                    Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PpmIcon(ProductIcon.FolderTree, 12.dp, tokens.info.color)
                        T(dept.name, 10.5f, tokens.info.color, weight = FontWeight.SemiBold)
                    }
                }
            }
            for (n in g.nodes) {
                item(key = "row-" + n.id) { LevelRow(n, onGo = { onPath(descend(level.path, n.id)) }, onDetail = { onDetail(n.id) }) }
            }
        }
        if (chatCount > 0) {
            item(key = "chats-pill") {
                ChatsButton(current.id, chatCount, chatsOpen, needs = current.chats.any { it.state == OrgChatState.NEEDS }) { onToggleChats(current.id) }
            }
        }
        if (chatsOpen) {
            for (n in current.chats) item(key = "chat-" + n.id) { LevelRow(n, onGo = { onDetail(n.id) }, onDetail = { onDetail(n.id) }) }
            if (current.moreChats > 0) item(key = "more") { T("+${current.moreChats} more chats", 11f, tokens.text3.color) }
        }
    }
}

/** The focus node's folded chats on a phone: "N chats" (a red dot when one waits on the user), or "Hide chats" once open. */
@Composable
private fun ChatsButton(ownerId: String, count: Int, open: Boolean, needs: Boolean, onToggle: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(50)
    val label = chatsPillText(count, open)
    Row(
        Modifier.padding(top = 4.dp).heightIn(min = 32.dp).clip(shape).dashedBorder(1.dp, tokens.border.color, 16.dp)
            .ppmClickable(shape = shape, onClickLabel = label, onClick = onToggle)
            .padding(horizontal = 12.dp).testTag("org-chats-pill-$ownerId"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(if (open) ProductIcon.ChevronUp else ProductIcon.MessageSquare, 14.dp, tokens.text2.color)
        T(label, 12f, tokens.text2.color)
        if (needs && !open) Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(tokens.error.color))
    }
}
