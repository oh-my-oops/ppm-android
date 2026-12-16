package dev.ohmyoops.ppm.state.rail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `rail-model.test.ts`: which rail items are pinned, which wait in "⋯ More", and which a short rail pushes there. */
class RailModelTest {
    private data class E(override val id: String, override val group: RailGroup) : RailEntry

    private val all: List<E> =
        listOf("history", "tasks", "journal", "teams", "designs", "specs", "explorer", "search", "git", "database", "tunnels", "ai-resources", "jira", "ext:todo")
            .map { E(it, RailGroup.PANEL) } +
            RailModel.WINDOW_IDS.map { E(it, RailGroup.WINDOW) }

    private fun ids(list: List<E>) = list.map { it.id }
    private val sizes = RailModel.Sizes(panel = 41, window = 34, fixed = 16 + 41 + 17 + 34 + 34 + 4)

    @Test
    fun `the default set pins the everyday items and puts the rest in More`() {
        val s = RailModel.split(all, emptyMap())
        assertEquals(
            listOf("history", "tasks", "specs", "explorer", "search", "git", "database", "tunnels", "w:browser", "w:assistant", "w:schedules"),
            ids(s.rail),
        )
        assertEquals(
            listOf("journal", "teams", "designs", "ai-resources", "jira", "ext:todo", "w:cloud", "w:files", "w:remote-desktop", "w:android", "w:team", "w:learning", "w:logs"),
            ids(s.more),
        )
        assertTrue(s.hidden.isEmpty())
        assertEquals(RailPlacement.MORE, RailModel.placementOf("w:something-new", emptyMap()))
    }

    @Test
    fun `only departures from the default are stored`() {
        var p = RailModel.withPlacement(emptyMap(), "journal", RailPlacement.RAIL)
        p = RailModel.withPlacement(p, "git", RailPlacement.HIDDEN)
        assertEquals(mapOf("journal" to RailPlacement.RAIL, "git" to RailPlacement.HIDDEN), p)
        p = RailModel.withPlacement(p, "journal", RailPlacement.MORE)
        assertEquals(mapOf("git" to RailPlacement.HIDDEN), p)
        assertEquals(emptyMap<String, RailPlacement>(), RailModel.withPlacement(p, "git", null))
    }

    @Test
    fun `a hidden item is on neither the rail nor More, and the open section stays while open`() {
        val s = RailModel.split(all, mapOf("w:logs" to RailPlacement.HIDDEN, "tasks" to RailPlacement.HIDDEN))
        assertEquals(listOf("tasks", "w:logs"), ids(s.hidden))
        assertFalse("tasks" in ids(s.rail))
        val placements = mapOf("search" to RailPlacement.HIDDEN, "journal" to RailPlacement.MORE)
        val open = RailModel.split(all, placements, setOf("search"))
        assertEquals(ids(open.rail).indexOf("explorer") + 1, ids(open.rail).indexOf("search"))
        assertTrue("journal" in ids(RailModel.split(all, placements, setOf("journal")).rail))
        assertTrue("search" in ids(RailModel.split(all, placements).hidden))
    }

    @Test
    fun `the pref read back keeps valid entries, capped at the server's bound`() {
        assertEquals(
            mapOf("journal" to RailPlacement.RAIL, "w:logs" to RailPlacement.HIDDEN),
            RailModel.sanitize(mapOf("journal" to "rail", "git" to "pinned", "" to "more", "tasks" to null, "w:logs" to "hidden")),
        )
        assertEquals(200, RailModel.sanitize((0 until 250).associate { "ext:v$it" to "more" }).size)
    }

    @Test
    fun `a short rail moves panels from the bottom up, then windows, never Git, Port Forwarding or the open section`() {
        val pinned = RailModel.split(all, emptyMap()).rail
        val need = sizes.fixed + 8 * sizes.panel + 3 * sizes.window
        assertTrue(RailModel.fit(pinned, need, sizes).overflow.isEmpty())
        assertEquals(listOf("database"), ids(RailModel.fit(pinned, need - 1, sizes).overflow))
        assertEquals(listOf("explorer", "search", "database"), ids(RailModel.fit(pinned, need - 3 * sizes.panel, sizes).overflow))
        val tight = RailModel.fit(pinned, sizes.fixed + 2 * sizes.panel + sizes.window, sizes)
        assertEquals(listOf("git", "tunnels", "w:browser"), ids(tight.shown))
        assertEquals(listOf("history", "tasks", "specs", "explorer", "search", "database", "w:assistant", "w:schedules"), ids(tight.overflow))
        assertEquals(listOf("search", "git", "tunnels"), ids(RailModel.fit(pinned, 10, sizes, setOf("search")).shown))
        val two = RailModel.fit(pinned, need - 2 * sizes.panel, sizes)
        assertEquals(listOf("search", "database"), ids(two.overflow))
        assertEquals(listOf("history", "tasks", "specs", "explorer", "git", "tunnels", "w:browser", "w:assistant", "w:schedules"), ids(two.shown))
    }

    @Test
    fun `More's dot is red only for something waiting or failed`() {
        assertTrue(RailModel.moreNeedsAttention(listOf(2 to false)))
        assertTrue(RailModel.moreNeedsAttention(listOf(0 to true)))
        assertFalse(RailModel.moreNeedsAttention(listOf(0 to false)))
        assertFalse(RailModel.moreNeedsAttention(emptyList()))
    }

    @Test
    fun `seen tags are known ids only, each once, and only grow`() {
        assertEquals(listOf("assistant", "android"), FeatureBadges.sanitizeSeen(listOf("assistant", "nope", null, "android", "assistant")))
        assertNull(FeatureBadges.sanitizeSeen(null))
        assertEquals(listOf("assistant", "designs"), FeatureBadges.markSeen(listOf("assistant"), "designs"))
        assertNull(FeatureBadges.markSeen(listOf("assistant"), "assistant"))
        assertNull(FeatureBadges.markSeen(listOf("assistant"), null))
    }
}
