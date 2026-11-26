package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.FileIndexAnswer
import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A list the server cut at its entry cap (861f1c946): `truncated` beside `tooLarge`, `indexTruncatedAt`. */
class FileIndexTruncatedTest {
    @Test
    fun `truncated is read beside tooLarge, and an older server's answer is not cut`() {
        assertEquals(FileIndexAnswer.TooLarge(300_000, truncated = true), FileIndexAnswer.from(WireJson.parse("""{"tooLarge":true,"count":300000,"truncated":true}""")))
        assertEquals(FileIndexAnswer.TooLarge(75_000), FileIndexAnswer.from(WireJson.parse("""{"tooLarge":true,"count":75000}""")))
    }

    @Test
    fun `the store keeps where the list was cut, and drops it with a whole list or another project`() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse.Builder().body("""{"ok":true,"data":{"tooLarge":true,"count":300000,"truncated":true}}""").build())
        server.enqueue(MockResponse.Builder().body("""{"ok":true,"data":[{"path":"a.ts","name":"a.ts","type":"file"}]}""").build())
        server.enqueue(MockResponse.Builder().body("""{"ok":true,"data":{"tooLarge":true,"count":300000,"truncated":true}}""").build())
        server.enqueue(MockResponse.Builder().body("""{"ok":true,"data":{"tooLarge":true,"count":80000}}""").build())
        server.start()
        try {
            val store = FileIndexStore(ApiClient(server.url("/"), "t"), this)
            store.load("p").join()
            assertEquals(300_000, store.state.value.truncatedAt)
            assertTrue(store.state.value.remote)
            store.load("p").join()
            assertNull(store.state.value.truncatedAt)
            store.load("p").join()
            assertEquals(300_000, store.state.value.truncatedAt)
            // Another project starts from nothing while it loads.
            store.load("q")
            assertNull(store.state.value.truncatedAt)
            store.load("q").join()
            assertNull("too large but not cut: no notice", store.state.value.truncatedAt)
        } finally {
            server.close()
        }
    }
}
