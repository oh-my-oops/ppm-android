package dev.ohmyoops.ppm.client

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** `/api/org` (routes/org.ts), as the app calls it. */
class OrgApiTest {
    private fun <T> withServer(vararg responses: MockResponse, block: suspend (MockWebServer, ApiClient) -> T): T = runBlocking {
        val server = MockWebServer()
        responses.forEach(server::enqueue)
        server.start()
        try {
            block(server, ApiClient(server.url("/"), "t"))
        } finally {
            server.close()
        }
    }

    private fun ok(data: String, code: Int = 200) = MockResponse.Builder().code(code).body("""{"ok":true,"data":$data}""").build()
    private fun refused(code: Int, message: String) = MockResponse.Builder().code(code).body("""{"ok":false,"error":"$message"}""").build()

    private val view = """
        {"enabled":true,"assistant":{"sessionId":"a1"},"projects":[{"name":"ppm","path":"/p","manager":{"sessionId":"m1","providerId":"claude","chatTitle":"Lead","state":"needs","schedules":2,"currentTask":{"id":"t1","ref":"PPM-3","title":"Fix"}},
        "departments":[{"id":"d1","projectName":"ppm","name":"QA","headSessionId":null,"createdAt":5}],
        "members":[{"sessionId":"s1","providerId":"codex","projectName":"ppm","title":"Reviewer","icon":"bug","superiorSessionId":null,"departmentId":"d1","createdByKind":"assistant","createdBySession":null,"createdAt":1,"updatedAt":2,"archivedAt":null,"chatTitle":null,"state":"working","schedules":0,"currentTask":null,"reportsTo":{"kind":"manager","sessionId":"m1"},"future":1},
                   {"sessionId":"s2","providerId":"claude","projectName":"ppm","title":"Old","icon":"nope","superiorSessionId":"s1","departmentId":null,"createdByKind":"user","createdBySession":null,"createdAt":1,"updatedAt":2,"archivedAt":9,"chatTitle":"Old chat","state":"odd","schedules":1,"currentTask":null,"reportsTo":{"kind":"member","sessionId":"s1"}}],
        "children":[{"sessionId":"c1","providerId":"claude","chatTitle":"Child","state":"idle","schedules":0,"currentTask":null,"parentSessionId":"s1"}],
        "childCounts":{"s1":3}}]}
    """.trimIndent()

    @Test
    fun `the chart is read field by field, with unknown icons and states made safe`() = withServer(ok(view)) { server, api ->
        val got = api.orgView("my app")
        assertEquals("/api/org?project=my%20app", server.takeRequest().target)
        assertTrue(got.enabled)
        assertEquals("a1", got.assistantSessionId)
        val p = got.projects.single()
        assertEquals("needs", p.manager!!.state)
        assertEquals(OrgTaskRef("t1", "PPM-3", "Fix"), p.manager!!.currentTask)
        assertEquals(listOf("QA"), p.departments.map { it.name })
        val (s1, s2) = p.members
        assertEquals("bug", s1.icon)
        assertEquals(OrgReportsTo("manager", "m1"), s1.reportsTo)
        assertFalse(s1.archived)
        assertEquals("bot", s2.icon)
        assertEquals("idle", s2.state)
        assertTrue(s2.archived)
        assertEquals("s1", p.children.single().parentSessionId)
        assertEquals(mapOf("s1" to 3), p.childCounts)
    }

    @Test
    fun `an answer with no project list reads as the chart turned off`() = withServer(ok("""{"enabled":true}""")) { server, api ->
        assertEquals(OrgView.OFF, api.orgView())
        assertEquals("/api/org", server.takeRequest().target)
    }

    @Test
    fun `a server without the chart is told apart from a refusal`() = withServer(
        refused(404, "Not found"),
        MockResponse.Builder().code(200).addHeader("Content-Type", "text/html").body("<html>").build(),
        refused(409, "This project already has 20 agents"),
    ) { _, api ->
        for (expectUnsupported in listOf(true, true, false)) {
            try {
                api.orgView()
                fail("expected an error")
            } catch (e: PpmError) {
                assertEquals(expectUnsupported, orgUnsupported(e))
                if (!expectUnsupported) assertEquals("This project already has 20 agents", orgErrorText(e))
            }
        }
    }

