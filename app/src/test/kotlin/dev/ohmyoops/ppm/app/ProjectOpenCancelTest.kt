package dev.ohmyoops.ppm.app

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.client.ApiClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * On 2026-12-09 the phone's chat list spun for minutes after switching project: the project
 * sheet opened the project in its own scope and closed at once, which cancelled the read of the
 * list half way and left it "loading" — and opening the same project again did nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProjectOpenCancelTest {
    private fun json(data: String) =
        MockResponse.Builder().addHeader("Content-Type", "application/json").body("""{"ok":true,"data":$data}""").build()

    @Test
    fun `a project whose opening was given up half way loads when opened again`() {
        val sessionReads = AtomicInteger()
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when {
                request.target.contains("/chat/sessions") -> {
                    val sessions = json("""{"sessions":[{"id":"s1","title":"First"}],"hasMore":false}""")
                    // The first read is slow, so the opening is still waiting on it when given up.
                    if (sessionReads.incrementAndGet() == 1) sessions.newBuilder().headersDelay(2, TimeUnit.SECONDS).build() else sessions
                }
                request.target.contains("/providers") -> json("[]")
                else -> json("{}")
            }
        }
        server.start()
        try {
            val model = AppModel(ApplicationProvider.getApplicationContext<Application>()).apply {
                api = ApiClient(server.url("/"), "secret")
            }
            runBlocking {
                val opening = launch { model.openProject("b") }
                while (sessionReads.get() == 0) delay(10)
                opening.cancel()
                opening.join()
            }
            assertNotEquals(AppModel.Load.Loading, model.sessionsLoad)

            runBlocking { model.openProject("b") }
            assertEquals(AppModel.Load.Loaded, model.sessionsLoad)
            assertEquals(listOf("s1"), model.sessions.map { it.id })
        } finally {
            server.close()
        }
    }
}
