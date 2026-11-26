package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserSettings
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class WebBrowserApiTest {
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
    fun `capabilities, settings, start, stop and clear go to their routes`() = withServer(
        ok("""{"available":true,"enabled":true,"browsers":[{"path":"/usr/bin/google-chrome","name":"Chrome","version":"131"}],"installHint":null,"publicRequest":false,"refused":null,"state":"stopped","settings":{"maxTabs":4}}"""),
        ok("""{"enabled":false,"maxTabs":2}"""),
        ok("""{"state":"running"}"""),
        ok("""{"state":"stopped"}"""),
        ok("""{"cleared":true}"""),
    ) { server, api ->
        val caps = api.webBrowserCapabilities()
        assertTrue(caps.offered)
        assertEquals("/api/web-browser/capabilities", server.takeRequest().target)

        val saved = api.saveWebBrowserSettings(WebBrowserSettings(enabled = false, maxTabs = 2))
        assertEquals(false, saved.enabled)
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/api/web-browser/settings", put.target)
        val body = WireJson.parse(put.body!!.utf8())
        assertEquals(WebBrowserSettings(enabled = false, maxTabs = 2), WebBrowserSettings.parse(body))

        api.startWebBrowser()
        assertEquals("/api/web-browser/start", server.takeRequest().target)
        api.stopWebBrowser()
        assertEquals("/api/web-browser/stop", server.takeRequest().target)
        api.clearWebBrowserData()
        assertEquals("/api/web-browser/clear-data", server.takeRequest().target)
    }

    @Test
    fun `a refused start carries the server's code`() = withServer(
        MockResponse.Builder().code(503).addHeader("Content-Type", "application/json")
            .body("""{"ok":false,"error":"No Chrome or Edge was found","code":"no-browser"}""").build(),
    ) { _, api ->
        try {
            api.startWebBrowser()
            fail("expected a refusal")
        } catch (e: PpmError.Server) {
            assertEquals("no-browser", e.code)
            assertEquals("No Chrome or Edge was found", e.serverMessage)
        }
    }

    @Test
    fun `a download is a one-use ticket fetched once, an upload a raw body with its name in a header`() = withServer(
        ok("""{"url":"/api/web-browser/download/t-123"}"""),
        MockResponse.Builder().addHeader("Content-Type", "application/octet-stream").body("file-bytes").build(),
        ok("""{"id":"up-1"}"""),
        MockResponse.Builder().code(410).addHeader("Content-Type", "application/json").body("""{"ok":false,"error":"this download link has expired"}""").build(),
    ) { server, api ->
        val ticket = api.webBrowserDownloadTicket("dl/1")
        assertEquals("/api/web-browser/downloads/dl%2F1/ticket", server.takeRequest().target)
        val out = ByteArrayOutputStream()
        api.downloadWebBrowserFile(ticket, out)
        assertEquals("/api/web-browser/download/t-123", server.takeRequest().target)
        assertEquals("file-bytes", out.toString(Charsets.UTF_8))

        val id = api.uploadWebBrowserFile("ảnh 1.png", 3) { ByteArrayInputStream(byteArrayOf(1, 2, 3)) }
        assertEquals("up-1", id)
        val up = server.takeRequest()
        assertEquals("/api/web-browser/uploads", up.target)
        assertEquals("%E1%BA%A3nh%201.png", up.headers["X-File-Name"])
        assertEquals("application/octet-stream", up.headers["Content-Type"])
        assertArrayEquals(byteArrayOf(1, 2, 3), up.body!!.toByteArray())

        try {
            api.downloadWebBrowserFile(ticket, ByteArrayOutputStream())
            fail("expected the spent ticket to be refused")
        } catch (e: PpmError.Server) {
            assertEquals(410, e.status)
        }
    }

    @Test
    fun `the socket URL carries the token and the right path`() {
        val api = ApiClient(okhttp3.HttpUrl.Builder().scheme("https").host("ppm.example").build(), "t k")
        assertEquals("wss://ppm.example/ws/web-browser?token=t%20k", api.webBrowserSocketUrl())
    }
}
