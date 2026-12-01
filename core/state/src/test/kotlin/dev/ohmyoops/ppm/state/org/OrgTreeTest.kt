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
import org.junit.Assert.assertTrue
import dev.ohmyoops.ppm.state.workspace.deriveTabId
import kotlinx.serialization.json.JsonObject
import org.junit.Test

/** The web's `org-tree`, `org-levels`, `org-superiors`, `org-reparent`, `org-agent-index` and `org-store` rules. */
class OrgTreeTest {
    private fun member(
        id: String,
        title: String = id.uppercase(),
        to: OrgReportsTo = OrgReportsTo("manager", "m1"),
        dept: String? = null,
        state: String = "idle",
        archivedAt: Long? = null,
        chatTitle: String? = null,
        project: String = "ppm",
    ) = OrgMember(
        sessionId = id, providerId = "claude", projectName = project, title = title, icon = "bot",
        superiorSessionId = to.sessionId.takeIf { to.kind == "member" }, departmentId = dept, createdByKind = "user",
        createdBySession = null, createdAt = 1, updatedAt = 1, archivedAt = archivedAt, chatTitle = chatTitle, state = state,
        schedules = 0, currentTask = null, reportsTo = to,
    )

    private fun chat(id: String, parent: String, state: String = "idle", title: String? = null) =
        OrgChatInfo(id, "claude", title, state, 0, null, parent)

    private fun view(
        members: List<OrgMember>,
        children: List<OrgChatInfo> = emptyList(),
        childCounts: Map<String, Int> = emptyMap(),
        manager: OrgChatInfo? = OrgChatInfo("m1", "claude", "Lead chat", "idle", 0, null),
        departments: List<OrgDepartment> = listOf(OrgDepartment("d1", "ppm", "QA", null, 1)),
        more: List<OrgProjectView> = emptyList(),
        assistant: String? = "a1",
    ) = OrgView(true, assistant, listOf(OrgProjectView("ppm", "/p", manager, departments, members, children, childCounts)) + more)

    @Test
    fun `agents hang under whoever they report to, the manager under the Assistant`() {
        val model = buildOrgTree(view(listOf(
            member("s1"),
            member("s2", to = OrgReportsTo("member", "s1")),
            member("s3", to = OrgReportsTo("assistant", "a1")),
            member("s4", to = OrgReportsTo("member", "gone")),
        )))
        val root = model.root
        assertEquals("PPM Assistant", root.name)
        assertEquals(listOf("m1", "s3"), root.reports.map { it.id })
        val manager = model.nodes.getValue("m1")
        assertEquals("Lead chat", manager.name)
        assertEquals("Manager of ppm", manager.subtitle)
        assertEquals("users", manager.icon)
        assertEquals(listOf("s1", "s4"), manager.reports.map { it.id })
        assertEquals(listOf("s2"), model.nodes.getValue("s1").reports.map { it.id })
        assertEquals("s1", model.nodes.getValue("s2").parentId)
    }

    @Test
    fun `with no manager the fallback is the Assistant, and a manager's own row lends its title`() {
        val noManager = buildOrgTree(view(listOf(member("s1")), manager = null))
        assertEquals(listOf("s1"), noManager.root.reports.map { it.id })
        val own = buildOrgTree(view(listOf(member("m1", title = "Boss")), manager = OrgChatInfo("m1", "claude", " ", "idle", 0, null)))
        val m = own.nodes.getValue("m1")
        assertEquals("Boss", m.name)
        assertEquals("Boss", m.subtitle)
        assertEquals(OrgNodeKind.MANAGER, m.kind)
        assertNull(own.nodes.values.firstOrNull { it.kind == OrgNodeKind.AGENT })
        val bare = buildOrgTree(view(emptyList(), manager = OrgChatInfo("m1", "claude", null, "idle", 0, null)))
        assertEquals("ppm manager", bare.nodes.getValue("m1").name)
    }

