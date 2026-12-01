package dev.ohmyoops.ppm.app.ui.org

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.AppOrg
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.OrgAddAgentSeed
import dev.ohmyoops.ppm.app.OrgOpenRequest
import dev.ohmyoops.ppm.app.org
import dev.ohmyoops.ppm.app.rememberOrgFeed
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.kit.DrawerToolTileItem
import dev.ohmyoops.ppm.design.kit.HoverTooltip
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.org.canTurnIntoAgent
import dev.ohmyoops.ppm.state.windows.WindowVisualState
import dev.ohmyoops.ppm.state.workspace.isWindowPanelId
import dev.ohmyoops.ppm.state.workspace.windowIdFromPanelId

/*
 * The ways into the chart (`nav-section-rail.tsx`, `mobile-drawer.tsx`, the chat's ··· menu and the
 * session context menu): each shown only while the chart is on, which also hides them on a server
 * without one.
 */

/** Whether the chart's window is on screen (not minimized): the rail button is lit. */
private fun orgShown(model: AppModel): Boolean {
    val panel = model.layout?.panels?.values?.firstOrNull { p -> p.tabs.any { it.id == AppOrg.TAB_ID } } ?: return false
    if (!isWindowPanelId(panel.id)) return false
    val id = windowIdFromPanelId(panel.id) ?: return false
    val win = model.windowState.windows[id] ?: return false
    return win.state != WindowVisualState.Minimized
}

/** The rail's "Agent team" button: a red count of the chats on the chart that wait on the user. */
@Composable
fun OrgRailButton(model: AppModel) {
    val org = rememberOrgFeed(model)
    if (!org.enabled) return
    val tokens = LocalPpmTokens.current
    val needs = org.needs
    val label = if (needs > 0) "Agent team · $needs waiting on you" else "Agent team"
    val active = orgShown(model)
    val shape = RoundedCornerShape(10.dp)
    HoverTooltip(label = label) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(shape)
                    .background(if (active) tokens.accentWash.color else Color.Transparent)
                    .semantics { contentDescription = label }
                    .ppmClickable(pressedColor = tokens.panel2.color, hoverColor = tokens.panel2.color, shape = shape) { model.org.open() }
                    .testTag("rail-org-chart"),
                contentAlignment = Alignment.Center,
            ) {
                PpmIcon(ProductIcon.Users, 18.dp, if (active) tokens.accent.color else tokens.text.color)
            }
            if (needs > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .offset((-2).dp, 2.dp)
                        .defaultMinSize(minWidth = 16.dp, minHeight = 16.dp)
                        .background(tokens.error.color, RoundedCornerShape(999.dp))
                        .padding(horizontal = 4.dp)
                        .testTag("rail-org-chart-count"),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(if (needs > 99) "99+" else "$needs", style = ppmText(9.5f, FontWeight.SemiBold).copy(color = Color.White))
                }
            }
        }
    }
}

/** The phone drawer's "Team" tile, while the chart is on: red with the chats waiting on the user. */
@Composable
fun orgDrawerTile(model: AppModel, onClick: () -> Unit): DrawerToolTileItem? {
    val org = rememberOrgFeed(model)
    if (!org.enabled) return null
    val tokens = LocalPpmTokens.current
    val needs = org.needs
    return DrawerToolTileItem(
        id = AppOrg.TAB_ID,
        title = "Team",
        subtitle = if (needs > 0) "$needs waiting" else "Agents",
        icon = ProductIcon.Users,
        dotColor = if (needs > 0) tokens.error.color else null,
        subtitleColor = if (needs > 0) tokens.error.color else null,
        onClick = onClick,
    )
}

/**
 * What a chat's menus offer about its place in the team (`chat-more-menu.tsx`, `session-context-menu.tsx`):
 * the agent row ("Show on chart") when the chat is an agent, else "Turn into agent" when it may become one.
 */
class OrgChatMenu(
    /** The agent's title, for the row that shows it on the chart; null when the chat is no agent. */
    val agentTitle: String?,
    val onShowAgent: (() -> Unit)?,
    val onTurnIntoAgent: (() -> Unit)?,
)

/** The chat's org rows, or null when the chart is off (or absent) and nothing is offered. */
@Composable
fun rememberOrgChatMenu(
    model: AppModel,
    project: String?,
    sessionId: String?,
    providerId: String?,
    title: String?,
    design: Boolean,
    assistant: Boolean,
    manager: Boolean,
): OrgChatMenu? {
    val org = rememberOrgFeed(model)
    if (!org.enabled || sessionId.isNullOrEmpty() || project.isNullOrEmpty()) return null
    val mark = org.agents[sessionId]
    if (mark != null && mark.shown) {
        return OrgChatMenu(mark.title, { model.org.open(OrgOpenRequest(select = sessionId)) }, null)
    }
    // A manager chat is offered it too: its form only takes a title and an icon.
    if (!canTurnIntoAgent(org.view, org.agents, sessionId, design = design, assistant = assistant)) return null
    return OrgChatMenu(null, null) {
        model.org.open(OrgOpenRequest(addAgent = OrgAddAgentSeed(project = project, sessionId = sessionId, title = title, providerId = providerId, manager = manager)))
    }
}

/**
 * The agent's icon for a chat tab, in place of the provider's logo (`draggable-tab.tsx`): only for an
 * active agent that is not the project's manager. Null when the tab keeps its usual icon.
 */
@Composable
fun orgAgentTabIcon(model: AppModel, sessionId: String?): androidx.compose.ui.graphics.vector.ImageVector? {
    if (sessionId.isNullOrEmpty()) return null
    val org = rememberOrgFeed(model)
    if (!org.enabled) return null
    val mark = org.agents[sessionId]?.takeIf { it.shown } ?: return null
    return orgIconVector(mark.icon)
}

/** [rememberOrgChatMenu] for an open chat tab: its design and manager facts read the way the manager menu reads them. */
@Composable
fun rememberChatOrgMenu(model: AppModel, tab: dev.ohmyoops.ppm.app.ChatTab): OrgChatMenu? {
    val session = tab.session
    val design = (model.tabMetadata(tab.tabId)?.get("designSlug") as? kotlinx.serialization.json.JsonPrimitive)?.content
    val managers = model.assistant.store?.view?.collectAsState()?.value
    return rememberOrgChatMenu(
        model = model,
        project = tab.project,
        sessionId = session?.id,
        providerId = tab.providerId,
        title = session?.title,
        design = !design.isNullOrEmpty() || session?.designSlug != null,
        assistant = dev.ohmyoops.ppm.protocol.isAssistantProject(tab.project),
        manager = session?.manager == true || (session != null && managers?.isManagerChat(session.id) == true),
    )
}
