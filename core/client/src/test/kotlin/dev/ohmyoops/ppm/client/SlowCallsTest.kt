package dev.ohmyoops.ppm.client

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * On 2026-12-08 the phone's chat list spun for minutes while the server answered in milliseconds,
 * and nothing in the logs said where the requests were. [SlowCalls] names each request that waited
 * long for its answer, with the step it reached, so the next one is explained.
 */
class SlowCallsTest {
    private val server = MockWebServer()
    private val lines = CopyOnWriteArrayList<String>()
    private val slowCalls = SlowCalls(report = { lines += it }, thresholdMs = 300)
    private val client = OkHttpClient.Builder().eventListenerFactory(slowCalls).build()

    @After
    fun tearDown() {
        client.dispatcher.cancelAll()
        server.close()
    }

    private fun get(path: String) = client.newCall(Request.Builder().url(server.url(path)).build())

    @Test
    fun aSlowAnswerIsNamedWithItsSteps() {
        server.enqueue(MockResponse.Builder().headersDelay(600, TimeUnit.MILLISECONDS).body("{}").build())
        server.start()
        get("/api/project/ppm/chat/sessions?limit=50&token=secret").execute().close()

        assertEquals(1, lines.size)
        val line = lines.single()
        assertTrue(line, line.startsWith("GET /api/project/ppm/chat/sessions answered 200 after 0."))
        assertTrue(line, line.contains("connect+") && line.contains("sent+") && line.contains("headers+"))
        assertFalse("no query, no token: $line", line.contains("secret") || line.contains("limit"))
    }

    @Test
    fun aQuickAnswerIsNotNamed() {
        server.enqueue(MockResponse.Builder().body("{}").build())
        server.start()
        get("/api/info").execute().close()
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun aRequestStillWaitingIsNamedOnceBySweep() {
        server.enqueue(MockResponse.Builder().headersDelay(5, TimeUnit.SECONDS).body("{}").build())
        server.start()
        get("/api/projects").enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) = Unit
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) = response.close()
        })
        Thread.sleep(500)
        slowCalls.sweep()
        slowCalls.sweep()

        assertEquals(1, lines.size)
        assertTrue(lines.single(), lines.single().startsWith("GET /api/projects still waiting after 0."))
        assertTrue(lines.single(), lines.single().contains("sent+"))
    }

    @Test
    fun aStreamThatAnsweredAtOnceIsNotSlowForStayingOpen() {
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "text/event-stream")
                .chunkedBody(Buffer().writeUtf8("data: 1\n\n".repeat(3)), 4)
                .throttleBody(4, 300, TimeUnit.MILLISECONDS)
                .build(),
        )
        server.start()
        get("/api/system/resources/stream").execute().use { it.body.string() }
        slowCalls.sweep()
        assertEquals(emptyList<String>(), lines)
    }
}
