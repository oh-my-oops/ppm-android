package dev.ohmyoops.ppm.client

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A session tool card's Stop waiting (`stopWaiting` in `session-collab-client.ts`). */
class CollabStopWaitApiTest {
    @Test
    fun `Stop waiting names the call's target, or none to end every wait, and answers how many ended`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse.Builder().body("""{"ok":true,"data":{"stopped":1}}""").build())
        server.enqueue(MockResponse.Builder().body("""{"ok":true,"data":{"stopped":0}}""").build())
        server.enqueue(MockResponse.Builder().code(404).body("""{"ok":false,"error":"Not found"}""").build())
        server.start()
        try {
            val api = ApiClient(server.url("/"), "t")
            assertEquals(1, api.stopCollabWait("my proj", "sess-1", "s-2"))
            val first = server.takeRequest()
            assertEquals("POST /api/project/my%20proj/chat/sessions/sess-1/stop-waiting", "${first.method} ${first.target}")
            assertEquals("""{"target":"s-2"}""", first.body?.utf8())
            assertEquals(0, api.stopCollabWait("my proj", "sess-1", null))
            assertEquals("{}", server.takeRequest().body?.utf8())
            // A server older than the route: an error the card shows, not a crash.
            assertTrue(runCatching { api.stopCollabWait("p", "s", null) }.exceptionOrNull() is PpmError)
        } finally {
            server.close()
        }
    }
}
