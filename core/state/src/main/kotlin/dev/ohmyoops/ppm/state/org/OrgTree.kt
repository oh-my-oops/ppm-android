package dev.ohmyoops.ppm.state.org

import dev.ohmyoops.ppm.client.OrgChatInfo
import dev.ohmyoops.ppm.client.OrgChatState
import dev.ohmyoops.ppm.client.OrgDepartment
import dev.ohmyoops.ppm.client.OrgMember
import dev.ohmyoops.ppm.client.OrgTaskRef
import dev.ohmyoops.ppm.client.OrgView

/*
 * The agent team as a tree, built from `GET /api/org` (the web's `org-tree.ts`): the PPM Assistant on
 * top, each project's manager chat under it, agents under whoever they report to, and the chats an
 * org chat started beside its agents (folded until the reader unfolds them). Pure — the tablet chart and the phone's level-by-level list
 * both read this, so they cannot disagree about who sits where.
 */

const val ASSISTANT_NODE_ID = "assistant"

enum class OrgNodeKind { ASSISTANT, MANAGER, AGENT, CHAT }

/**
 * One node. Built once per view and never changed after [buildOrgTree] returns; the lists are
 * filled while building, which is why this is a plain class (identity, not deep equality).
 */
class OrgNode internal constructor(
    /** The chat's session id; [ASSISTANT_NODE_ID] for the Assistant root. */
    val id: String,
    val kind: OrgNodeKind,
    /** The chat's title, else the agent's. */
    val name: String,
    val sessionId: String? = null,
    val providerId: String? = null,
    val projectName: String? = null,
    /** The agent's title, or what the node is; null for a plain chat. */
    val subtitle: String? = null,
    /** Agent icon; null for a chat (drawn as a speech bubble) and for the Assistant. */
    val icon: String? = null,
    val state: String = OrgChatState.IDLE,
    val schedules: Int = 0,
    val currentTask: OrgTaskRef? = null,
    val archived: Boolean = false,
    val departmentId: String? = null,
    val member: OrgMember? = null,
    /** A chat only: running, waiting, scheduled or recently active. */
    val inUse: Boolean = false,
    /** A chat only: its newest activity, ms. */
    val lastActiveAt: Long? = null,
) {
    var parentId: String? = null
        internal set

    /** Chats in this node's subtree (itself included) that wait on the user. */
    var needs: Int = 0
        internal set

    /** Managers and agents reporting here. */
    val reports: List<OrgNode> get() = reportList

    /** Chats this org chat started, newest first (up to the server's cap). */
    val chats: List<OrgNode> get() = chatList

    /** Chats it started beyond those listed. */
    var moreChats: Int = 0
        internal set

    /** Of all its chats, listed or not, how many are in use. */
    var activeChats: Int = 0
        internal set

    internal val reportList = ArrayList<OrgNode>()
    internal val chatList = ArrayList<OrgNode>()

    override fun toString() = "OrgNode($id, $kind, $name)"
}

/** Project facts the forms need: name, its manager chat and its departments. */
data class OrgProjectFacts(val name: String, val managerSessionId: String?, val departments: List<OrgDepartment>)

class OrgTreeModel internal constructor(
    val root: OrgNode,
    val nodes: Map<String, OrgNode>,
    val departments: Map<String, OrgDepartment>,
    val projects: List<OrgProjectFacts>,
    val enabled: Boolean,
)

private fun chatNode(info: OrgChatInfo, projectName: String): OrgNode = OrgNode(
    id = info.sessionId, kind = OrgNodeKind.CHAT, name = info.chatTitle?.trim().takeUnless { it.isNullOrEmpty() } ?: "Chat",
    sessionId = info.sessionId, providerId = info.providerId, projectName = projectName, state = info.state,
    schedules = info.schedules, currentTask = info.currentTask,
    // An older server sends no flag: what it can still tell is a chat that is busy or scheduled.
    inUse = info.inUse ?: (info.state != OrgChatState.IDLE || info.schedules > 0),
    lastActiveAt = info.lastActiveAt,
)

/** Counts, bottom-up, the chats in each subtree that wait on the user. */
private fun countNeeds(node: OrgNode): Int {
    var n = if (node.state == OrgChatState.NEEDS) 1 else 0
    for (r in node.reports) n += countNeeds(r)
    for (c in node.chats) if (c.state == OrgChatState.NEEDS) n += 1
    node.needs = n
    return n
}

