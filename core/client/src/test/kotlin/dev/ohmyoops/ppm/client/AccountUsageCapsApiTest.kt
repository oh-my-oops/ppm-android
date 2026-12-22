package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.CapWindow
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * Setting usage caps (ppm/236): one PATCH of `usageCaps` per provider carrying only the windows that changed, the Codex route
 * alone in its body, one Antigravity group at a time, and the server's refusal thrown as it was worded.
 */
class AccountUsageCapsApiTest {
    private fun json(body: String, status: Int = 200) =
        MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()

    private fun <T> withServer(block: suspend (MockWebServer, ApiClient) -> T): T = runBlocking {
        val server = MockWebServer()
        server.start()
        try { block(server, ApiClient(server.url("/"), "t")) } finally { server.close() }
    }

    @Test fun `Claude sends only the window that changed`() = withServer { server, api ->
        server.enqueue(json("""{"ok":true,"data":{"id":"c 1"}}"""))
        api.setAccountUsageCaps("c 1", mapOf(CapWindow.Session to 80))
        val request = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("PATCH /api/accounts/c%201", "${request.method} ${request.url.encodedPath}")
        assertEquals("""{"usageCaps":{"session":80}}""", request.body?.utf8())
    }

    @Test fun `a removed cap is a JSON null and a 100 stays a number`() = withServer { server, api ->
        server.enqueue(json("""{"ok":true,"data":{}}"""))
        api.setAccountUsageCaps("c", linkedMapOf(CapWindow.Weekly to 100, CapWindow.Daily5h to null, CapWindow.DailyWeek to 25))
        assertEquals("""{"usageCaps":{"weekly":100,"daily5h":null,"dailyWeek":25}}""", server.takeRequest(2, TimeUnit.SECONDS)!!.body?.utf8())
    }

    @Test fun `Codex sends usageCaps alone, because its route drops a status beside it`() = withServer { server, api ->
        server.enqueue(json("""{"ok":true,"data":{}}"""))
        api.setCodexUsageCaps("x/1", mapOf(CapWindow.Weekly to 90, CapWindow.Daily5h to 150))
        val request = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("PATCH /api/codex-accounts/x%2F1", "${request.method} ${request.url.encodedPath}")
        assertEquals("""{"usageCaps":{"weekly":90,"daily5h":150}}""", request.body?.utf8())
    }

    @Test fun `Antigravity sends one model group, never a null or empty group`() = withServer { server, api ->
        server.enqueue(json("""{"ok":true,"data":{}}"""))
        server.enqueue(json("""{"ok":true,"data":{}}"""))
        api.setAntigravityUsageCaps("a/1", "gemini", mapOf(CapWindow.Weekly to 80))
        val gemini = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("PATCH /api/antigravity-accounts/a%2F1", "${gemini.method} ${gemini.url.encodedPath}")
        assertEquals("""{"usageCaps":{"groups":{"gemini":{"weekly":80}}}}""", gemini.body?.utf8())

        api.setAntigravityUsageCaps("a/1", "claudeGpt", mapOf(CapWindow.Session to null))
        assertEquals("""{"usageCaps":{"groups":{"claudeGpt":{"session":null}}}}""", server.takeRequest(2, TimeUnit.SECONDS)!!.body?.utf8())
    }

    @Test fun `an empty change is refused before any request, for every provider`() = withServer { server, api ->
        for (send in listOf<suspend () -> Unit>(
            { api.setAccountUsageCaps("c", emptyMap()) },
            { api.setCodexUsageCaps("x", emptyMap()) },
            { api.setAntigravityUsageCaps("a", "gemini", emptyMap()) },
        )) {
            try {
                send()
                fail("expected an empty change to be refused")
            } catch (expected: IllegalArgumentException) {
            }
        }
        assertEquals(0, server.requestCount)
    }

    @Test fun `the server's refusal reaches the caller word for word`() = withServer { server, api ->
        server.enqueue(json("""{"ok":false,"error":"usageCaps.daily5h must be a whole number from 1 to 1000"}""", 400))
        try {
            api.setAccountUsageCaps("c", mapOf(CapWindow.Daily5h to 5000))
            fail("expected a refusal")
        } catch (error: PpmError.Server) {
            assertEquals("usageCaps.daily5h must be a whole number from 1 to 1000", error.message)
        }
    }

    @Test fun `a dead connection is an error, not a hang`() = runBlocking {
        val server = MockWebServer()
        server.start()
        val api = ApiClient(server.url("/"), "t")
        server.close()
        try {
            api.setCodexUsageCaps("x", mapOf(CapWindow.Weekly to 90))
            fail("expected an error")
        } catch (error: PpmError) {
            assertEquals(true, error.message?.isNotBlank())
        }
    }
}
