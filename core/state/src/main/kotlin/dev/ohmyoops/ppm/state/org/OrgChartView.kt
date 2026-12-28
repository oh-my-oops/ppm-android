package dev.ohmyoops.ppm.state.org

/** How the user wants the team chart drawn (the web's `org-layout.ts`); kept on this device. */
enum class OrgLayoutPref(val key: String) {
    AUTO("auto"), HORIZONTAL("horizontal"), VERTICAL("vertical");

    companion object {
        fun from(stored: String?): OrgLayoutPref = entries.firstOrNull { it.key == stored } ?: AUTO
    }
}

/** What is actually drawn: the tablet's tree canvas, the indented outline, or the phone's one level. */
enum class OrgLayoutView { HORIZONTAL, VERTICAL, LEVELS }

/** A tree this wide or this big is hard to read sideways, so [OrgLayoutPref.AUTO] stacks it. */
fun isCrowded(model: OrgTreeModel): Boolean {
    var members = 0
    var widest = 0
    fun walk(node: OrgNode) {
        members += node.reports.size
        widest = maxOf(widest, node.reports.size)
        node.reports.forEach(::walk)
    }
    walk(model.root)
    return widest >= CROWDED_SIBLINGS || members > CROWDED_MEMBERS
}

fun resolveOrgLayout(pref: OrgLayoutPref, model: OrgTreeModel, phone: Boolean): OrgLayoutView = when {
    // A phone has no room for the canvas: across means one level at a time.
    phone -> if (pref == OrgLayoutPref.HORIZONTAL) OrgLayoutView.LEVELS else OrgLayoutView.VERTICAL
    pref == OrgLayoutPref.VERTICAL || pref == OrgLayoutPref.AUTO && isCrowded(model) -> OrgLayoutView.VERTICAL
    else -> OrgLayoutView.HORIZONTAL
}

/** What the outline shows open before anything is folded: the root and every agent with agents under it. */
fun defaultExpanded(model: OrgTreeModel): Set<String> =
    setOf(model.root.id) + model.nodes.values.filter { it.kind != OrgNodeKind.CHAT && it.reports.isNotEmpty() }.map { it.id }

/** A node's chats: the ones in use, the older ones, and how many the server counted but did not list. */
data class OrgChatSplit(val inUse: List<OrgNode>, val older: List<OrgNode>, val total: Int, val notListed: Int)

fun splitChats(node: OrgNode): OrgChatSplit {
    val (inUse, older) = node.chats.partition { it.inUse }
    return OrgChatSplit(inUse, older, node.chats.size + node.moreChats, node.moreChats)
}

/** "N agents · M chats", the chats being those in use; null when there is nothing to say. */
fun nodeCountsText(node: OrgNode, withChats: Boolean = true): String? {
    if (node.kind == OrgNodeKind.CHAT || node.kind == OrgNodeKind.ASSISTANT) return null
    if (node.reports.isEmpty() && node.activeChats == 0) return null
    val agents = plural(node.reports.size, "agent")
    return if (withChats) "${agents} · ${plural(node.activeChats, "chat")}" else agents
}

private fun plural(count: Int, word: String) = "$count $word" + if (count == 1) "" else "s"

private const val CROWDED_SIBLINGS = 5
private const val CROWDED_MEMBERS = 12
