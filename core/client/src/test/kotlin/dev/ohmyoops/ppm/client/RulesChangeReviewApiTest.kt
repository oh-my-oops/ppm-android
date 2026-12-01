package dev.ohmyoops.ppm.client

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** `GET /api/assistant/cards/:id/rules-change` (web a71637851): a held rules change read whole for its card. */
class RulesChangeReviewApiTest {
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

    @Test
    fun `the card and its whole change are read from the card's address`() = withServer(
        MockResponse.Builder().code(200).body(
            """{"ok":true,"data":{"card":{"id":"c 1","kind":"rules_change","title":"t","status":"open","payload":{"rulesHash":"h"}},
            "change":{"waiting":true,"changes":[{"op":"add","line":"- b"}],"proposed":null,"hiddenCharacters":false,"baseChanged":false}}}""",
        ).build(),
    ) { server, api ->
        val loaded = api.rulesChangeReview("c 1")
        assertEquals("/api/assistant/cards/c%201/rules-change", server.takeRequest().target)
        assertEquals("c 1", loaded.card.id)
        assertTrue(loaded.change.waiting)
        assertEquals("- b", loaded.change.changes!!.single().line)
    }

    @Test
    fun `a refusal comes back with the server's words`() = withServer(
        MockResponse.Builder().code(404).body("""{"ok":false,"error":"No such rules change"}""").build(),
    ) { _, api ->
        try {
            api.rulesChangeReview("c")
            fail("expected a refusal")
        } catch (e: PpmError.Server) {
            assertEquals(404, e.status)
            assertEquals("No such rules change", e.serverMessage)
        }
    }
}
