package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.LocatedPath
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `POST /api/fs/locate` (`locatePaths` in `file-browser-locate.ts`). */
class FsLocateApiTest {
    @Test
    fun `paths go out at most a hundred a request, with the chat's project, and come back in order`() = runBlocking {
        val server = MockWebServer()
        val first = (0 until 100).joinToString(",") { """{"input":"p$it","ok":false,"error":"No folder or file at p$it."}""" }
        server.enqueue(MockResponse.Builder().body("""{"ok":true,"data":{"results":[$first]}}""").build())
        server.enqueue(MockResponse.Builder().body("""{"ok":true,"data":{"results":[{"input":"p100","ok":true,"kind":"folder","dir":"/a/p100","select":null}]}}""").build())
        server.enqueue(MockResponse.Builder().code(404).body("""{"ok":false,"error":"Not found"}""").build())
        server.start()
        try {
            val api = ApiClient(server.url("/"), "t")
            val results = api.fsLocate((0..100).map { "p$it" }, project = "app")
            assertEquals(101, results.size)
            assertEquals(LocatedPath.Found("p100", true, "/a/p100", null), results.last())
            val one = server.takeRequest()
            assertEquals("POST /api/fs/locate", "${one.method} ${one.target}")
            assertTrue(one.body!!.utf8().endsWith(""""p99"],"project":"app"}"""))
            assertEquals("""{"paths":["p100"],"project":"app"}""", server.takeRequest().body?.utf8())
            // An older server has no route: an error, which leaves every path as text.
            assertTrue(runCatching { api.fsLocate(listOf("a/b/")) }.exceptionOrNull() is PpmError)
        } finally {
            server.close()
        }
    }
}
