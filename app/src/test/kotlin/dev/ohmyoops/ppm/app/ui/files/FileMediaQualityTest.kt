package dev.ohmyoops.ppm.app.ui.files

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.media.VIDEO_QUALITY_KEY
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.HttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val PHONE = "w400dp-h860dp-xxhdpi"
private const val TABLET = "w1280dp-h900dp-xhdpi"

/**
 * Original / Smooth on a File Explorer video (web 5f345b46d `video-preview.tsx`): a bar over a video the
 * device plays itself, Original playing the file and Smooth the server's ~4 Mbit/s transcode once the
 * server says it can make one. A phone starts on Smooth and asks first, so a slow link never starts on
 * the original; a tablet starts on Original and asks only when Smooth is pressed. A server that cannot
 * transcode leaves no choice, and a sound file has none. The real ExoPlayer, on a standard dispatcher
 * (`FileMediaTranscodeTest`); every stream is held until the test is over.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class FileMediaQualityTest {
    private val compose = createComposeRule(StandardTestDispatcher())

    @get:Rule
    val rules: RuleChain = withComposeActivity(compose)

    private val server = MockWebServer()
    private lateinit var model: AppModel
    private val release = CountDownLatch(1)
    private val probeRelease = CountDownLatch(1)
    private val probes = CopyOnWriteArrayList<HttpUrl>()
    private val raws = CopyOnWriteArrayList<HttpUrl>()
    private val streams = CopyOnWriteArrayList<HttpUrl>()
    @Volatile private var transcodable = true

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path.endsWith("/probe") -> {
                        probes += request.url
                        probeRelease.await(20, TimeUnit.SECONDS)
                        json(200, """{"ok":true,"data":{"transcodable":$transcodable,"duration":60,"video":{"codec":"h264"},"audio":{"codec":"aac"}}}""")
                    }
                    path.endsWith("/raw") -> { raws += request.url; release.await(20, TimeUnit.SECONDS); MockResponse.Builder().code(503).build() }
                    path.endsWith("/transcode") && request.method == "GET" -> {
                        streams += request.url; release.await(20, TimeUnit.SECONDS); MockResponse.Builder().code(503).build()
                    }
                    else -> json(200, """{"ok":true,"data":{"stopped":false}}""")
                }
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "secret")
    }

    @After
    fun tearDown() {
        probeRelease.countDown()
        release.countDown()
        server.close()
    }

    private fun show(mobile: Boolean, name: String = "clip.mp4") {
        val path = "/tmp/$name"
        val tab = WorkspaceTab("editor:$path", "editor", name, "app", buildJsonObject {
            put("filePath", path)
            put("projectName", "app")
        })
        compose.setContent { PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { FileMediaView(model, tab) } }
        compose.waitForIdle()
    }

    private fun bars() = compose.onAllNodes(hasTestTag("video-quality-bar")).fetchSemanticsNodes().size

    private val selected = SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)

    private fun until(what: () -> Boolean) = compose.waitUntil(10_000) { compose.waitForIdle(); what() }

    @Test
    fun `a tablet plays the original, and Smooth asks the server then plays its transcode, remembered here`() {
        show(mobile = false)
        until { raws.isNotEmpty() }
        assertEquals(1, bars())
        compose.onNode(hasTestTag("quality-original") and selected).assertExists()
        assertTrue("a tablet on Original asks nothing of ffmpeg", probes.isEmpty())

        compose.onNode(hasTestTag("quality-smooth")).performClick()
        until { probes.isNotEmpty() }
        probeRelease.countDown()
        until { streams.isNotEmpty() }
        assertEquals("smooth", streams.first().queryParameter("quality"))
        compose.onNode(hasTestTag("quality-smooth") and selected).assertExists()
        assertEquals("smooth", PrefsStore(ApplicationProvider.getApplicationContext()).get(VIDEO_QUALITY_KEY))
    }

    @Config(qualifiers = PHONE)
    @Test
    fun `a phone starts on Smooth, waits for the server's answer, and never loads the original`() {
        show(mobile = true)
        until { probes.isNotEmpty() }
        compose.onNode(hasTestTag("quality-smooth") and hasContentDescription("The smooth copy is being prepared")).assertExists()
        probeRelease.countDown()
        until { streams.isNotEmpty() }
        assertEquals("smooth", streams.first().queryParameter("quality"))
        compose.onNode(hasTestTag("quality-smooth") and selected).assertExists()
        assertTrue("the original was loaded on a phone that chose Smooth", raws.isEmpty())

        // Original goes back to the file itself.
        compose.onNode(hasTestTag("quality-original")).performClick()
        until { raws.isNotEmpty() }
        assertEquals("original", PrefsStore(ApplicationProvider.getApplicationContext()).get(VIDEO_QUALITY_KEY))
    }

    private fun noFfmpeg(mobile: Boolean) {
        transcodable = false
        probeRelease.countDown()
        show(mobile)
        if (!mobile) {
            until { raws.isNotEmpty() }
            compose.onNode(hasTestTag("quality-smooth")).performClick()
        }
        until { probes.isNotEmpty() && bars() == 0 }
        until { raws.isNotEmpty() }
        assertTrue(streams.isEmpty())
    }

    @Test
    fun `a server that cannot make Smooth leaves the original with no choice on a tablet`() = noFfmpeg(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a server that cannot make Smooth leaves the original with no choice on a phone`() = noFfmpeg(mobile = true)

    private fun sound(mobile: Boolean) {
        show(mobile, "song.mp3")
        until { raws.isNotEmpty() }
        assertEquals(0, bars())
        assertTrue(probes.isEmpty())
    }

    @Test
    fun `a sound file has no choice on a tablet`() = sound(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a sound file has no choice on a phone`() = sound(mobile = true)
}
