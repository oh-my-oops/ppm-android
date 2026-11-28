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

/** `/api/journal` (routes/journal.ts) and the manager's spec history, as the app calls them. */
class JournalApiTest {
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

    private fun ok(data: String) = MockResponse.Builder().body("""{"ok":true,"data":$data}""").build()

    @Test
    fun `days of one project and of all projects are read, with the next page`() = withServer(
        ok("""{"days":[{"day":"2026-11-28"},{"day":"2026-11-27"}],"nextBefore":"2026-11-27"}"""),
        ok("""{"days":[{"day":"2026-11-28","summary":true,"projects":["ppm","web"]},{"bogus":1}],"nextBefore":null}"""),
    ) { server, api ->
        val one = api.journalDays("my app", before = "2026-11-29", limit = 30)
        assertEquals("/api/journal/days?project=my%20app&limit=30&before=2026-11-29", server.takeRequest().target)
        assertEquals(listOf("2026-11-28", "2026-11-27"), one.days.map { it.day })
        assertNull(one.days[0].projects)
        assertEquals("2026-11-27", one.nextBefore)
        val all = api.journalDays(JOURNAL_ALL_PROJECTS)
        assertEquals("/api/journal/days?project=all&limit=120", server.takeRequest().target)
        assertEquals(listOf(JournalDayEntry("2026-11-28", listOf("ppm", "web"), true)), all.days)
        assertNull(all.nextBefore)
    }

    @Test
    fun `a day reads a project's page, or the summary and every project's page`() = withServer(
        ok("""{"day":"2026-11-28","page":{"project":"ppm","day":"2026-11-28","body":"## Log","revision":3,"updatedAt":1764300000000,"updatedBy":{"kind":"chat","label":"Fix login","sessionId":"s1"}}}"""),
        ok("""{"day":"2026-11-28","summary":{"project":"all","day":"2026-11-28","body":"","revision":0,"updatedAt":null,"updatedBy":null},"pages":[{"project":"web","day":"2026-11-28","body":"x","revision":1,"updatedAt":1,"updatedBy":null}]}"""),
    ) { server, api ->
        val one = api.journalDay("ppm", "2026-11-28")
        assertEquals("/api/journal/day/2026-11-28?project=ppm", server.takeRequest().target)
        val page = one.page!!
        assertEquals(3, page.revision)
        assertEquals(JournalActor("chat", "Fix login", "s1"), page.updatedBy)
        assertEquals(1764300000000L, page.updatedAt)
        val all = api.journalDay(JOURNAL_ALL_PROJECTS, "2026-11-28")
        assertEquals(0, all.summary!!.revision)
        assertNull(all.summary!!.updatedBy)
        assertEquals(listOf("web"), all.pages!!.map { it.project })
    }

    @Test
    fun `a save names the revision it read, and a stale one carries the page's revision`() = withServer(
        ok("""{"project":"ppm","day":"2026-11-28","body":"hi","revision":4,"updatedAt":2,"updatedBy":{"kind":"user","label":"You"}}"""),
        MockResponse.Builder().code(409).body("""{"ok":false,"error":"The page changed","code":"stale","revision":7}""").build(),
    ) { server, api ->
        val saved = api.saveJournalPage("ppm", "2026-11-28", "hi", 3)
        val req = server.takeRequest()
        assertEquals("PUT", req.method)
        assertEquals("/api/journal/day/2026-11-28?project=ppm", req.target)
        assertEquals("""{"body":"hi","revision":3}""", req.body!!.utf8())
        assertEquals(4, saved.revision)
        try {
            api.saveJournalPage("ppm", "2026-11-28", "mine", 3)
            fail("a stale save must throw")
        } catch (e: StaleJournalException) {
            assertEquals(7, e.revision)
            assertEquals("The page changed", e.message)
        }
    }

    @Test
    fun `history, undo, settings and write now`() = withServer(
        ok("""{"items":[{"id":9,"at":5,"kind":"append","actor":{"kind":"chat","label":"Chat"},"previousBody":"","revision":2,"undoOf":null,"undoneBy":11}]}"""),
        ok("""{"project":"ppm","day":"2026-11-28","body":"","revision":3,"updatedAt":6,"updatedBy":null}"""),
        ok("""{"dailySummary":false,"summaryTime":"22:30","lastRun":{"day":"2026-11-27","at":7,"projects":2,"error":null}}"""),
        ok("""{"dailySummary":true,"summaryTime":"21:00","lastRun":null}"""),
        ok("""{"day":"2026-11-28","written":["ppm"],"failed":[{"project":"web","error":"limit"}],"allProjects":true}"""),
    ) { server, api ->
        val items = api.journalHistory("ppm", "2026-11-28")
        assertEquals("/api/journal/day/2026-11-28/history?project=ppm", server.takeRequest().target)
        assertEquals(1, items.size)
        assertEquals(11L, items[0].undoneBy)
        assertEquals("append", items[0].kind)
        assertEquals(3, api.undoJournalChange(9).revision)
        assertEquals("/api/journal/history/9/undo", server.takeRequest().target)
        val s = api.journalSettings()
        server.takeRequest()
        assertFalse(s.dailySummary)
        assertEquals(JournalRunInfo("2026-11-27", 7, 2, null), s.lastRun)
        val saved = api.saveJournalSettings(summaryTime = "21:00")
        assertEquals("""{"summaryTime":"21:00"}""", server.takeRequest().body!!.utf8())
        assertTrue(saved.dailySummary)
        val run = api.summarizeJournalNow()
        assertEquals("/api/journal/summary", server.takeRequest().target)
        assertEquals(listOf("ppm"), run.written)
        assertEquals(listOf("web" to "limit"), run.failed)
    }

    @Test
    fun `a server without the journal fails with its 404`() = withServer(
        MockResponse.Builder().code(404).body("""{"ok":false,"error":"Not found"}""").build(),
    ) { _, api ->
        try {
            api.journalToday()
            fail("a 404 must throw")
        } catch (e: PpmError.Server) {
            assertEquals(404, e.status)
        }
    }

    @Test
    fun `the manager's spec history, undo and revoke`() = withServer(
        ok(
            """{"approves":true,"actions":[
                 {"id":4,"projectKey":"/p","managerSessionId":"m","specSlug":"login","action":"approve","phase":"design","taskId":null,"detail":null,"summary":"Approved design.md","reason":"Matches the plan","at":10,"undoneAt":null},
                 {"id":3,"projectKey":"/p","managerSessionId":"m","specSlug":"login","action":"approve","phase":"drawing","summary":"Approved drawing","reason":"","at":9,"undoneAt":null},
                 {"id":2,"specSlug":"login","action":"run_task","phase":null,"summary":"Ran 1","reason":"","at":8,"undoneAt":null}]}""",
        ),
        ok("""{"message":"design.md waits for your review again."}"""),
        ok("""{"updated":true}"""),
    ) { server, api ->
        val h = api.managerSpecActions("my app")
        assertEquals("/api/assistant/managers/my%20app/spec-actions", server.takeRequest().target)
        assertTrue(h.approves)
        assertEquals(listOf(true, false, false), h.actions.map { it.canUndo })
        assertEquals("design.md waits for your review again.", api.undoManagerSpecAction("my app", 4))
        assertEquals("/api/assistant/managers/my%20app/spec-actions/4/undo", server.takeRequest().target)
        api.revokeManagerSpecs("my app")
        val revoke = server.takeRequest()
        assertEquals("PATCH", revoke.method)
        assertEquals("""{"approves":false}""", revoke.body!!.utf8())
    }
}
