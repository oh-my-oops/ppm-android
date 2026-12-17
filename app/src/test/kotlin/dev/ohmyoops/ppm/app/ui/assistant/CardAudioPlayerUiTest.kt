package dev.ohmyoops.ppm.app.ui.assistant

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.cardFiles
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.media.CARD_AUDIO_FAILURE_LINE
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
import java.util.concurrent.CopyOnWriteArrayList

private const val PHONE = "w400dp-h1600dp-xxhdpi"
private const val TABLET = "w1280dp-h1600dp-xhdpi"

/**
 * Audio files on a report card (ppm/187, `tests/web/card-files.test.tsx`): plays in place on the
 * card from `/api/card-files/<id>` with header auth (never `?token=` in the URL), shows play/pause
 * and progress without autoplaying, keeps Open and Download, shows no player for non-audio files,
 * and opens full screen in [CardFileViewer]. Tested on phone and tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class CardAudioPlayerUiTest {
    private val compose = createComposeRule(StandardTestDispatcher())

    @get:Rule
    val rules: RuleChain = withComposeActivity(compose)

    private val server = MockWebServer()
    private lateinit var model: AppModel
    private val seenRequests = CopyOnWriteArrayList<Pair<String, String?>>()
    private val audioId = "0123456789abcdef0123456789abcdef"
    private val otherId = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
    private val token = "secret-audio-token"
    @Volatile private var audioStatus = 200
    @Volatile private var infoJson: String = ""

    private fun toneBytes(): ByteArray = javaClass.getResourceAsStream("/media/tone-4s.mp3")!!.use { it.readBytes() }

    private fun json(code: Int, body: String) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    @Before
    fun setUp() {
        val bytes = toneBytes()
        infoJson = """{"ok":true,"data":{"file":{"id":"$audioId","name":"take-3.mp3","size":${bytes.size},"kind":"audio","mime":"audio/mpeg","sha256":"a1"},"createdAt":1,"smooth":"none"}}"""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                seenRequests += (request.method + " " + request.target) to request.headers["Authorization"]
                val path = request.url.encodedPath
                return when {
                    path == "/api/card-files/$audioId/info" -> json(200, infoJson)
                    path == "/api/card-files/$audioId" -> {
                        if (audioStatus != 200) {
                            MockResponse.Builder().code(audioStatus).build()
                        } else {
                            MockResponse.Builder().code(200)
                                .addHeader("Content-Type", "audio/mpeg")
                                .addHeader("Accept-Ranges", "bytes")
                                .body(Buffer().write(bytes))
                                .build()
                        }
                    }
                    else -> json(404, """{"ok":false,"error":"Not found"}""")
                }
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), token)
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun parse(json: String) = AssistantCard.from(WireJson.parse(json))!!

    private fun showCard(mobile: Boolean, filesPayload: String) {
        val card = parse(ScriptedAssistantServer.card("a1", "done", payload = filesPayload))
        compose.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AssistantCardView(model, card)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun hasTextNode(text: String, substring: Boolean = false) =
        compose.onAllNodes(hasText(text, substring = substring), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun countTag(tag: String) =
        compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun audioRequests() = seenRequests.filter { it.first.startsWith("GET /api/card-files/$audioId") && !it.first.contains("/info") }

    private fun playsInPlace(mobile: Boolean) {
        val payload = """{"files":[{"id":"$audioId","name":"take-3.mp3","size":1200000,"kind":"audio","mime":"audio/mpeg","sha256":"a1"}]}"""
        showCard(mobile, payload)

        compose.onNode(hasTestTag("card-file-audio-player"), useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        assertEquals(1, countTag("card-file-audio"))
        assertEquals(1, countTag("card-file-audio-player"))
        assertEquals(0, countTag("card-file-thumbnail"))
        assertTrue(hasTextNode("take-3.mp3"))
        assertTrue(hasTextNode("Open"))
        compose.onNode(hasContentDescription("Download take-3.mp3") and hasTestTag("card-file-download")).assertExists()
        assertEquals(if (mobile) 0 else 1, compose.onAllNodes(hasText("Download"), useUnmergedTree = true).fetchSemanticsNodes().size)

        // Fetches from `/api/card-files/<id>` with header auth and never leaks `?token=` in the URL.
        compose.waitUntil(15_000) { compose.waitForIdle(); audioRequests().isNotEmpty() }
        assertTrue(audioRequests().all { it.second == "Bearer $token" })
        assertTrue(audioRequests().none { it.first.contains("token") })

        // Metadata loads duration and seek bar; no autoplay (Play button shown, not Pause).
        compose.waitUntil(15_000) { compose.waitForIdle(); hasTextNode("0:00 / 0:04") }
        val seek = compose.onNode(hasTestTag("card-file-audio-seek"), useUnmergedTree = true).fetchSemanticsNode()
        assertEquals(4.0f, seek.config[SemanticsProperties.ProgressBarRangeInfo].range.endInclusive, 0.0001f)
        compose.onNode(hasContentDescription("Play take-3.mp3") and hasTestTag("card-file-audio-toggle"), useUnmergedTree = true).assertExists()

        // Play toggles to Pause, Pause toggles back to Play.
        compose.onNodeWithTag("card-file-audio-toggle", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("Pause take-3.mp3") and hasTestTag("card-file-audio-toggle"), useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("card-file-audio-toggle", useUnmergedTree = true).performClick()
        compose.waitForIdle()
        compose.onNode(hasContentDescription("Play take-3.mp3") and hasTestTag("card-file-audio-toggle"), useUnmergedTree = true).assertExists()

        // Open still opens the full-screen viewer on this file.
        compose.onNodeWithTag("card-file-open", useUnmergedTree = true).performClick()
        assertEquals(audioId, model.cardFiles.openId)
    }

    @Test
    fun `audio file plays in place with controls and no autoplay on a tablet`() = playsInPlace(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `audio file plays in place with controls and no autoplay on a phone`() = playsInPlace(mobile = true)

    private fun nonAudioHasNoPlayer(mobile: Boolean) {
        val payload = """{"files":[
            |{"id":"$otherId","name":"take-3.wav","size":1024,"kind":"other","mime":"application/octet-stream","sha256":"b1"}]}""".trimMargin()
        showCard(mobile, payload)
        assertTrue(hasTextNode("take-3.wav"))
        assertEquals(0, countTag("card-file-audio"))
        assertEquals(0, countTag("card-file-audio-player"))
        assertEquals(0, countTag("card-file-audio-toggle"))
    }

    @Test
    fun `non-audio file shows no player even with a wav extension on a tablet`() = nonAudioHasNoPlayer(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `non-audio file shows no player even with a wav extension on a phone`() = nonAudioHasNoPlayer(mobile = true)

    private fun errorShowsFallbackAndRetry(mobile: Boolean) {
        audioStatus = 404
        val payload = """{"files":[{"id":"$audioId","name":"take-3.mp3","size":1200000,"kind":"audio","mime":"audio/mpeg","sha256":"a1"}]}"""
        showCard(mobile, payload)
        compose.waitUntil(15_000) { compose.waitForIdle(); hasTextNode(CARD_AUDIO_FAILURE_LINE) }
        compose.onNodeWithTag("card-file-audio-retry", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `audio load failure shows inline fallback and retry on a tablet`() = errorShowsFallbackAndRetry(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `audio load failure shows inline fallback and retry on a phone`() = errorShowsFallbackAndRetry(mobile = true)

    private fun viewerPlaysAudio(mobile: Boolean) {
        compose.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CardFileViewer(model, model.api!!, audioId, onClose = {})
            }
        }
        compose.waitUntil(15_000) { compose.waitForIdle(); hasTextNode("take-3.mp3") }
        compose.onNodeWithTag("card-file-audio-viewer", useUnmergedTree = true).assertExists()
        assertTrue(compose.onAllNodes(hasTestTag("quality-toggle")).fetchSemanticsNodes().isEmpty())
        compose.waitUntil(15_000) { compose.waitForIdle(); hasTextNode("0:00 / 0:04") }
        // No autoplay in viewer either: Play button is shown, not Pause.
        assertFalse(compose.onAllNodes(hasContentDescription("Pause"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        compose.onNode(hasContentDescription("Play"), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `full-screen viewer plays audio card file with no autoplay on a tablet`() = viewerPlaysAudio(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `full-screen viewer plays audio card file with no autoplay on a phone`() = viewerPlaysAudio(mobile = true)
}