    @Test
    fun `a loop is cut, archived agents only on request, and chats count what is not listed`() {
        val members = listOf(
            member("s1", to = OrgReportsTo("member", "s2")),
            member("s2", to = OrgReportsTo("member", "s1")),
            member("old", archivedAt = 5),
        )
        val model = buildOrgTree(view(members, children = listOf(chat("c1", "s1", "needs"), chat("c2", "nobody")), childCounts = mapOf("s1" to 4)))
        assertFalse("old" in model.nodes)
        val s1 = model.nodes.getValue("s1")
        val s2 = model.nodes.getValue("s2")
        // Either the first or the second is cut back to the manager; never both under each other.
        assertTrue(s1.parentId == "m1" || s2.parentId == "m1")
        assertEquals(listOf("c1"), s1.chats.map { it.id })
        assertEquals("Chat", s1.chats[0].name)
        assertEquals(3, s1.moreChats)
        assertFalse("c2" in model.nodes)
        assertEquals(1, model.root.needs)
        assertEquals(1, nodeNeeds(s1.chats[0]))
        val shown = buildOrgTree(view(members), showArchived = true)
        assertTrue(shown.nodes.getValue("old").archived)
    }

    @Test
    fun `needs add up the subtree, and the counts and chips read the chart`() {
        val v = view(listOf(
            member("s1", state = "needs"),
            member("s2", to = OrgReportsTo("member", "s1"), state = "needs"),
            member("s3", state = "working"),
            member("gone", archivedAt = 3, state = "needs"),
        ), children = listOf(chat("c1", "s2", "needs")), manager = OrgChatInfo("m1", "claude", "Lead", "needs", 0, null))
        val model = buildOrgTree(v)
        assertEquals(3, model.nodes.getValue("s1").needs)
        assertEquals(4, model.root.needs)
        assertEquals(OrgTreeCounts(members = 4, working = 1, needs = 4), countTree(model))
        assertEquals(listOf(OrgProjectChip("ppm", 4)), projectChips(v))
        assertEquals(4, countOrgNeeds(v))
        assertEquals(0, countOrgNeeds(v.copy(enabled = false)))
    }

    @Test
    fun `one project's part only, while the forms still know every project`() {
        val other = OrgProjectView("web", "/w", null, emptyList(), listOf(member("w1", project = "web", to = OrgReportsTo("manager", null))), emptyList(), emptyMap())
        val model = buildOrgTree(view(listOf(member("s1")), more = listOf(other)), project = "web")
        assertEquals(listOf("w1"), model.root.reports.map { it.id })
        assertEquals(listOf("ppm", "web"), model.projects.map { it.name })
        assertEquals("ppm", orgProjectFilter("ppm", view(emptyList())))
        assertNull(orgProjectFilter("gone", view(emptyList())))
    }

    @Test
    fun `reports group by department, first seen first, the rest last`() {
        val depts = listOf(OrgDepartment("d1", "ppm", "QA", null, 1), OrgDepartment("d2", "ppm", "Docs", null, 2))
        val model = buildOrgTree(view(listOf(member("s1"), member("s2", dept = "d2"), member("s3", dept = "d1"), member("s4", dept = "d2"), member("s5", dept = "nope")), departments = depts))
        val groups = groupReports(model.nodes.getValue("m1"), model.departments)
        assertEquals(listOf("Docs", "QA", null), groups.map { it.department?.name })
        assertEquals(listOf(listOf("s2", "s4"), listOf("s3"), listOf("s1", "s5")), groups.map { g -> g.nodes.map { it.id } })
    }

    @Test
    fun `a level keeps the deepest valid prefix of its path`() {
        val model = buildOrgTree(view(listOf(member("s1"), member("s2", to = OrgReportsTo("member", "s1"))), children = listOf(chat("c1", "s2"))))
        val level = levelAt(model, listOf("m1", "s1", "zzz", "s2"), showChats = false)
        assertEquals(listOf("m1", "s1"), level.path)
        assertEquals(listOf("assistant", "m1", "s1"), level.crumbs.map { it.id })
        assertEquals(listOf("s2"), level.groups.single().nodes.map { it.id })
        val s2 = model.nodes.getValue("s2")
        assertFalse(hasLevelBelow(s2, showChats = false))
        assertTrue(hasLevelBelow(s2, showChats = true))
        assertEquals(listOf("c1"), levelAt(model, listOf("m1", "s1", "s2"), showChats = true).chats.map { it.id })
        assertEquals(listOf("m1", "s1", "s2"), descend(listOf("m1", "s1"), "s2"))
        assertEquals(listOf("m1"), ascend(listOf("m1", "s1")))
        assertEquals(emptyList<String>(), ascend(listOf("m1"), 3))
    }

