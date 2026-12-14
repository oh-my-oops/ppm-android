package dev.ohmyoops.ppm.app.ui.files

import android.app.Application
import android.view.View
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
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

/**
 * On a phone with gesture navigation the player's control bar sat under the system's home-gesture strip: a horizontal drag
 * on the seek bar was taken by the system (the app got a cancel after the touch-down, so a drag ended where it began) and the
 * buttons were half under the home indicator. The bar has to end above the navigation bar's inset, as the Assistant's composer does.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileMediaControlsInsetTest {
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

    @Test
    fun `the control bar ends above the navigation bar, not under the home gesture strip`() {
        val navigationBarPx = 63
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            FileMediaView(model, WorkspaceTab("editor:/tmp/clip.mkv", "editor", "clip.mkv", "app", buildJsonObject {
                put("filePath", "/tmp/clip.mkv")
                put("projectName", "app")
            }))
        }
        compose.waitUntil(10_000) {
            compose.waitForIdle()
            compose.onAllNodesWithText("Transcoding failed. ffmpeg may have stopped or the file is corrupt.").fetchSemanticsNodes().isNotEmpty()
        }
        compose.runOnUiThread {
            val insets = WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navigationBarPx)).build()
            ViewCompat.dispatchApplyWindowInsets(host!!, insets)
        }
        compose.waitForIdle()

        val rootBottom = compose.onRoot().getBoundsInRoot().bottom
        val controlsBottom = compose.onNodeWithContentDescription("Playback settings").getBoundsInRoot().bottom
        val inset = with(compose.density) { navigationBarPx.toDp() }
        assertTrue("the controls end at $controlsBottom, inside the navigation bar's strip that starts at ${rootBottom - inset}",
            controlsBottom <= rootBottom - inset)
    }
}
