package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class ConsoleHostApiTest {
    private fun ok(data: String) = MockResponse.Builder()
        .addHeader("Content-Type", "application/json")
        .body("""{"ok":true,"data":$data}""")
        .build()

    private fun withServer(vararg responses: MockResponse, block: suspend (MockWebServer, ApiClient) -> Unit) = runBlocking {
        val server = MockWebServer()
        responses.forEach(server::enqueue)
        server.start()
        try {
            block(server, ApiClient(server.url("/"), "secret"))
        } finally {
            server.close()
        }
    }

    @Test
    fun `status, off and path-used go to their routes with no Origin`() = withServer(
        ok("""{"supported":true,"service":"on","paths":{"counts":{},"fallbacks":0}}"""),
        ok("""{"off":true}"""),
        ok("""{"counts":{},"fallbacks":1}"""),
    ) { server, api ->
        assertEquals("on", api.consoleHostStatus()["service"].string)
        val get = server.takeRequest()
        assertEquals("GET", get.method)
        assertEquals("/api/console-host/status", get.target)
        assertNull(get.headers["Origin"])

        assertEquals(true, api.consoleHostOff()["off"].bool)
        val off = server.takeRequest()
        assertEquals("POST", off.method)
        assertEquals("/api/console-host/off", off.target)
        assertNull(off.headers["Origin"])

        api.consoleHostPathUsed("legacy", "not-installed", fallback = true)
        val used = server.takeRequest()
        assertEquals("/api/console-host/path-used", used.target)
        val body = WireJson.parse(used.body!!.utf8())
        assertEquals("legacy", body["path"].string)
        assertEquals("not-installed", body["reason"].string)
        assertEquals(true, body["fallback"].bool)
    }

    @Test
    fun `an older PPM answers 404, which callers can tell apart`() = withServer(
        MockResponse.Builder().code(404).addHeader("Content-Type", "application/json").body("""{"ok":false,"error":"Not found"}""").build(),
    ) { _, api ->
        val e = runCatching { api.consoleHostStatus() }.exceptionOrNull()
        assertTrue(e is PpmError.Server && e.status == 404)
    }

    @Test
    fun `the page probe sends nothing of PPM's and reads only success`() = runBlocking {
        val page = MockWebServer()
        page.enqueue(MockResponse.Builder().body("<html></html>").build())
        page.enqueue(MockResponse.Builder().code(404).body("not found").build())
        page.start()
        try {
            val origin = page.url("/").toString().trimEnd('/')
            assertTrue(probeConsoleHostPage(origin, 3_000))
            val req = page.takeRequest()
            assertEquals("/", req.target)
            assertNull(req.headers["Authorization"])
            assertNull(req.headers[PpmHttp.SETTINGS_CLIENT_HEADER])
            assertFalse(req.target.contains("token"))
            assertFalse(probeConsoleHostPage(origin, 3_000))
        } finally {
            page.close()
        }
        // Nobody there, an address that is no URL, and a page that never answers in time.
        val gone = MockWebServer().apply { start() }
        val goneOrigin = gone.url("/").toString()
        gone.close()
        assertFalse(probeConsoleHostPage(goneOrigin, 3_000))
        assertFalse(probeConsoleHostPage("not a url", 3_000))
        val slow = MockWebServer()
        slow.enqueue(MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).body("late").build())
        slow.start()
        try {
            val started = System.nanoTime()
            assertFalse(probeConsoleHostPage(slow.url("/").toString(), 300))
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 4_000)
        } finally {
            slow.close()
        }
    }
}
