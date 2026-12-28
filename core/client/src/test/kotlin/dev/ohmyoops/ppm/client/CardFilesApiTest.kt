package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.CardFileKind
import dev.ohmyoops.ppm.protocol.CardFileSmoothState
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/** `/api/card-files/<id>` (web 29b736adb, 5f345b46d): the viewer's info, the bytes' address, the bytes. */
class CardFilesApiTest {
    private val id = "0123456789abcdef0123456789abcdef"

    private fun withServer(vararg responses: MockResponse, block: suspend (MockWebServer, ApiClient) -> Unit) = runBlocking {
        val server = MockWebServer()
        responses.forEach(server::enqueue)
        server.start()
        try { block(server, ApiClient(server.url("/"), "secret")) } finally { server.close() }
    }

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    @Test fun `info reads the file and its smooth copy's state with the token in a header`() = withServer(
        json(200, """{"ok":true,"data":{"file":{"id":"$id","name":"clip.mp4","size":42,"kind":"video","mime":"video/mp4","sha256":"s"},"createdAt":3,"smooth":"pending"}}"""),
    ) { server, api ->
        val info = api.cardFileInfo(id)
        assertEquals(CardFileKind.VIDEO, info.file.kind)
        assertEquals(CardFileSmoothState.PENDING, info.smooth)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/api/card-files/$id/info", request.target)
        assertEquals("Bearer secret", request.headers["Authorization"])
    }

    @Test fun `a file no longer kept, or a server without the route, is an error to show, not a crash`() = withServer(
        json(404, """{"ok":false,"error":"This file is no longer kept (files stay 30 days)"}"""),
        json(404, """{"ok":false,"error":"Not found"}"""),
        json(200, """{"ok":true,"data":{"file":{"name":"no id"}}}"""),
    ) { _, api ->
        try { api.cardFileInfo(id); fail() } catch (e: PpmError.Server) {
            assertEquals(404, e.status)
            assertTrue(e.message!!, e.message!!.contains("no longer kept"))
        }
        try { api.cardFileInfo(id); fail() } catch (e: PpmError.Server) { assertEquals(404, e.status) }
        try { api.cardFileInfo(id); fail() } catch (_: PpmError.BadResponse) { }
    }

    @Test fun `the bytes' address asks for a download or the smooth copy, the token in its query`() {
        val api = ApiClient("https://host.test/root/".toHttpUrl(), "a+b")
        val plain = api.cardFileUrl(id)
        assertEquals("/root/api/card-files/$id", plain.encodedPath)
        assertNull(plain.queryParameter("download"))
        assertNull(plain.queryParameter("variant"))
        assertEquals("a+b", plain.queryParameter("token"))
        assertEquals("1", api.cardFileUrl(id, download = true).queryParameter("download"))
        assertEquals("smooth", api.cardFileUrl(id, smooth = true).queryParameter("variant"))
        assertNull(ApiClient(api.baseUrl, "").cardFileUrl(id).queryParameter("token"))
    }

    @Test fun `the whole file for a thumbnail, and a stream into a file that a failure leaves nothing of`() {
        val bytes = ByteArray(200_000) { (it % 251).toByte() }
        withServer(
            MockResponse.Builder().addHeader("Content-Type", "image/png").body(okio.Buffer().write(bytes)).build(),
            MockResponse.Builder().addHeader("Content-Type", "application/pdf").body(okio.Buffer().write(bytes)).build(),
            json(404, """{"ok":false,"error":"This file is no longer kept (files stay 30 days)"}"""),
        ) { server, api ->
            assertArrayEquals(bytes, api.cardFileBytes(id))
            assertEquals("/api/card-files/$id", server.takeRequest().target)
            val target = File.createTempFile("card-file", ".pdf")
            try {
                api.cardFileToFile(id, target)
                assertArrayEquals(bytes, target.readBytes())
                val request = server.takeRequest()
                assertEquals("Bearer secret", request.headers["Authorization"])
                assertFalse(request.target.contains("token"))
                try { api.cardFileToFile(id, target); fail() } catch (_: PpmError.Server) { }
                assertFalse("a failed download leaves no file", target.exists())
            } finally { target.delete() }
        }
    }

    @Test fun `text is read up to the cap and not past it`() {
        val text = "é".repeat(100_000)
        fun body() = MockResponse.Builder().addHeader("Content-Type", "text/plain").body(text).build()
        withServer(body(), body()) { _, api ->
            assertEquals(text, api.cardFileText(id, 200_000))
            assertEquals(null, api.cardFileText(id, 199_999))
        }
    }

    @Test fun `open answers where the viewers read the file, and knows PPM's own copy`() {
        withServer(
            json(200, """{"ok":true,"data":{"filePath":"out/a.docx","projectName":"demo"}}"""),
            json(200, """{"ok":true,"data":{"filePath":"/h/.ppm/uploads/card-files/ab/a.docx","projectName":null}}"""),
        ) { server, api ->
            val inProject = api.cardFileOpen(id)
            assertEquals(CardFileTarget("demo", "out/a.docx"), inProject)
            assertFalse(inProject.isPpmCopy)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/api/card-files/$id/open", request.target)
            assertTrue(api.cardFileOpen(id).isPpmCopy)
            assertTrue(CardFileTarget(null, "C:\\p\\uploads\\card-files\\ab\\a.docx").isPpmCopy)
            assertFalse(CardFileTarget(null, "/home/u/uploads/card-files").isPpmCopy)
        }
    }
}
