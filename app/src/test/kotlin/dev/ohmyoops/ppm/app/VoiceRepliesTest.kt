package dev.ohmyoops.ppm.app

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.TtsStatus
import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.coroutines.launch
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Reading answers aloud across a server switch (`VoiceReplies`): what the old server answers late
 * neither replaces the new server's settings nor starts playing, and a reply that cannot be stored
 * on this device is a toast, not a crash.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VoiceRepliesTest {
    private val servers = CopyOnWriteArrayList<MockWebServer>()
    private val asked = CopyOnWriteArrayList<String>()
    private lateinit var model: AppModel
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setUp() {
        // Robolectric's player plays any file, two seconds long.
        ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(2_000, 0) }
        model = AppModel(app)
    }

    @After
    fun tearDown() {
        app.cacheDir.setWritable(true)
        servers.forEach { it.close() }
    }

    private fun status(speed: Double) = """{"supported":true,"installed":true,"modelId":"supertonic-3","downloadBytes":0,
        "license":{"id":"openrail-m","name":"OpenRAIL-M","url":"https://x"},"licenseAccepted":null,"job":null,"missingTool":null,
        "voices":[{"sid":0,"name":"F1","gender":"female"}],"restrictions":[],"ffmpeg":true,
        "settings":{"enabled":true,"when":"always","engine":"host","sid":0,"speed":$speed,"quality":"fast"}}"""

    /** A server whose status says [speed]; [gate] holds the status read and the reply's download until it opens. */
    private fun server(speed: Double, gate: CountDownLatch? = null): ApiClient {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                asked += path
                val json = MockResponse.Builder().addHeader("Content-Type", "application/json")
                return when {
                    path == "/api/speech/tts/status" -> {
                        gate?.await(10, TimeUnit.SECONDS)
                        json.body("""{"ok":true,"data":${status(speed)}}""").build()
                    }
                    path == "/api/speech/voice-replies/speak" ->
                        json.body("""{"ok":true,"data":{"entry":{"path":"reply-1.ogg","durationSec":2,"lang":"en","sid":0},"keys":[]}}""").build()
                    path.endsWith("/uploads/reply-1.ogg") -> {
                        gate?.await(10, TimeUnit.SECONDS)
                        MockResponse.Builder().body("OggS-not-really").build()
                    }
                    else -> MockResponse.Builder().code(404).build()
                }
            }
        }
        server.start()
        servers += server
        return ApiClient(server.url("/"), "secret")
    }

    private fun idleUntil(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!done()) {
            check(System.currentTimeMillis() < deadline) { "timed out waiting for $what" }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            Thread.sleep(10)
        }
    }

    private fun settle() = repeat(20) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        Thread.sleep(10)
    }

    private fun cachedReplies() = app.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("voice-reply") }

    @Test
    fun `the old server's late status does not replace the new server's`() {
        val gate = CountDownLatch(1)
        val a = server(0.8, gate)
        val b = server(1.2)
        val replies = model.voiceReplies
        model.api = a
        var aDone = false
        model.scope.launch {
            replies.refresh(a)
            aDone = true
        }
        settle()
        // The app moves to B (as `openSelectedServer` does) while A's read is out.
        replies.serverClosed()
        model.api = b
        var bDone = false
        model.scope.launch {
            replies.refresh(b)
            bDone = true
        }
        idleUntil("B's status") { bDone }
        assertEquals(1.2, replies.settings?.speed)
        gate.countDown()
        idleUntil("A's late answer") { aDone }
        settle()
        assertEquals("B's settings stay", 1.2, replies.settings?.speed)
    }

    @Test
    fun `a reply asked of the old server does not play after the switch, nor toast`() {
        val gate = CountDownLatch(1)
        val a = server(1.0, gate)
        val replies = model.voiceReplies
        model.api = a
        replies.noteStatus(TtsStatus.from(WireJson.parse(status(1.0)))!!)
        replies.press("s1", "p", "Hello there.")
        // The reply is made; its file is on its way down when the app leaves the server.
        idleUntil("the reply's download") { asked.any { it.endsWith("/uploads/reply-1.ogg") } }
        replies.serverClosed()
        assertTrue("nothing is being made once the server is left", replies.playback.value.making.isEmpty())
        assertNull("nor its status kept", replies.status)
        model.api = server(1.0)
        gate.countDown()
        settle()
        assertNull("A's reply does not start", replies.playback.value.playing)
        assertTrue(replies.playback.value.making.isEmpty())
        assertTrue("no toast for a server left", model.toasts.isEmpty())
        assertTrue("nothing stored for it", cachedReplies().isEmpty())
    }

    @Test
    fun `a stored reply plays from a file of its own, deleted when it stops`() {
        val replies = model.voiceReplies
        model.api = server(1.0)
        replies.noteStatus(TtsStatus.from(WireJson.parse(status(1.0)))!!)
        replies.press("s1", "p", "Hello there.")
        idleUntil("the reply playing") { replies.playback.value.playing != null }
        assertEquals(1, cachedReplies().size)
        replies.stop()
        assertTrue("the file goes with the player", cachedReplies().isEmpty())
        assertTrue(model.toasts.isEmpty())
    }

    @Test
    fun `a reply that cannot be stored on this device is a toast, not a crash`() {
        val a = server(1.0)
        val replies = model.voiceReplies
        model.api = a
        replies.noteStatus(TtsStatus.from(WireJson.parse(status(1.0)))!!)
        // A full disk, as far as the cache folder goes.
        assertTrue(app.cacheDir.setWritable(false))
        replies.press("s1", "p", "Hello there.")
        idleUntil("the toast") { model.toasts.isNotEmpty() }
        val toast = model.toasts.single().message
        assertEquals("Could not read this answer aloud", toast.title)
        assertTrue(toast.description.orEmpty(), toast.description.orEmpty().startsWith("This device could not store the reply"))
        assertNull(replies.playback.value.playing)
        idleUntil("the press to finish") { replies.playback.value.making.isEmpty() }
        assertTrue(cachedReplies().isEmpty())
    }
}