    @Test
    fun `superiors never offer the agent itself or anyone below it`() {
        val model = buildOrgTree(view(listOf(
            member("s1", title = "Lead dev"),
            member("s2", to = OrgReportsTo("member", "s1")),
            member("s3"),
            member("old", archivedAt = 2),
        )), showArchived = true)
        val forS1 = validSuperiors(model, "ppm", selfId = "s1")
        assertEquals(listOf(null, "a1", "m1", "s3"), forS1.map { it.value })
        assertEquals(SuperiorChoice(null, "Default", "The project's manager chat", SuperiorKind.DEFAULT), forS1[0])
        assertEquals("Lead chat", forS1[2].label)
        assertEquals(listOf(null, "a1"), validSuperiors(model, "ppm", selfId = "m1", isManager = true).map { it.value })
        val noAssistant = buildOrgTree(view(listOf(member("s1")), manager = null, assistant = null))
        assertEquals(listOf(SuperiorChoice(null, "Default", "The PPM Assistant", SuperiorKind.DEFAULT), SuperiorChoice("s1", "S1", "S1", SuperiorKind.AGENT)), validSuperiors(noAssistant, "ppm"))
    }

    @Test
    fun `a drop names the new superior only when it is a valid change`() {
        val model = buildOrgTree(view(listOf(
            member("s1"),
            member("s2", to = OrgReportsTo("member", "s1")),
            member("s3"),
        ), children = listOf(chat("c1", "s3"))))
        assertEquals("s3", dropSuperior(model, "s1", "s3"))
        assertNull(dropSuperior(model, "s1", "s2"))
        assertNull(dropSuperior(model, "s1", "m1"))
        assertEquals("m1", dropSuperior(model, "s2", "m1"))
        assertEquals("a1", dropSuperior(model, "s2", "assistant"))
        assertNull(dropSuperior(model, "s2", "c1"))
        assertNull(dropSuperior(model, "m1", "s3"))
        assertFalse(canDragNode(model.nodes.getValue("m1")))
        assertEquals(mapOf("assistant" to "a1", "m1" to "m1", "s3" to "s3"), dropTargets(model, "s2"))
    }

    @Test
    fun `agent marks and Turn into agent follow the switch`() {
        val v = view(listOf(member("s1", title = "Reviewer"), member("m1", title = "Boss"), member("old", archivedAt = 1)))
        val agents = indexAgents(v)
        assertEquals(OrgAgentMark("Reviewer", "bot", "ppm", archived = false, manager = false), agents["s1"])
        assertTrue(agents.getValue("s1").shown)
        assertFalse(agents.getValue("m1").shown)
        assertFalse(agents.getValue("old").shown)
        assertEquals(emptyMap<String, OrgAgentMark>(), indexAgents(v.copy(enabled = false)))
        assertTrue(canTurnIntoAgent(v, agents, "x"))
        assertFalse(canTurnIntoAgent(v, agents, "s1"))
        assertFalse(canTurnIntoAgent(v, agents, "x", design = true))
        assertFalse(canTurnIntoAgent(v, agents, "x", assistant = true))
        // A manager chat is offered it too (66af192b7): it takes a title and an icon and keeps its place.
        assertTrue(canTurnIntoAgent(v, agents, "m9"))
        assertFalse(canTurnIntoAgent(null, agents, "x"))
    }

    @Test
    fun `live refreshes are a trailing throttle`() {
        assertEquals(2_000L, nextLiveDelay(now = 10_000, lastRead = 10_000))
        assertEquals(500L, nextLiveDelay(now = 11_500, lastRead = 10_000))
        assertEquals(0L, nextLiveDelay(now = 20_000, lastRead = 10_000))
        assertEquals(2_000L, nextLiveDelay(now = 0, lastRead = 10_000))
    }

    @Test
    fun `the chart is one tab, whatever opens it`() {
        assertEquals("org-chart", deriveTabId("org-chart", JsonObject(emptyMap())) { "random" })
    }
}
