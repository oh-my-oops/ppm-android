package dev.ohmyoops.ppm.state.rail

/*
 * Which rail items sit on the rail, which wait in "⋯ More", and which the user hid (ppm/164,
 * `lib/rail/rail-model.ts`). A default set of the everyday items is pinned, the rest live in More,
 * and the user moves any item between the three places. Only departures from the default are
 * stored (`railPlacements`, a synced UI pref), so an item a later build adds lands where that
 * build's default puts it. On a rail too short for every pinned item, the bottom ones slide into
 * More; Git, Port Forwarding and the open section never do.
 */

enum class RailPlacement(val wire: String) {
    RAIL("rail"), MORE("more"), HIDDEN("hidden");

    companion object {
        fun of(wire: String?): RailPlacement? = entries.firstOrNull { it.wire == wire }
    }
}

/** Panels open in the sidebar; windows open a window, a popover or a tab of their own. */
enum class RailGroup { PANEL, WINDOW }

/** What the model needs of an item: its id and group. */
interface RailEntry {
    val id: String
    val group: RailGroup
}

object RailModel {
    /** Ids of the rail's window items. Panels use their sidebar section id (`history`, `ext:…`). */
    val WINDOW_IDS = listOf(
        "w:cloud", "w:files", "w:remote-desktop", "w:browser", "w:android",
        "w:assistant", "w:team", "w:schedules", "w:learning", "w:logs",
    )

    /** Pinned until the user says otherwise: what is used many times a day. */
    val DEFAULT_PINNED = setOf(
        "history", "tasks", "specs", "explorer", "search", "git", "database", "tunnels",
        "w:assistant", "w:schedules", "w:browser",
    )

    /** Never moved into More by a short rail. */
    val NEVER_OVERFLOW = setOf("git", "tunnels")

    /** The server's bounds (`valid_ui_pref`). */
    const val MAX_PLACEMENTS = 200
    private const val MAX_ID_LENGTH = 200

    fun defaultPlacement(id: String): RailPlacement = if (id in DEFAULT_PINNED) RailPlacement.RAIL else RailPlacement.MORE

    fun placementOf(id: String, placements: Map<String, RailPlacement>): RailPlacement = placements[id] ?: defaultPlacement(id)

    /** The map with [id] moved [to]; a move back to the default, or null, deletes the entry. */
    fun withPlacement(placements: Map<String, RailPlacement>, id: String, to: RailPlacement?): Map<String, RailPlacement> {
        val next = LinkedHashMap(placements)
        if (to == null || to == defaultPlacement(id)) next.remove(id) else next[id] = to
        return next
    }

    /** The pref as read back: known places only, ids of a sane length, at most [MAX_PLACEMENTS]. */
    fun sanitize(raw: Map<String, String?>): Map<String, RailPlacement> {
        val out = LinkedHashMap<String, RailPlacement>()
        for ((id, p) in raw) {
            if (out.size >= MAX_PLACEMENTS) break
            if (id.isEmpty() || id.length > MAX_ID_LENGTH) continue
            out[id] = RailPlacement.of(p) ?: continue
        }
        return out
    }

    data class Split<T>(val rail: List<T>, val more: List<T>, val hidden: List<T>)

    /**
     * The items in their three places, in order. An id in [keep] (the open section) stays on the
     * rail whatever its placement says, or the open section would have nothing on the rail to close it.
     */
    fun <T : RailEntry> split(entries: List<T>, placements: Map<String, RailPlacement>, keep: Set<String> = emptySet()): Split<T> {
        val rail = ArrayList<T>()
        val more = ArrayList<T>()
        val hidden = ArrayList<T>()
        for (e in entries) {
            when (if (e.id in keep) RailPlacement.RAIL else placementOf(e.id, placements)) {
                RailPlacement.RAIL -> rail += e
                RailPlacement.MORE -> more += e
                RailPlacement.HIDDEN -> hidden += e
            }
        }
        return Split(rail, more, hidden)
    }

    /** Heights of the rail's parts: a panel button, a window button, and everything that never moves. */
    data class Sizes(val panel: Int, val window: Int, val fixed: Int)

    data class Fit<T>(val shown: List<T>, val overflow: List<T>)

    /**
     * Which pinned items fit a rail [height] tall. The rest overflow into More: panels first, from the
     * bottom up, then windows from the bottom up. An item that must stay never overflows.
     */
    fun <T : RailEntry> fit(pinned: List<T>, height: Int, sizes: Sizes, keep: Set<String> = emptySet()): Fit<T> {
        fun size(e: T) = if (e.group == RailGroup.PANEL) sizes.panel else sizes.window
        var total = sizes.fixed + pinned.sumOf { size(it) }
        if (total <= height) return Fit(pinned, emptyList())
        val candidates = (pinned.filter { it.group == RailGroup.PANEL }.reversed() + pinned.filter { it.group == RailGroup.WINDOW }.reversed())
            .filter { it.id !in NEVER_OVERFLOW && it.id !in keep }
        val out = HashSet<String>()
        for (e in candidates) {
            if (total <= height) break
            out += e.id
            total -= size(e)
        }
        return Fit(pinned.filter { it.id !in out }, pinned.filter { it.id in out })
    }

    /** More's own red dot: an item inside it waits on the user or failed. */
    fun moreNeedsAttention(alerts: List<Pair<Int, Boolean>>): Boolean = alerts.any { (alert, errorDot) -> alert > 0 || errorDot }
}

/**
 * The "new"/"beta" tags of this build (`lib/feature-badges.ts`), and which were seen: a tag on a
 * launcher goes once the feature is opened (`seenFeatureBadges`, a synced pref that only grows).
 */
object FeatureBadges {
    val IDS = listOf("teams", "assistant", "remote-desktop", "designs", "android", "web-browser")

    /** Known ids only, each once; null when the value is not a list at all. */
    fun sanitizeSeen(raw: List<String?>?): List<String>? = raw?.filterNotNull()?.filter { it in IDS }?.distinct()

    /** [seen] with [id] added, or null when there is nothing to add. */
    fun markSeen(seen: List<String>, id: String?): List<String>? =
        if (id == null || id !in IDS || id in seen) null else seen + id
}
