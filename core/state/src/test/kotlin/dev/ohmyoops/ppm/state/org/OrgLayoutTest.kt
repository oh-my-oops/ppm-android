package dev.ohmyoops.ppm.state.org

import dev.ohmyoops.ppm.client.OrgChatInfo
import dev.ohmyoops.ppm.client.OrgDepartment
import dev.ohmyoops.ppm.client.OrgMember
import dev.ohmyoops.ppm.client.OrgProjectView
import dev.ohmyoops.ppm.client.OrgReportsTo
import dev.ohmyoops.ppm.client.OrgView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** The tablet chart's layout and its pan and zoom (`org-canvas-math.ts`). */
class OrgLayoutTest {
    private fun member(id: String, dept: String? = null, to: OrgReportsTo = OrgReportsTo("manager", "m1")) = OrgMember(
        id, "claude", "ppm", id, "bot", null, dept, "user", null, 1, 1, null, null, "idle", 0, null, to,
    )

    private fun model(members: List<OrgMember>, children: List<OrgChatInfo> = emptyList(), counts: Map<String, Int> = emptyMap()) = buildOrgTree(
        OrgView(true, "a1", listOf(OrgProjectView(
            "ppm", "/p", OrgChatInfo("m1", "claude", "Lead", "idle", 0, null),
            listOf(OrgDepartment("d1", "ppm", "QA", null, 1)), members, children, counts,
        ))),
    )

    private fun overlaps(a: OrgCardBox, b: OrgCardBox) = a.x < b.x + b.w && b.x < a.x + a.w && a.y < b.y + b.h && b.y < a.y + a.h

    @Test
    fun `every card is placed once, none overlap, and parents sit above their reports`() {
        val m = model(listOf(member("s1"), member("s2"), member("s3", dept = "d1"), member("s4", dept = "d1"), member("s5", to = OrgReportsTo("member", "s1"))))
        val layout = layoutOrgTree(m, margin = 10f)
        assertEquals(m.nodes.keys, layout.cards.map { it.node.id }.toSet())
        for ((i, a) in layout.cards.withIndex()) for (b in layout.cards.drop(i + 1)) assertFalse("$a / $b", overlaps(a, b))
        for (c in layout.cards) {
            val parent = c.node.parentId?.let { layout.card(it) } ?: continue
            assertTrue(c.y >= parent.y + parent.h)
            assertTrue(c.x >= 10f && c.x + c.w <= layout.width - 10f + 0.01f)
        }
        // The root is centred over everything.
        val root = layout.card("assistant")!!
        assertTrue(abs(root.x + root.w / 2 - layout.width / 2) < 0.01f)
        assertEquals(OrgLayoutSizes.ASSISTANT_W, root.w)
    }

    @Test
    fun `a department zone wraps exactly its agents`() {
        val m = model(listOf(member("s1"), member("s3", dept = "d1"), member("s4", dept = "d1")))
        val layout = layoutOrgTree(m)
        val zone = layout.departments.single()
        assertEquals("QA", zone.name)
        for (id in listOf("s3", "s4")) {
            val c = layout.card(id)!!
            assertTrue(c.x >= zone.x && c.x + c.w <= zone.x + zone.w && c.y >= zone.y && c.y + c.h <= zone.y + zone.h)
        }
        val s1 = layout.card("s1")!!
        assertFalse(s1.x >= zone.x && s1.x + s1.w <= zone.x + zone.w)
    }

