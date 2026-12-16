package dev.ohmyoops.ppm.app.ui.files

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The gear opens a short list (YouTube's layout, as the web's `video-settings-menu.tsx`): Playback speed and Orientation
 * with their current values and a chevron, then Download; each setting has a page of its own, and Back (‹ or the
 * system's) leaves a page for the list and the list for the player. It replaced one tall "Playback settings" dialog that
 * also listed the keyboard shortcuts on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileMediaSettingsMenuTest {
    private val compose = createComposeRule(StandardTestDispatcher())

    @get:Rule
    val rules: RuleChain = withComposeActivity(compose)

    private val server = MockWebServer()
    private lateinit var model: AppModel

    @Before
    fun setUp() {
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "secret")
        // A transcode that stops leaves the controls on screen under its message (as in FileMediaControlsInsetTest).
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path.endsWith("/probe") -> json(200, """{"ok":true,"data":{"transcodable":true,"duration":60,"video":{"codec":"hevc"},"audio":{"codec":"aac"}}}""")
                    path.endsWith("/raw") -> json(503, """{"ok":false,"error":"Too many transcodes"}""")
                    path.endsWith("/transcode") && request.method == "GET" ->
                        MockResponse.Builder().code(200).addHeader("Content-Type", "video/mp4").body("this is not a video").build()
                    else -> json(200, """{"ok":true,"data":{"stopped":false}}""")
                }
            }
        }
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code)
        .addHeader("Content-Type", "application/json").body(body).build()

    private fun openPlayer(mobile: Boolean) {
        compose.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                FileMediaView(model, WorkspaceTab("editor:/tmp/clip.mkv", "editor", "clip.mkv", "app", buildJsonObject {
                    put("filePath", "/tmp/clip.mkv")
                    put("projectName", "app")
                }))
            }
        }
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            compose.onAllNodesWithText("Transcoding failed. ffmpeg may have stopped or the file is corrupt.").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun openMenu() {
        compose.onNodeWithContentDescription("Playback settings").performClick()
        compose.waitForIdle()
    }

    private fun systemBack() {
        compose.runOnUiThread { checkNotNull(ShadowDialog.getLatestDialog()).onBackPressed() }
        compose.waitForIdle()
    }

    private fun gone(tag: String) = compose.onAllNodes(androidx.compose.ui.test.hasTestTag(tag)).fetchSemanticsNodes().isEmpty()

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `the phone's list is short, shows each value, and has no keyboard shortcuts`() {
        openPlayer(mobile = true)
        openMenu()

        compose.onNodeWithTag("media-menu-sheet").assertExists()
        compose.onNodeWithTag("media-menu-speed").assertTextContains("Playback speed").assertTextContains("Normal")
        compose.onNodeWithTag("media-menu-orientation").assertTextContains("Orientation").assertTextContains("Normal")
        compose.onNodeWithTag("media-menu-download").assertTextContains("Download")
        // The bar has no room for a volume slider on a phone: the list keeps it.
        compose.onNodeWithTag("media-menu-volume").assertExists()
        assertTrue(compose.onAllNodesWithText("Keyboard shortcuts").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Space / K").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Picture in picture").fetchSemanticsNodes().isEmpty())
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun `a tablet gets a popup by the gear, its bar keeping the volume slider`() {
        openPlayer(mobile = false)
        openMenu()

        compose.onNodeWithTag("media-menu-popup").assertExists()
        assertTrue(gone("media-menu-sheet"))
        compose.onNodeWithTag("media-menu-speed").assertTextContains("Normal")
        compose.onNodeWithTag("media-menu-orientation").assertTextContains("Normal")
        assertTrue(gone("media-menu-volume"))
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `picking a speed ticks it, changes the rate and goes back to the list`() {
        openPlayer(mobile = true)
        openMenu()
        compose.onNodeWithTag("media-menu-speed").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("media-menu-page-speed").assertExists()
        compose.onNodeWithTag("media-speed-1").assertIsSelected()
        compose.onNodeWithTag("media-speed-2").assertIsNotSelected().performClick()
        compose.waitForIdle()

        assertTrue(gone("media-menu-page-speed"))
        compose.onNodeWithTag("media-menu-speed").assertTextContains("2x")
        compose.onNodeWithTag("media-menu-speed").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("media-speed-2").assertIsSelected()
        compose.onNodeWithTag("media-speed-1").assertIsNotSelected()
        // The gear says the rate is not normal, as the web's badge does.
        compose.onNodeWithTag("media-speed-badge", useUnmergedTree = true).assertTextContains("2x")
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp")
    fun `orientation tiles light up, the value follows them and Reset puts it back`() {
        openPlayer(mobile = false)
        openMenu()
        compose.onNodeWithTag("media-menu-orientation").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("media-menu-page-orientation").assertExists()
        compose.onNodeWithTag("media-orientation-value", useUnmergedTree = true).assertTextContains("Normal")
        compose.onNodeWithTag("media-orientation-reset").assertIsNotEnabled()

        compose.onNodeWithText("Rotate right").performClick()
        compose.onNodeWithText("Flip horizontal").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("media-orientation-value", useUnmergedTree = true).assertTextContains("90° · Mirrored")
        compose.onNodeWithTag("media-flip-horizontal").assertIsSelected()
        compose.onNodeWithTag("media-flip-vertical").assertIsNotSelected()

        compose.onNodeWithTag("media-orientation-reset").assertIsEnabled().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("media-orientation-value", useUnmergedTree = true).assertTextContains("Normal")
        compose.onNodeWithTag("media-flip-horizontal").assertIsNotSelected()
        compose.onNodeWithTag("media-orientation-reset").assertIsNotEnabled()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun `Back leaves a page for the list, and the list for the player`() {
        openPlayer(mobile = true)
        openMenu()

        compose.onNodeWithTag("media-menu-orientation").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        assertTrue(gone("media-menu-page-orientation"))
        compose.onNodeWithTag("media-menu-speed").assertExists()

        compose.onNodeWithTag("media-menu-speed").performClick()
        compose.waitForIdle()
        systemBack()
        assertTrue(gone("media-menu-page-speed"))
        compose.onNodeWithTag("media-menu-speed").assertExists()

        systemBack()
        assertTrue(gone("media-menu-speed"))
        assertTrue(gone("media-menu-sheet"))
        compose.onNodeWithContentDescription("Playback settings").assertExists()
    }
}
