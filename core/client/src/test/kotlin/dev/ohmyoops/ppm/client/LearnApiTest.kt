package dev.ohmyoops.ppm.client

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Learning's calls (ppm-rs `learn-api.ts`): where each goes and what it sends. */
class LearnApiTest {
    private fun ok(data: String) = MockResponse.Builder().code(200).body("""{"ok":true,"data":$data}""").build()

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

    @Test fun `runs and items are read per project or for all`() = withServer(
        ok("""{"enabled":true,"totals":{"runs":1},"runs":[],"projects":[]}"""),
        ok("""{"items":[],"spend":{},"settings":{}}"""),
    ) { server, api ->
        api.learnRuns("my app", 30)
        assertEquals("/api/learn/runs?days=30&project=my%20app", server.takeRequest().target)
        api.learnItems(null)
        assertEquals("/api/learn/items", server.takeRequest().target)
    }

    @Test fun `save sends the place, an edited text and the lesson to retire`() = withServer(
        ok("""{"item":{"id":"a b","project":"p","target":"memory","status":"adopted"}}"""),
        ok("""{}"""),
    ) { server, api ->
        api.saveLesson("a b", "memory", lesson = "New", retire = "old")
        val req = server.takeRequest()
        assertEquals("POST /api/learn/items/a%20b/save", req.method + " " + req.target)
        assertEquals("""{"target":"memory","lesson":"New","retire":"old"}""", req.body!!.utf8())
        api.lockLesson("x", true)
        val lock = server.takeRequest()
        assertEquals("/api/learn/items/x/lock", lock.target)
        assertEquals("""{"locked":true}""", lock.body!!.utf8())
    }

    @Test fun `room, ledger, undo, unused and the daily card's buttons`() = withServer(
        ok("""{"cap":12,"what":"lessons","used":12,"full":true,"inForce":[{"id":"i","project":"p","target":"memory","status":"adopted"}]}"""),
        ok("""{"entries":[{"id":4,"action":"saved","place":"memory","canUndo":true}]}"""),
        ok("""{}"""),
        ok("""{"items":[{"id":"u","project":"p","target":"memory","status":"adopted"}]}"""),
        ok("""{"said":"Saved 2 lessons."}"""),
        ok("""{"measured":5,"retireCards":1}"""),
        ok("""{"verdict":"failed","message":"boom"}"""),
        MockResponse.Builder().code(500).body("""{"ok":false,"error":"no"}""").build(),
    ) { server, api ->
        assertEquals(true, api.lessonRoom("i", "memory").full)
        assertEquals("/api/learn/room?item=i&target=memory", server.takeRequest().target)
        assertEquals(4L, api.learnLedger("p").single().id)
        assertEquals("/api/learn/ledger?project=p", server.takeRequest().target)
        api.undoLearnChange(4)
        assertEquals("/api/learn/ledger/4/undo", server.takeRequest().target)
        assertEquals("u", api.unusedLessons(null).single().id)
        server.takeRequest()
        assertEquals("Saved 2 lessons.", api.dailyLessonsSaveAll())
        assertEquals("/api/learn/daily/save-all", server.takeRequest().target)
        assertEquals(5 to 1, api.measureLessonEffects())
        server.takeRequest()
        val turn = api.learnFromTurn("s1")
        assertEquals("failed", turn.verdict)
        assertEquals("""{"sessionId":"s1"}""", server.takeRequest().body!!.utf8())
        assertNull("a room that cannot be read lets Save go ahead", api.learnRoomOrNull("i", "memory"))
    }

    @Test fun `settings go to the learn settings route`() = withServer(ok("""{}""")) { server, api ->
        api.putLearnSettings(mapOf("daily_usd" to JsonPrimitive(1.25)))
        val req = server.takeRequest()
        assertEquals("PUT /api/settings/learn", req.method + " " + req.target)
        assertEquals("""{"daily_usd":1.25}""", req.body!!.utf8())
    }
}
