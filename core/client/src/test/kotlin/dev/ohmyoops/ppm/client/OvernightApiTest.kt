package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.OvernightSettings
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

/** Overnight's calls (ppm-rs `overnight-client.ts`): where each goes and what it sends. */
class OvernightApiTest {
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

    private val answer = """{"project":"my app","settings":{"enabled":false,"autonomy":"off","extra":1},"categories":[],"latestWake":"08:00"}"""

    @Test fun `settings are read and saved per project, with the typed name only when confirming`() = withServer(
        ok(answer),
        ok(answer),
        ok(answer.dropLast(1) + ""","pending":{"cardId":"c9"}}"""),
    ) { server, api ->
        val s = api.overnightSettings("my app")
        assertEquals("/api/overnight/projects/my%20app/settings", server.takeRequest().target)
        api.saveOvernightSettings("my app", s.settings.copy(enabled = true))
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        val body = WireJson.parse(put.body!!.utf8())
        assertEquals("true", body["enabled"].toString())
        assertEquals("1", body["extra"].toString())
        assertEquals(null, body["confirm"])
        val r = api.saveOvernightSettings("my app", OvernightSettings(autonomy = "no_limits"), confirm = "my app")
        assertEquals("my app", WireJson.parse(server.takeRequest().body!!.utf8())["confirm"].string)
        assertEquals("c9", r.pendingCardId)
    }

    @Test fun `nights, stop and dismiss`() = withServer(
        ok("""[{"id":"n 1","night":"2026-12-15","state":"running","autonomy":"off"}]"""),
        ok("""{"stopped":true}"""),
        ok("""{"dismissed":true}"""),
    ) { server, api ->
        assertEquals("n 1", api.overnightNights("web").single().id)
        assertEquals("/api/overnight/nights?project=web", server.takeRequest().target)
        api.stopOvernightNight("n 1")
        assertEquals("POST /api/overnight/nights/n%201/stop", server.takeRequest().let { it.method + " " + it.target })
        api.dismissOvernightWaiting(42)
        assertEquals("/api/overnight/waiting/42/dismiss", server.takeRequest().target)
    }
}
