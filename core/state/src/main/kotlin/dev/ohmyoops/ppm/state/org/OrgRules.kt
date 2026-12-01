package dev.ohmyoops.ppm.state.org

import dev.ohmyoops.ppm.client.OrgChatState
import dev.ohmyoops.ppm.client.OrgView

/*
 * The chart's pure rules beside the tree: the phone's level-by-level reading (`org-levels.ts`), whom an
 * agent may report to (`org-superiors.ts`), drag-to-reparent (`org-reparent.ts`), which chats are
 * agents (`org-agent-index.ts`) and the store's counts and timings (`org-store.ts`).
 */

// ---- Levels (the phone) ----

data class OrgLevel(
    /** Ids from the Assistant (exclusive) to the node in focus, each a report of the one before. */
    val path: List<String>,
    /** The Assistant, then each step of [path]: the breadcrumb. */
    val crumbs: List<OrgNode>,
    val current: OrgNode,
    val groups: List<OrgReportGroup>,
    /** The focus node's own chats, when the reader asked for them. */
    val chats: List<OrgNode>,
)

/** The deepest prefix of [path] that is still a chain of reports in [model]. */
fun levelAt(model: OrgTreeModel, path: List<String>, showChats: Boolean): OrgLevel {
    val crumbs = arrayListOf(model.root)
    val kept = ArrayList<String>()
    for (id in path) {
        val next = crumbs.last().reports.firstOrNull { it.id == id } ?: break
        crumbs += next
        kept += id
    }
    val current = crumbs.last()
    return OrgLevel(kept, crumbs, current, groupReports(current, model.departments), if (showChats) current.chats else emptyList())
}

fun descend(path: List<String>, id: String): List<String> = path + id

fun ascend(path: List<String>, steps: Int = 1): List<String> = path.take(maxOf(0, path.size - steps))

/** Whether a row leads somewhere when tapped: it has reports, or chats the reader asked to see. */
fun hasLevelBelow(node: OrgNode, showChats: Boolean): Boolean = node.reports.isNotEmpty() || (showChats && node.chats.isNotEmpty())

// ---- Superiors ----

enum class SuperiorKind { DEFAULT, ASSISTANT, MANAGER, AGENT }

/** One choice of the "Reports to" picker; [value] is what the API takes, null meaning "no explicit superior". */
data class SuperiorChoice(val value: String?, val label: String, val hint: String, val kind: SuperiorKind)

/** Whom an agent may report to: never itself or anyone below it, which would loop. The server checks again. */
fun validSuperiors(model: OrgTreeModel, projectName: String, selfId: String? = null, isManager: Boolean = false): List<SuperiorChoice> {
    val project = model.projects.firstOrNull { it.name == projectName }
    val out = arrayListOf(
        SuperiorChoice(null, "Default", if (project?.managerSessionId != null) "The project's manager chat" else "The PPM Assistant", SuperiorKind.DEFAULT),
    )
    model.root.sessionId?.let { out += SuperiorChoice(it, "PPM Assistant", "Reports straight to the Assistant", SuperiorKind.ASSISTANT) }
    // A manager chat reports only to the Assistant.
    if (isManager) return out
    val below = if (selfId != null) descendantIds(model.nodes[selfId] ?: model.root) else emptySet()
    val managerId = project?.managerSessionId
    if (managerId != null && managerId != selfId) {
        out += SuperiorChoice(managerId, model.nodes[managerId]?.name ?: "Manager", "Manager chat", SuperiorKind.MANAGER)
    }
    for (n in model.nodes.values) {
        if (n.kind != OrgNodeKind.AGENT || n.projectName != projectName || n.archived) continue
        if (n.id == selfId || n.id in below || n.id == ASSISTANT_NODE_ID) continue
        out += SuperiorChoice(n.id, n.name, n.subtitle ?: "Agent", SuperiorKind.AGENT)
    }
    return out
}

// ---- Drag to reparent ----

/** Only an active agent can be moved: a manager reports to the Assistant, a chat to who started it. */
fun canDragNode(node: OrgNode): Boolean = node.kind == OrgNodeKind.AGENT && !node.archived && node.member != null

