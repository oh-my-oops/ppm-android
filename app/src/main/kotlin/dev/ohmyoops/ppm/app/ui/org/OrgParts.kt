package dev.ohmyoops.ppm.app.ui.org

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.rememberOrgFeed
import dev.ohmyoops.ppm.app.ui.BottomSheet
import dev.ohmyoops.ppm.app.ui.WebDialog
import dev.ohmyoops.ppm.app.ui.tablet.dashedBorder
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.app.ui.tasks.txt
import dev.ohmyoops.ppm.client.OrgChatState
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.vector
import dev.ohmyoops.ppm.state.org.OrgNode
import dev.ohmyoops.ppm.state.org.OrgNodeKind
import dev.ohmyoops.ppm.state.org.nodeNeeds

/*
 * The small pieces every view of the chart shares (`org-node-parts.tsx`, `org-node-card.tsx`,
 * `org-sheet.tsx`, `chat/org-agent-badge.tsx`): the avatar, the state dot and line, the kind badge,
 * the card a node is drawn as, the buttons, and the form shell (a sheet on a phone, a dialog on a tablet).
 */

enum class OrgAvatarSize(val box: Dp, val radius: Dp, val icon: Dp) { SM(24.dp, 7.dp, 12.dp), MD(30.dp, 9.dp, 16.dp), LG(44.dp, 13.dp, 20.dp) }

@Composable
fun OrgAvatar(kind: OrgNodeKind, icon: String?, size: OrgAvatarSize = OrgAvatarSize.MD) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(size.radius)
    val (bg, fg, ring) = when (kind) {
        OrgNodeKind.ASSISTANT -> Triple(tokens.accent.color, tokens.accentFg.color, Color.Transparent)
        OrgNodeKind.MANAGER -> Triple(tokens.accent.opacity(0.15).color, tokens.accent.color, tokens.accent.opacity(0.35).color)
        OrgNodeKind.AGENT -> Triple(tokens.accent2.opacity(0.15).color, tokens.accent2.color, tokens.accent2.opacity(0.4).color)
        OrgNodeKind.CHAT -> Triple(Color.Transparent, tokens.text3.color, tokens.border.color)
    }
    Box(Modifier.size(size.box)) {
        Box(Modifier.size(size.box).clip(shape).background(bg).border(1.dp, ring, shape), contentAlignment = Alignment.Center) {
            PpmIcon(if (kind == OrgNodeKind.CHAT) ProductIcon.MessageSquare.vector else if (kind == OrgNodeKind.ASSISTANT) ProductIcon.Bot.vector else orgIconVector(icon), size.icon, fg)
        }
        if (kind == OrgNodeKind.AGENT) {
            Box(
                Modifier.align(Alignment.BottomEnd).offset(3.dp, 3.dp).size(10.dp)
                    .border(2.dp, tokens.panel.color, RoundedCornerShape(4.dp)).padding(2.dp)
                    .background(tokens.accent2.color, RoundedCornerShape(2.dp)),
            )
        }
    }
}

/** `working`, `needs`, `idle`, or `archived` for an archived node. */
fun stateKey(node: OrgNode): String = if (node.archived) "archived" else node.state

val ORG_STATE_TEXT = mapOf(OrgChatState.WORKING to "Working", OrgChatState.NEEDS to "Needs you", OrgChatState.IDLE to "Idle", "archived" to "Archived")

@Composable
fun StatusDot(state: String, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val m = modifier.size(7.dp).clip(CircleShape)
    when (state) {
        OrgChatState.WORKING -> Box(modifier.size(13.dp).clip(CircleShape).background(tokens.success.opacity(0.18).color), contentAlignment = Alignment.Center) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(tokens.success.color))
        }
        OrgChatState.NEEDS -> Box(m.background(tokens.error.color))
        "archived" -> Box(m.border(1.5.dp, tokens.text3.color, CircleShape))
        else -> Box(m.background(tokens.text3.opacity(0.7).color))
    }
}

