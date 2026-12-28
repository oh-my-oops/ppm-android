package dev.ohmyoops.ppm.state.org

import dev.ohmyoops.ppm.client.OrgChatInfo
import dev.ohmyoops.ppm.client.OrgMember
import dev.ohmyoops.ppm.client.OrgProjectView
import dev.ohmyoops.ppm.client.OrgReportsTo
import dev.ohmyoops.ppm.client.OrgView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The vertical tree's rules (`org-layout.ts`, `splitChats` and `nodeCountsText` of `org-tree.ts`). */
class OrgChartViewTest {
    private fun member(id: String, superior: String = "m1") = OrgMember(
        id, "claude", "ppm", id, "bot", null, null, "user", null, 1, 1, null, null, "idle", 0, null,
        if (superior == "m1") OrgReportsTo("manager", "m1") else OrgReportsTo("member", superior),
    )

    private fun chat(id: String, state: String = "idle", schedules: Int = 0, inUse: Boolean? = null) =
        OrgChatInfo(id, "claude", id, state, schedules, null, parentSessionId = "m1", inUse = inUse)

    private fun model(
        members: List<OrgMember>,
        children: List<OrgChatInfo> = emptyList(),
        counts: Map<String, Int> = emptyMap(),
        active: Map<String, Int> = emptyMap(),
    ) = buildOrgTree(
        OrgView(true, "a1", listOf(OrgProjectView(
            "ppm", "/p", OrgChatInfo("m1", "claude", "Lead", "idle", 0, null),
            emptyList(), members, children, counts, active,
        ))),
    )

    private fun wide(n: Int) = model((1..n).map { member("g$it") })

    /** Members in groups of four under one another, so no node is wide: the total alone decides. */
    private fun big(n: Int) = model((1..n).map { member("g$it", if (it <= 4) "m1" else "g${(it - 1) / 4}") })

    @Test
    fun `crowded from five siblings or more than twelve members`() {
        // As on web, everyone under the Assistant is a member, the manager included: 11 under it are 12.
        val table = listOf(wide(4) to false, wide(5) to true, big(11) to false, big(12) to true, wide(0) to false)
        assertEquals(table.map { it.second }, table.map { isCrowded(it.first) })
    }

    @Test
    fun `the layout drawn for each choice`() {
        val small = wide(1)
        val crowded = wide(5)
        fun row(pref: OrgLayoutPref) = listOf(
            resolveOrgLayout(pref, small, phone = false), resolveOrgLayout(pref, crowded, phone = false),
            resolveOrgLayout(pref, small, phone = true), resolveOrgLayout(pref, crowded, phone = true),
        )
        val h = OrgLayoutView.HORIZONTAL
        val v = OrgLayoutView.VERTICAL
        val l = OrgLayoutView.LEVELS
        assertEquals(listOf(h, v, v, v), row(OrgLayoutPref.AUTO))
        assertEquals(listOf(h, h, l, l), row(OrgLayoutPref.HORIZONTAL))
        assertEquals(listOf(v, v, v, v), row(OrgLayoutPref.VERTICAL))
    }

    @Test
    fun `a stored choice survives and an unknown one is auto`() {
        OrgLayoutPref.entries.forEach { assertEquals(it, OrgLayoutPref.from(it.key)) }
        assertEquals(OrgLayoutPref.AUTO, OrgLayoutPref.from(null))
        assertEquals(OrgLayoutPref.AUTO, OrgLayoutPref.from("sideways"))
    }

    @Test
    fun `the root and every agent with agents start open`() {
        val m = model(listOf(member("g1"), member("g2", "g1"), member("g3")), listOf(chat("c1")))
        assertEquals(setOf(m.root.id, "m1", "g1"), defaultExpanded(m))
    }

    @Test
    fun `chats split into those in use and older ones`() {
        val m = model(
            emptyList(),
            listOf(chat("flag", inUse = true), chat("off", "working", inUse = false), chat("busy", "working"), chat("sched", schedules = 1), chat("quiet")),
            counts = mapOf("m1" to 8),
        )
        val split = splitChats(m.nodes.getValue("m1"))
        assertEquals(listOf("busy", "flag", "sched"), split.inUse.map { it.id }.sorted())
        assertEquals(listOf("off", "quiet"), split.older.map { it.id }.sorted())
        assertEquals(8, split.total)
        assertEquals(3, split.notListed)
    }

    @Test
    fun `the counts name agents and chats in use`() {
        val m = model(listOf(member("g1")), listOf(chat("c1", inUse = true), chat("c2")), active = mapOf("m1" to 4))
        val lead = m.nodes.getValue("m1")
        assertEquals("1 agent · 4 chats", nodeCountsText(lead))
        assertEquals("1 agent", nodeCountsText(lead, withChats = false))
        assertNull(nodeCountsText(m.nodes.getValue("g1")))
        assertNull(nodeCountsText(m.root))
        // An older server sends no count: the listed chats in use are counted.
        val old = model(emptyList(), listOf(chat("c1", "working"), chat("c2")))
        assertEquals("0 agents · 1 chat", nodeCountsText(old.nodes.getValue("m1")))
    }
}
