package dev.ohmyoops.ppm.media

import com.sun.net.httpserver.HttpServer
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.cardFileUrl
import dev.ohmyoops.ppm.client.rawMediaUrl
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference

/**
 * A report card's file through the player's transport (web 29b736adb): its route is allowed with the
 * token moved to a header, and it keeps the player's Range, which the server answers so a seek is one
 * small request. Download asks for the attachment and streams it.
 */
class CardFileMediaRequestsTest {
    private val id = "0123456789abcdef0123456789abcdef"

    @Test fun `a card file is a media route, by an id of PPM's shape only, with the token in a header`() {
        val api = ApiClient("https://host.test/root/".toHttpUrl(), "secret")
        val request = mediaRequest(api, api.cardFileUrl(id, smooth = true))
        assertEquals("Bearer secret", request.header("Authorization"))
        assertNull(request.url.queryParameter("token"))
        assertEquals("smooth", request.url.queryParameter("variant"))
        assertTrue(isCardFileRequest(api, request))
        assertSame(rangeMediaHttp, mediaHttpFor(api, request))
        // The project and host routes keep the whole-file transport.
        assertSame(mediaHttp, mediaHttpFor(api, mediaRequest(api, api.rawMediaUrl(null, "/a.mp4"))))
        for (bad in listOf("card-files/abc", "card-files/$id/info", "card-files/${id.uppercase()}")) {
            assertThrows(IllegalArgumentException::class.java) { mediaRequest(api, "https://host.test/root/api/$bad".toHttpUrl()) }
        }
    }

    @Test fun `the card file transport keeps Range and asks for the bytes as stored`() {
        val seen = AtomicReference<com.sun.net.httpserver.Headers>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/card-files/$id") { exchange ->
            seen.set(exchange.requestHeaders)
            exchange.sendResponseHeaders(206, 4); exchange.responseBody.use { it.write(byteArrayOf(1, 2, 3, 4)) }
        }
        server.start()
        try {
            val api = ApiClient("http://127.0.0.1:${server.address.port}/".toHttpUrl(), "wire-secret")
            val request = mediaRequest(api, api.cardFileUrl(id)).newBuilder().header("Range", "bytes=2-5").build()
            mediaHttpFor(api, request).newCall(request).execute().use { assertEquals(206, it.code) }
            assertEquals("bytes=2-5", seen.get().getFirst("Range"))
            assertEquals("identity", seen.get().getFirst("Accept-Encoding"))
            assertEquals("Bearer wire-secret", seen.get().getFirst("Authorization"))
        } finally { server.stop(0) }
    }

    @Test fun `download asks for the attachment and streams the exact bytes`() = runBlocking {
        val bytes = ByteArray(150_001) { (it % 199).toByte() }
        val query = AtomicReference<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/card-files/$id") { exchange ->
            query.set(exchange.requestURI.rawQuery)
            exchange.sendResponseHeaders(200, bytes.size.toLong()); exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val api = ApiClient("http://127.0.0.1:${server.address.port}/".toHttpUrl(), "dl-secret")
            val out = ByteArrayOutputStream()
            downloadCardFile(api, id, out)
            assertArrayEquals(bytes, out.toByteArray())
            assertEquals("download=1", query.get())
            assertFalse(query.get().contains("token"))
        } finally { server.stop(0) }
    }
}