@Composable
fun StateLine(node: OrgNode, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val key = stateKey(node)
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(13.dp), contentAlignment = Alignment.Center) { StatusDot(key) }
        T(
            ORG_STATE_TEXT[key].orEmpty(), 10.5f,
            if (key == OrgChatState.NEEDS) tokens.error.color else tokens.text2.color,
            weight = if (key == OrgChatState.NEEDS) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

@Composable
fun KindBadge(kind: OrgNodeKind) {
    if (kind == OrgNodeKind.CHAT) return
    val tokens = LocalPpmTokens.current
    val agent = kind == OrgNodeKind.AGENT
    val label = when (kind) { OrgNodeKind.ASSISTANT -> "Assistant"; OrgNodeKind.MANAGER -> "Manager"; else -> "Agent" }
    BasicText(
        label,
        Modifier.height(17.dp)
            .background((if (agent) tokens.accent2.opacity(0.15) else tokens.accent.opacity(0.12)).color, RoundedCornerShape(5.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
        style = ppmText(10f, FontWeight.SemiBold).copy(color = if (agent) tokens.accent2.color else tokens.accent.color),
        maxLines = 1,
    )
}

/** The red count on a node: how many chats below it (or the chat itself) wait on the user. */
@Composable
fun NeedsBadge(count: Int, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    Box(
        modifier.heightIn(min = 17.dp).sizeIn(minWidth = 17.dp).border(2.dp, tokens.bgSolid.color, CircleShape).padding(2.dp)
            .clip(CircleShape).background(tokens.error.color).padding(horizontal = 3.dp)
            .semantics { contentDescription = "$count waiting on you" },
        contentAlignment = Alignment.Center,
    ) {
        BasicText("$count", style = ppmText(10f, FontWeight.Bold).copy(color = Color.White, textAlign = TextAlign.Center), maxLines = 1)
    }
}

/**
 * One node as a card of the tree (`OrgNodeCard`): avatar, name and title, state, schedules and task,
 * the red needs count at its corner. [glow] is the drop-target highlight while an agent is dragged:
 * 0 none, 1 a valid target, 2 the one under the finger.
 */
@Composable
fun OrgNodeCard(node: OrgNode, selected: Boolean, modifier: Modifier = Modifier, glow: Int = 0, dimmed: Boolean = false, onSelect: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val chat = node.kind == OrgNodeKind.CHAT
    val shape = RoundedCornerShape(12.dp)
    val needs = nodeNeeds(node)
    val border = when {
        glow == 2 -> tokens.success.color
        glow == 1 -> tokens.success.opacity(0.6).color
        selected -> tokens.accent.color
        else -> tokens.border.color
    }
    val label = node.name + (node.subtitle?.let { ", $it" } ?: "")
    Box(modifier.alpha(if (dimmed) 0.5f else if (node.archived) 0.6f else 1f)) {
        Column(
            Modifier
                .let { if (selected || glow > 0) it.border(3.dp, (if (glow > 0) tokens.success.opacity(if (glow == 2) 0.35 else 0.18) else tokens.accentWash).color, RoundedCornerShape(14.dp)).padding(2.dp) else it.padding(2.dp) }
                .clip(shape)
                .background(if (chat) Color.Transparent else tokens.panel.color)
                .let { if (chat) it.dashedBorder(1.dp, border, 12.dp) else it.border(1.dp, border, shape) }
                .ppmClickable(shape = shape, onClickLabel = label, onClick = onSelect)
                .semantics { contentDescription = label }
                .testTag("org-node-${node.id}")
                .padding(horizontal = 8.dp, vertical = if (chat) 6.dp else 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (chat) 4.dp else 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                OrgAvatar(node.kind, node.icon, if (chat) OrgAvatarSize.SM else OrgAvatarSize.MD)
                Column(Modifier.weight(1f)) {
                    T(node.name, if (chat) 11.5f else 12f, if (chat) tokens.text2.color else tokens.text.color, weight = if (chat) FontWeight.Medium else FontWeight.SemiBold)
                    if (!chat && node.subtitle != null && node.subtitle != node.name) T(node.subtitle.orEmpty(), 10.5f, tokens.text2.color)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StateLine(node, Modifier.weight(1f, fill = false))
                Spacer(Modifier.weight(1f))
                if (node.schedules > 0) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        PpmIcon(ProductIcon.CalendarClock, 12.dp, tokens.text3.color)
                        T("${node.schedules}", 10.5f, tokens.text3.color)
                    }
                }
                node.currentTask?.let { task ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        PpmIcon(ProductIcon.ListTodo, 12.dp, tokens.text3.color)
                        T(task.ref, 10.5f, tokens.text3.color)
                    }
                }
            }
        }
        if (needs > 0) NeedsBadge(needs, Modifier.align(Alignment.TopEnd).offset(7.dp, (-7).dp).testTag("org-needs-${node.id}"))
    }
}

/** A text button of the chart (`TEXT_BUTTON` / `PRIMARY_BUTTON` / the destructive one), with a disabled state. */
@Composable
fun OrgButton(
    label: String,
    icon: ProductIcon? = null,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    val fg = when {
        primary -> tokens.accentFg.color
        danger -> tokens.error.color
        else -> tokens.text.color
    }
    Row(
        modifier
            .heightIn(min = if (LocalPpmMobile.current) 36.dp else 30.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(shape)
            .border(1.dp, if (primary) tokens.accent.color else if (danger) tokens.error.opacity(0.4).color else tokens.border.color, shape)
            .background(if (primary) tokens.accent.color else Color.Transparent)
            .ppmClickable(enabled = enabled, shape = shape, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        icon?.let { PpmIcon(it, 14.dp, fg) }
        T(label, 12f, fg, weight = FontWeight.Medium)
    }
}

/** A chip of the toolbar (`CHIP`): lit when [on]. */
@Composable
fun OrgChip(label: String, on: Boolean, modifier: Modifier = Modifier, count: Int? = null, icon: ProductIcon? = null, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(50)
    Row(
        modifier.heightIn(min = 26.dp).clip(shape)
            .border(1.dp, if (on) tokens.accentWashBorder.color else tokens.border.color, shape)
            .background(if (on) tokens.accentWash.color else Color.Transparent)
            .ppmClickable(shape = shape, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        icon?.let { PpmIcon(it, 12.dp, if (on) tokens.accent.color else tokens.text2.color) }
        BasicText(label, style = txt(12f, if (on) tokens.text.color else tokens.text2.color, if (on) FontWeight.Medium else FontWeight.Normal), maxLines = 1)
        count?.let { T("$it", 10.5f, tokens.text3.color) }
    }
}

/**
 * The shell of the chart's forms (`OrgSheet`): a bottom sheet on a phone (title centred, a plain
 * scroller), a dialog on a tablet. [wide] gives the dialog more room.
 */
@Composable
fun OrgSheet(title: String, onDismiss: () -> Unit, wide: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val tokens = LocalPpmTokens.current
    if (LocalPpmMobile.current) {
        BottomSheet(onDismiss = onDismiss) {
            T(title, 15f, tokens.text.color, Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp), weight = FontWeight.SemiBold)
            Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), content = content)
        }
    } else {
        WebDialog(title = title, onDismiss = onDismiss, widest = if (wide) 576.dp else 448.dp) {
            Column(Modifier.fillMaxWidth().heightIn(max = 600.dp).verticalScroll(rememberScrollState()), content = content)
        }
    }
}

/** A labelled field of a form, with its hint under it. */
@Composable
fun OrgField(label: String, hint: String? = null, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    Column(modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        T(label, 11.5f, tokens.text2.color, weight = FontWeight.Medium)
        content()
        hint?.let { T(it, 11f, tokens.text3.color, maxLines = 4) }
    }
}

/** The error line a form shows above its buttons. */
@Composable
fun OrgError(text: String?) {
    if (text == null) return
    T(text, 12f, LocalPpmTokens.current.error.color, Modifier.fillMaxWidth().padding(bottom = 10.dp).testTag("org-form-error"), maxLines = 4)
}

/** A form's buttons, right-aligned. */
@Composable
fun OrgFormButtons(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
        content()
    }
}

/**
 * The agent mark beside a chat's title in the session lists (`OrgAgentBadge`): the agent's own icon
 * and "Agent". None for the project's manager chat (it keeps "Manager") or an archived agent.
 */
@Composable
fun OrgAgentBadge(model: AppModel, sessionId: String) {
    val org = rememberOrgFeed(model)
    if (!org.enabled) return
    val mark = org.agents[sessionId]?.takeIf { it.shown } ?: return
    val tokens = LocalPpmTokens.current
    Row(
        Modifier.height(18.dp).background(tokens.accent2.opacity(0.15).color, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Agent: ${mark.title}" }
            .testTag("org-agent-badge-$sessionId"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PpmIcon(orgIconVector(mark.icon), 12.dp, tokens.accent2.color)
        BasicText("Agent", style = ppmText(10.5f, FontWeight.SemiBold).copy(color = tokens.accent2.color), maxLines = 1)
    }
}