/**
 * The superior to store when [dragId] is dropped on [targetId], or null when the drop is not one: the
 * target is not a valid superior for the agent, or is already the node it reports to.
 */
fun dropSuperior(model: OrgTreeModel, dragId: String, targetId: String): String? {
    val dragged = model.nodes[dragId] ?: return null
    if (!canDragNode(dragged)) return null
    val project = dragged.projectName ?: return null
    val target = model.nodes[targetId] ?: return null
    if (target.kind == OrgNodeKind.CHAT) return null
    val key = target.sessionId ?: target.id
    val choice = validSuperiors(model, project, selfId = dragId).firstOrNull { it.value != null && it.value == key } ?: return null
    if (dragged.parentId == targetId) return null
    return choice.value
}

/** Every node [dragId] may be dropped on, worked out once when a drag starts. */
fun dropTargets(model: OrgTreeModel, dragId: String): Map<String, String> {
    val out = LinkedHashMap<String, String>()
    for (id in model.nodes.keys) dropSuperior(model, dragId, id)?.let { out[id] = it }
    return out
}

// ---- Agent marks ----

data class OrgAgentMark(
    val title: String,
    val icon: String,
    val projectName: String,
    val archived: Boolean,
    /** The project's manager chat: it keeps its own "Manager" marker rather than the agent one. */
    val manager: Boolean,
) {
    /** Whether lists, tabs and menus show the agent mark: not for an archived agent or the manager chat. */
    val shown: Boolean get() = !archived && !manager
}

/** Which chats are agents, in one pass, so a list of hundreds of rows asks a map rather than the chart. */
fun indexAgents(view: OrgView?): Map<String, OrgAgentMark> {
    if (view == null || !view.enabled) return emptyMap()
    val out = HashMap<String, OrgAgentMark>()
    for (p in view.projects) for (m in p.members) {
        out[m.sessionId] = OrgAgentMark(m.title, m.icon, p.name, m.archived, p.manager?.sessionId == m.sessionId)
    }
    return out
}

/**
 * Whether "Turn into agent" is offered: the chart is on, the chat is no design chat, no Assistant and
 * not on the team yet. A project's manager chat is offered it too (66af192b7): it keeps its role and
 * only takes a title and an icon of its own.
 */
fun canTurnIntoAgent(
    view: OrgView?,
    agents: Map<String, OrgAgentMark>,
    sessionId: String,
    design: Boolean = false,
    assistant: Boolean = false,
): Boolean = view?.enabled == true && !design && !assistant && sessionId !in agents

// ---- Store ----

/** A read younger than this is reused when a view mounts (`ORG_REUSE_MS`). */
const val ORG_REUSE_MS = 15_000L

/** Live state changes re-read the chart at most this often (`ORG_LIVE_THROTTLE_MS`). */
const val ORG_LIVE_THROTTLE_MS = 2_000L

/** Chats on the chart that wait on the user, for the rail's red count: managers, active agents and child chats. */
fun countOrgNeeds(view: OrgView?): Int {
    if (view == null || !view.enabled) return 0
    var n = 0
    for (p in view.projects) {
        if (p.manager?.state == OrgChatState.NEEDS) n += 1
        for (m in p.members) if (m.sessionId != p.manager?.sessionId && !m.archived && m.state == OrgChatState.NEEDS) n += 1
        for (c in p.children) if (c.state == OrgChatState.NEEDS) n += 1
    }
    return n
}

/** How long a live refresh waits so reads stay [ORG_LIVE_THROTTLE_MS] apart (a trailing throttle). */
fun nextLiveDelay(now: Long, lastRead: Long): Long = minOf(ORG_LIVE_THROTTLE_MS, maxOf(0L, ORG_LIVE_THROTTLE_MS - (now - lastRead)))

/** The project the chart shows: a saved one no longer on the chart reads as all (null). */
fun orgProjectFilter(saved: String?, view: OrgView?): String? =
    saved?.takeIf { s -> view?.projects?.any { it.name == s } == true }