    @Test
    fun `chats are folded into one pill per node, and unfold one node at a time`() {
        val m = model(
            listOf(member("s1"), member("s2")),
            children = listOf(OrgChatInfo("c1", "claude", "x", "needs", 0, null, "s1"), OrgChatInfo("c2", "claude", "y", "idle", 0, null, "s2")),
            counts = mapOf("s1" to 3, "s2" to 1),
        )
        val folded = layoutOrgTree(m)
        assertNull(folded.card("c1"))
        assertNull(folded.card("c2"))
        val pill = folded.pills.first { it.ownerId == "s1" }
        assertEquals(Triple("3 chats", true, false), Triple(pill.text, pill.needs, pill.open))
        assertEquals("1 chat", folded.pills.first { it.ownerId == "s2" }.text)
        // The pill is found under a tap, so the canvas can unfold its node.
        assertEquals(pill, folded.chatsPillAt(pill.x + 2, pill.y + 2))
        assertNull(folded.chatsPillAt(-5f, -5f))

        val open = layoutOrgTree(m, openChats = setOf("s1"))
        assertEquals(OrgLayoutSizes.CHAT_W, open.card("c1")!!.w)
        assertNull("another node's chats stay folded", open.card("c2"))
        val s1 = open.pills.filter { it.ownerId == "s1" }.map { Triple(it.kind, it.text, it.needs) }
        assertEquals(listOf(Triple(OrgPillKind.MORE, "+2 more", false), Triple(OrgPillKind.CHATS, "Hide chats", false)), s1)
        assertTrue(open.pills.first { it.kind == OrgPillKind.CHATS && it.ownerId == "s1" }.open)
        // An id with no chats unfolds nothing.
        assertEquals(folded.pills.map { it.text }, layoutOrgTree(m, openChats = setOf("m1")).pills.map { it.text })
    }

    @Test
    fun `a report in its superior's own department sits in that zone, not a second one`() {
        val lead = member("s1", dept = "d1")
        val m = model(listOf(lead, member("s2", dept = "d1", to = OrgReportsTo("member", "s1")), member("s3", dept = "d1")))
        val layout = layoutOrgTree(m)
        // One zone under the manager (s1 and s3); s2 under s1 joins it rather than nesting another.
        assertEquals(1, layout.departments.size)
        assertEquals(listOf(null), groupReports(m.nodes.getValue("s1"), m.departments).map { it.department })
        val zone = layout.departments.single()
        val s2 = layout.card("s2")!!
        assertTrue(s2.x >= zone.x && s2.x + s2.w <= zone.x + zone.w && s2.y + s2.h <= zone.y + zone.h)
    }

    @Test
    fun `connectors join each parent to its reports, and hit-testing finds a card`() {
        val m = model(listOf(member("s1"), member("s2")))
        val layout = layoutOrgTree(m)
        val manager = layout.card("m1")!!
        for (id in listOf("s1", "s2")) {
            val c = layout.card(id)!!
            assertTrue("a line reaches the top of $id", layout.lines.any { it.x2 == c.x + c.w / 2 && it.y2 == c.y })
        }
        // The stem leaves the manager's bottom centre.
        assertTrue(layout.lines.any { it.x1 == manager.x + manager.w / 2 && it.y1 == manager.y + manager.h })
        assertSame(manager.node, layout.cardAt(manager.x + 2, manager.y + 2)!!.node)
        assertNull(layout.cardAt(-5f, -5f))
    }

    @Test
    fun `fit never magnifies, zoom keeps the point under the pointer`() {
        assertEquals(CanvasTransform(0f, 0f, 1f), fitTransform(0f, 10f, 100f, 100f))
        val small = fitTransform(200f, 100f, 1000f, 800f)
        assertEquals(1f, small.scale)
        assertEquals(400f, small.x)
        assertEquals(24f, small.y)
        val big = fitTransform(4000f, 400f, 1000f, 800f)
        assertEquals(0.25f, big.scale)
        val t = CanvasTransform(10f, 20f, 1f)
        val z = zoomAt(t, 2f, 110f, 220f)
        assertEquals(1.5f, z.scale)
        // The content point under (110, 220) stays there.
        assertEquals((110f - t.x) / t.scale, (110f - z.x) / z.scale, 0.001f)
        assertEquals((220f - t.y) / t.scale, (220f - z.y) / z.scale, 0.001f)
        assertSame(z, zoomAt(z, 2f, 0f, 0f))
        assertEquals(CanvasTransform(15f, 17f, 1f), panBy(t, 5f, -3f))
        assertTrue(wheelFactor(-100f) > 1f && wheelFactor(100f) < 1f)
        assertEquals(0.25f, clampScale(0.01f))
    }
}