/** Only [project]'s part of the chart when it is set; archived agents only with [showArchived]. */
fun buildOrgTree(view: OrgView, project: String? = null, showArchived: Boolean = false): OrgTreeModel {
    val root = OrgNode(
        id = ASSISTANT_NODE_ID, kind = OrgNodeKind.ASSISTANT, name = "PPM Assistant", subtitle = "Assistant for every project",
        sessionId = view.assistantSessionId,
    )
    val nodes = LinkedHashMap<String, OrgNode>()
    nodes[root.id] = root
    val departments = LinkedHashMap<String, OrgDepartment>()
    val projects = ArrayList<OrgProjectFacts>()

    for (p in view.projects) {
        projects += OrgProjectFacts(p.name, p.manager?.sessionId, p.departments)
        for (d in p.departments) departments[d.id] = d
        if (!project.isNullOrEmpty() && project != p.name) continue

        val managerId = p.manager?.sessionId
        val placed = LinkedHashMap<String, OrgNode>()
        p.manager?.let { m ->
            val own = p.members.firstOrNull { it.sessionId == managerId }
            val node = OrgNode(
                id = m.sessionId, kind = OrgNodeKind.MANAGER, sessionId = m.sessionId, providerId = m.providerId, projectName = p.name,
                name = m.chatTitle?.trim().takeUnless { it.isNullOrEmpty() } ?: own?.title?.takeIf { it.isNotEmpty() } ?: "${p.name} manager",
                subtitle = own?.title ?: "Manager of ${p.name}", icon = own?.icon ?: "users", state = m.state,
                schedules = m.schedules, currentTask = m.currentTask, departmentId = own?.departmentId, member = own,
                archived = own?.archivedAt != null,
            )
            node.parentId = ASSISTANT_NODE_ID
            placed[node.id] = node
        }
        for (m in p.members) {
            if (m.sessionId == managerId) continue
            if (m.archived && !showArchived) continue
            placed[m.sessionId] = OrgNode(
                id = m.sessionId, kind = OrgNodeKind.AGENT, sessionId = m.sessionId, providerId = m.providerId, projectName = p.name,
                name = m.chatTitle?.trim().takeUnless { it.isNullOrEmpty() } ?: m.title, subtitle = m.title, icon = m.icon, state = m.state,
                schedules = m.schedules, currentTask = m.currentTask, archived = m.archived, departmentId = m.departmentId, member = m,
            )
        }

        // Parents first, links afterwards, so an agent whose superior is not drawn falls back to the manager.
        val fallback = managerId?.let { placed[it] } ?: root
        val parentOf = HashMap<String, OrgNode>()
        for (node in placed.values) {
            if (node.kind == OrgNodeKind.MANAGER) { parentOf[node.id] = root; continue }
            val to = node.member?.reportsTo
            val asked = when {
                to?.kind == "member" && to.sessionId != null -> placed[to.sessionId]
                to?.kind == "manager" -> placed[managerId ?: ""]
                else -> null
            }
            parentOf[node.id] = if (asked != null && asked !== node) asked else if (to?.kind == "assistant") root else fallback
        }
        // A chain that loops (never sent by the server) is cut by hanging its member under the fallback.
        for (node in placed.values) {
            var at: OrgNode? = parentOf[node.id]
            var i = 0
            while (at != null && at !== root && i < 64) {
                if (at === node) { parentOf[node.id] = if (fallback === node) root else fallback; break }
                at = parentOf[at.id]
                i++
            }
        }
        for (node in placed.values) {
            val parent = parentOf.getValue(node.id)
            node.parentId = parent.id
            parent.reportList += node
            nodes[node.id] = node
        }
        val listed = HashMap<String, Int>()
        for (c in p.children) {
            val parent = placed[c.parentSessionId ?: continue] ?: continue
            val node = chatNode(c, p.name)
            node.parentId = parent.id
            parent.chatList += node
            nodes[node.id] = node
            listed[parent.id] = (listed[parent.id] ?: 0) + 1
        }
        for (parent in placed.values) {
            parent.moreChats = maxOf(0, (p.childCounts[parent.id] ?: 0) - (listed[parent.id] ?: 0))
            parent.activeChats = p.activeChildCounts[parent.id] ?: parent.chats.count { it.inUse }
        }
    }
    countNeeds(root)
    return OrgTreeModel(root, nodes, departments, projects, view.enabled)
}

/** A node's reports in one department, or (department null) those in none. */
data class OrgReportGroup(val department: OrgDepartment?, val nodes: List<OrgNode>)

/**
 * A node's reports grouped by department, departments in first-seen order, the rest last. A report
 * in its superior's own department joins the rest: it is drawn inside the zone its superior already
 * sits in, so the department reads as one zone with its name once. Reports in two different branches
 * still get a zone each, under each superior.
 */
fun groupReports(node: OrgNode, departments: Map<String, OrgDepartment>): List<OrgReportGroup> {
    val groups = LinkedHashMap<String, MutableList<OrgNode>>()
    val loose = ArrayList<OrgNode>()
    for (r in node.reports) {
        val dept = r.departmentId?.let { departments[it] }
        if (dept == null || dept.id == node.departmentId) loose += r else groups.getOrPut(dept.id) { ArrayList() } += r
    }
    val out = groups.map { (id, list) -> OrgReportGroup(departments.getValue(id), list) }.toMutableList()
    if (loose.isNotEmpty()) out += OrgReportGroup(null, loose)
    return out
}

/** Ids of everything below [node] (reports, recursively); chats are leaves and not included. */
fun descendantIds(node: OrgNode): Set<String> {
    val out = HashSet<String>()
    fun walk(n: OrgNode) { for (r in n.reports) { out += r.id; walk(r) } }
    walk(node)
    return out
}

data class OrgTreeCounts(val members: Int, val working: Int, val needs: Int)

/** Managers and agents shown (the Assistant and chats are not "members"), and what they are doing. */
fun countTree(model: OrgTreeModel): OrgTreeCounts {
    var members = 0
    var working = 0
    for (n in model.nodes.values) {
        if (n.kind == OrgNodeKind.CHAT || n.kind == OrgNodeKind.ASSISTANT) continue
        members += 1
        if (n.state == OrgChatState.WORKING) working += 1
    }
    return OrgTreeCounts(members, working, model.root.needs)
}

data class OrgProjectChip(val name: String, val count: Int)

/** The projects a filter chip row offers, with how many members each has. */
fun projectChips(view: OrgView): List<OrgProjectChip> = view.projects.map { p ->
    OrgProjectChip(p.name, p.members.count { !it.archived && it.sessionId != p.manager?.sessionId } + if (p.manager != null) 1 else 0)
}

/** What the needs badge on a node shows: a chat counts only itself, an org node its whole subtree. */
fun nodeNeeds(node: OrgNode): Int = if (node.kind == OrgNodeKind.CHAT) (if (node.state == OrgChatState.NEEDS) 1 else 0) else node.needs