    @Test
    fun `settings, members and agents send what the routes take`() = withServer(
        ok("""{"enabled":true}"""),
        ok("""{"member":{"sessionId":"s9","providerId":"claude","projectName":"ppm","title":"Docs","icon":"file-text","createdByKind":"user","createdAt":1,"updatedAt":1,"archivedAt":null,"state":"idle","schedules":0,"reportsTo":{"kind":"manager","sessionId":null}}}""", 201),
        ok("""{"sessionId":"n1","firstMessage":{"sent":false,"error":"busy"}}""", 201),
        ok("""{"sessionId":"n2","firstMessage":null}""", 201),
    ) { server, api ->
        api.setOrgEnabled(true)
        server.takeRequest().let {
            assertEquals("PUT /api/org/settings", "${it.method} ${it.target}")
            assertEquals("""{"enabled":true}""", it.body!!.utf8())
        }
        val member = api.addOrgMember("ppm", "s9", "claude", "Docs", "file-text", null, "d1")!!
        assertEquals("Docs", member.title)
        server.takeRequest().let {
            assertEquals("POST /api/org/members", "${it.method} ${it.target}")
            assertEquals("""{"project":"ppm","sessionId":"s9","providerId":"claude","title":"Docs","icon":"file-text","superiorSessionId":null,"departmentId":"d1"}""", it.body!!.utf8())
        }
        val made = api.createOrgAgent("ppm", "codex", "Review PR agent", "bot", "s1", null, "Review PR 4")
        assertEquals(OrgCreatedAgent("n1", false, "busy"), made)
        assertEquals(
            """{"project":"ppm","providerId":"codex","title":"Review PR agent","icon":"bot","superiorSessionId":"s1","departmentId":null,"firstMessage":"Review PR 4"}""",
            server.takeRequest().body!!.utf8(),
        )
        val quiet = api.createOrgAgent("ppm", "codex", "X", null, null, null, "  ")
        assertNull(quiet.firstMessageSent)
        assertEquals("""{"project":"ppm","providerId":"codex","title":"X","superiorSessionId":null,"departmentId":null}""", server.takeRequest().body!!.utf8())
    }

    @Test
    fun `a member change sends only what changed, null clearing`() = withServer(
        ok("""{"member":null}"""), ok("""{"member":null}"""), ok("{}"), ok("{}"), ok("""{"removed":true}"""),
    ) { server, api ->
        api.updateOrgMember("s/1", OrgMemberPatch(title = "T", icon = "bug"))
        server.takeRequest().let {
            assertEquals("PATCH /api/org/members/s%2F1", "${it.method} ${it.target}")
            assertEquals("""{"title":"T","icon":"bug"}""", it.body!!.utf8())
        }
        api.updateOrgMember("s1", OrgMemberPatch(changeSuperior = true, superior = null, changeDepartment = true, department = "d2"))
        assertEquals("""{"superiorSessionId":null,"departmentId":"d2"}""", server.takeRequest().body!!.utf8())
        api.archiveOrgMember("s1")
        assertEquals("POST /api/org/members/s1/archive", server.takeRequest().let { "${it.method} ${it.target}" })
        api.restoreOrgMember("s1")
        assertEquals("POST /api/org/members/s1/restore", server.takeRequest().let { "${it.method} ${it.target}" })
        api.removeOrgMember("s1")
        assertEquals("DELETE /api/org/members/s1", server.takeRequest().let { "${it.method} ${it.target}" })
    }

    @Test
    fun `departments are created, changed and deleted`() = withServer(
        ok("""{"department":{"id":"d1","projectName":"ppm","name":"QA","headSessionId":null,"createdAt":1}}""", 201),
        ok("""{"department":{"id":"d1","projectName":"ppm","name":"Tests","headSessionId":"s1","createdAt":1}}"""),
        ok("""{"removed":true}"""),
    ) { server, api ->
        assertEquals("QA", api.createOrgDepartment("ppm", "QA")!!.name)
        assertEquals("""{"project":"ppm","name":"QA","headSessionId":null}""", server.takeRequest().body!!.utf8())
        assertEquals("s1", api.updateOrgDepartment("d1", name = "Tests", changeHead = true, headSessionId = "s1")!!.headSessionId)
        server.takeRequest().let {
            assertEquals("PATCH /api/org/departments/d1", "${it.method} ${it.target}")
            assertEquals("""{"name":"Tests","headSessionId":"s1"}""", it.body!!.utf8())
        }
        api.deleteOrgDepartment("d1")
        assertEquals("DELETE /api/org/departments/d1", server.takeRequest().let { "${it.method} ${it.target}" })
    }
}
