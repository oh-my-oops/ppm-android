package dev.ohmyoops.ppm.app.ui.assistant

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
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
import kotlinx.coroutines.test.StandardTestDispatcher
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val PHONE = "w400dp-h860dp-xxhdpi"
private const val TABLET = "w1280dp-h900dp-xhdpi"

/**
 * A report card's file full screen (web 29b736adb `card-file-viewer.tsx`, 5f345b46d Original / Smooth):
 * the name and which copy is on screen, Download and Close, the video in the app's player asking for the
 * copy this device chose (a phone starts on Smooth, a tablet on Original), the choice remembered, a
 * Smooth still being made shown as such, and a file the server no longer keeps said inline. Phone and
 * tablet. The player is the real ExoPlayer, so effects run on a standard dispatcher (`FileMediaTranscodeTest`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class CardFileViewerUiTest {
    private val compose = createComposeRule(StandardTestDispatcher())

    @get:Rule
    val rules: RuleChain = withComposeActivity(compose)

    private val server = MockWebServer()
    private lateinit var model: AppModel
    private val asked = CopyOnWriteArrayList<String>()
    /** Holds the video's bytes until the test is over, so the player waits rather than fails. */
    private val release = CountDownLatch(1)
    private val id = "0123456789abcdef0123456789abcdef"
    @Volatile private var info: MockResponse = json(200, "{}")
    @Volatile private var bytes: MockResponse = MockResponse.Builder().code(404).build()

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun file(kind: String, name: String, mime: String, size: Long = 87031808) =
        """{"id":"$id","name":"$name","size":$size,"kind":"$kind","mime":"$mime","sha256":"s"}"""

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request.method + " " + request.target
                val path = request.url.encodedPath
                return when {
                    path.endsWith("/info") -> info
                    path == "/api/card-files/$id" -> {
                        if (bytes.code == 404) { release.await(20, TimeUnit.SECONDS); MockResponse.Builder().code(503).build() } else bytes
                    }
                    else -> json(404, """{"ok":false,"error":"Not found"}""")
                }
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "secret")
    }

    @After
    fun tearDown() {
        release.countDown()
        server.close()
    }

    private var closed = false

    private fun show(mobile: Boolean) {
        compose.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CardFileViewer(model, model.api!!, id, onClose = { closed = true })
            }
        }
    }

    private fun has(text: String, substring: Boolean = false) =
        compose.onAllNodes(hasText(text, substring = substring), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(text: String, substring: Boolean = false) = compose.waitUntil(10_000) { compose.waitForIdle(); has(text, substring) }

    private fun videoRequests() = asked.filter { it.startsWith("GET /api/card-files/$id") && !it.contains("/info") }

    private val selected = SemanticsMatcher.expectValue(SemanticsProperties.Selected, true)

    private fun video(smooth: String) {
        info = json(200, """{"ok":true,"data":{"file":${file("video", "walkthrough.mp4", "video/mp4")},"createdAt":1,"smooth":"$smooth"}}""")
    }

    @Test
    fun `a tablet starts on Original and Smooth switches the copy, remembered on this device`() {
        video("ready")
        show(mobile = false)
        waitFor("walkthrough.mp4")
        assertTrue(has("83.0 MB · original, as the manager attached it"))
        compose.onNode(hasTestTag("quality-original") and selected).assertExists()
        compose.onNode(hasText("Download"), useUnmergedTree = true).assertIsDisplayed()
        compose.waitUntil(10_000) { videoRequests().isNotEmpty() }
        assertFalse(videoRequests().first().contains("variant=smooth"))
        // Never the token in the address: the player sends it as a header.
        assertTrue(videoRequests().none { it.contains("token") })

        compose.onNode(hasTestTag("quality-smooth")).performClick()
        waitFor("Smooth copy, about 4 Mbit/s")
        compose.onNode(hasTestTag("quality-smooth") and selected).assertExists()
        compose.waitUntil(10_000) { videoRequests().any { it.contains("variant=smooth") } }
        assertEquals("smooth", PrefsStore(ApplicationProvider.getApplicationContext()).get(VIDEO_QUALITY_KEY))
    }

    @Config(qualifiers = PHONE)
    @Test
    fun `a phone starts on Smooth, Download is its icon, and Close closes`() {
        video("ready")
        show(mobile = true)
        waitFor("Smooth copy, about 4 Mbit/s")
        compose.onNode(hasTestTag("quality-smooth") and selected).assertExists()
        compose.waitUntil(10_000) { videoRequests().isNotEmpty() }
        assertTrue(videoRequests().first().contains("variant=smooth"))
        assertFalse(has("Download"))
        compose.onNode(hasContentDescription("Download walkthrough.mp4") and hasTestTag("card-file-viewer-download")).assertExists()
        compose.onNode(hasTestTag("card-file-viewer-close")).performClick()
        assertTrue(closed)
    }

    private fun pending(mobile: Boolean) {
        video("pending")
        show(mobile)
        waitFor("walkthrough.mp4")
        // Until the smooth copy exists the original plays, whatever this device chose, and Smooth cannot be pressed.
        assertTrue(has("83.0 MB · original, as the manager attached it"))
        compose.onNode(hasContentDescription("The smooth copy is being prepared"), useUnmergedTree = true).assertExists()
        compose.waitUntil(10_000) { videoRequests().isNotEmpty() }
        assertFalse(videoRequests().first().contains("variant=smooth"))
    }

    @Test
    fun `a smooth copy being made shows as such on a tablet`() = pending(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a smooth copy being made shows as such on a phone`() = pending(mobile = true)

    private fun noSmooth(mobile: Boolean) {
        video("none")
        show(mobile)
        waitFor("walkthrough.mp4")
        assertTrue(compose.onAllNodes(hasTestTag("quality-toggle")).fetchSemanticsNodes().isEmpty())
        assertTrue(has("83.0 MB · original, as the manager attached it"))
    }

    @Test
    fun `a video with no smooth copy (or an older server) has no choice on a tablet`() = noSmooth(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a video with no smooth copy (or an older server) has no choice on a phone`() = noSmooth(mobile = true)

    private fun gone(mobile: Boolean) {
        info = json(404, """{"ok":false,"error":"This file is no longer kept (files stay 30 days)"}""")
        show(mobile)
        waitFor("This file is no longer kept (files stay 30 days)")
        assertTrue(has("Loading…"))
    }

    @Test
    fun `a file the server no longer keeps is said in the viewer on a tablet`() = gone(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a file the server no longer keeps is said in the viewer on a phone`() = gone(mobile = true)

    private fun other(mobile: Boolean) {
        info = json(200, """{"ok":true,"data":{"file":${file("other", "logs.zip", "application/octet-stream", 90)}}}""")
        show(mobile)
        waitFor("This file has no preview in the browser.")
        assertTrue(has("Use Download to save it."))
        assertTrue(has("90 B · original, as the manager attached it"))
    }

    @Test
    fun `a file with no preview offers Download on a tablet`() = other(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a file with no preview offers Download on a phone`() = other(mobile = true)

    /** Real pixels (as `FileBinaryViewsTest`): the legacy shadows encode and decode no picture. */
    private fun picture(mobile: Boolean) {
        val png = ByteArrayOutputStream().also { out ->
            Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.RED) }.compress(Bitmap.CompressFormat.PNG, 100, out)
        }.toByteArray()
        bytes = MockResponse.Builder().addHeader("Content-Type", "image/png").body(Buffer().write(png)).build()
        info = json(200, """{"ok":true,"data":{"file":${file("image", "before.png", "image/png", png.size.toLong())}}}""")
        show(mobile)
        compose.waitUntil(10_000) { compose.waitForIdle(); compose.onAllNodes(hasContentDescription("Zoom in")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasTestTag("card-file-image")).assertExists()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test
    fun `a picture opens in the zoomable view on a tablet`() = picture(mobile = false)

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = PHONE)
    @Test
    fun `a picture opens in the zoomable view on a phone`() = picture(mobile = true)
}
