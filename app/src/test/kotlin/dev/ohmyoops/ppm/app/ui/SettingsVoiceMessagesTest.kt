package dev.ohmyoops.ppm.app.ui

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ProjectInfo
import dev.ohmyoops.ppm.protocol.SpeechStatus
import dev.ohmyoops.ppm.protocol.WireJson
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Settings → Voice Input with voice messages (`voice-message-settings.tsx`,
 * `voice-self-learning-settings.tsx`, `whisper-gpu-settings.tsx`, `whisper-test-panel.tsx`,
 * `voice-settings-section.tsx`), against a fake PPM, on a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
class SettingsVoiceMessagesTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private lateinit var model: AppModel
    private val requests = CopyOnWriteArrayList<Pair<String, String>>()

    /** What each route answers; a missing one is a 404. */
    private val routes = HashMap<String, String>()

    private val today = Instant.now().toString()

    private val view = """
        {"enabled":true,"reviewBeforeSend":true,"transcriptFix":{"composer":"hints","telegram":"haiku"},
         "selfLearning":true,"learnAutoVocabulary":true,"learnFromCleanup":true,"learnFromChat":true,"weeklySummary":true,
         "vietnameseFixes":true,"words":["PPM"],"projectWords":["Whisper"],
         "projectLearned":[{"word":"Slack","from":"scale","at":"$today","source":"cleanup","hits":3}],
         "projectBlocked":[{"word":"BPM","from":"pi pi em","at":"2026-11-20T00:00:00Z"}],
         "projectLearning":[{"from":"gít","to":"git","hits":2,"at":"$today","source":"cleanup","chats":0}],
         "whisperPrompt":[{"word":"PPM","source":"typed"},{"word":"Slack","source":"learned"},{"word":"NX-12","source":"picked"}],
         "whisperPromptMaxChars":600,"whisperReady":true}
    """.trimIndent()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                requests += "${request.method} ${request.target}" to (request.body?.utf8().orEmpty())
                val body = routes["${request.method} $path"] ?: return MockResponse.Builder().code(404).body("""{"ok":false,"error":"Not found"}""").build()
                return MockResponse.Builder().addHeader("Content-Type", "application/json").body("""{"ok":true,"data":$body}""").build()
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "secret")
        model.projects = listOf(ProjectInfo("ppm", "/home/u/ppm"), ProjectInfo("site", "/home/u/site"))
        model.selectedProject = "site"
    }

    @After
    fun tearDown() = server.close()

    private fun puts() = requests.filter { it.first.startsWith("PUT /api/speech/voice-settings") }.map { it.second }

    private fun show(mobile: Boolean, onEnabled: (Boolean) -> Unit = {}) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    VoiceMessageSettings(model, onEnabled)
                }
            }
        }
    }

    @Test
    fun `on a tablet the pane reads the open project's settings and saves each change with it`() {
        routes["GET /api/speech/voice-settings"] = view
        routes["PUT /api/speech/voice-settings"] = view.replace("\"reviewBeforeSend\":true", "\"reviewBeforeSend\":false")
        var enabled: Boolean? = null
        show(mobile = false) { enabled = it }
        waitFor { composeRule.onAllNodesWithTagExists("voice-message-settings") }
        assertTrue(requests.toString(), requests.any { it.first == "GET /api/speech/voice-settings?project=site" })
        assertEquals(true, enabled)

        composeRule.onNodeWithText("Read the transcript before it is sent").assertExists()
        composeRule.onNodeWithTag("voice-transcript-fix").assertExists()
        composeRule.onNodeWithContentDescription("Telegram: Tidy with Claude Haiku (selected)").assertExists()
        // Haiku is in use on Telegram, so the Vietnamese fix is offered.
        composeRule.onNodeWithText("Fix Vietnamese words by context").assertExists()
        composeRule.onNodeWithText("2:00").assertExists()
        composeRule.onNodeWithText("WORDS · ALL PROJECTS").assertExists()

        composeRule.onNodeWithText("Read the transcript before it is sent").performClick()
        waitFor { puts().isNotEmpty() }
        val sent = WireJson.parse(puts().single()).toString()
        assertTrue(sent, sent.contains("\"project\":\"site\"") && sent.contains("\"reviewBeforeSend\":false"))
        // The answer replaces the pane's state and every composer's.
        waitFor { model.voiceMessages.view("site")?.reviewBeforeSend == false }

        // A word for the project goes to its list, never to every project's.
        composeRule.onNodeWithContentDescription("Add a word for site…").performScrollTo().performTextInput("NX-12")
        // The second Add is the project list's; the first is every project's.
        composeRule.onAllNodes(androidx.compose.ui.test.hasText("Add") and androidx.compose.ui.test.hasClickAction())[1].performClick()
        waitFor { puts().size == 2 }
        val added = WireJson.parse(puts()[1]).toString()
        assertTrue(added, added.contains("\"projectWords\":[\"Whisper\",\"NX-12\"]") && !added.contains("\"words\""))
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun `on a phone self-learning shows what Whisper hears first and undoes a learned word`() {
        routes["GET /api/speech/voice-settings"] = view
        routes["PUT /api/speech/voice-settings"] = view
        show(mobile = true)
        waitFor { composeRule.onAllNodesWithTagExists("voice-learned-list") }
        composeRule.onNodeWithText("Learn your words by itself").assertExists()
        composeRule.onNodeWithTag("voice-prompt-preview").assertExists()
        composeRule.onNodeWithText("${3 + 2 + 5 + 2 + 5} / 600 characters").assertExists()
        composeRule.onNodeWithText("This week · 1").assertExists()
        composeRule.onNodeWithText("clean-up · 3×").assertExists()

        composeRule.onNodeWithContentDescription("Undo learned word Slack").performScrollTo().performClick()
        waitFor { puts().isNotEmpty() }
        val sent = WireJson.parse(puts().single()).toString()
        assertTrue(sent, sent.contains("\"removeLearned\":[\"Slack\"]"))

        composeRule.onNodeWithText("Undone · 1").performScrollTo().performClick()
        composeRule.onNodeWithText("undone · never again").assertExists()
        composeRule.onNodeWithText("Learning · 1").performClick()
        composeRule.onNodeWithContentDescription("Don't learn git").assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun `a PPM without the voice-message routes shows nothing of them on a phone`() {
        var enabled: Boolean? = null
        show(mobile = true) { enabled = it }
        waitFor { requests.isNotEmpty() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("voice-message-settings").assertDoesNotExist()
        assertNull(enabled)
    }

    private fun speechStatus(gpu: String) = """
        {"installable":true,"version":"1.8.2","ready":true,"binary":{"path":"/x","source":"bundled"},
         "model":{"id":"turbo","label":"Large v3 Turbo","note":"Best","bytes":1600000000},
         "models":[{"id":"turbo","label":"Large v3 Turbo","note":"Best","bytes":1600000000}],
         "cpuBuildBytes":4000000,"gpu":$gpu}
    """.trimIndent()

    private val onGpu = """{"cudaBuild":{"bytes":180000000,"unpackedBytes":600000000},"nvidia":{"name":"RTX 4070"},"installedBuild":"cuda",
        "backend":"cuda","device":"NVIDIA GeForce RTX 4070","probing":false,"useGpu":true}"""

    @Test
    fun `on a tablet the GPU panel switches the GPU, and Try it compares the sample with the CPU`() {
        routes["POST /api/speech/gpu"] = speechStatus(onGpu.replace("\"useGpu\":true", "\"useGpu\":false"))
        routes["POST /api/speech/test"] = """{"text":"And so my fellow Americans","ms":840,"ranOn":"gpu","backend":"cuda","fellBack":false,"model":"Large v3 Turbo","device":"RTX 4070"}"""
        val status = SpeechStatus.from(WireJson.parse(speechStatus(onGpu)))!!
        var next: SpeechStatus? = null
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column {
                    WhisperGpuPanel(model, status) { next = it }
                    WhisperTestPanel(model, status) { byteArrayOf(1, 2, 3) }
                }
            }
        }
        composeRule.onNodeWithText("Runs on the GPU — NVIDIA GeForce RTX 4070 (CUDA).").assertExists()
        composeRule.onNodeWithText("Use GPU").performClick()
        waitFor { next != null }
        assertEquals(false, next!!.gpu!!.useGpu)
        assertEquals("""{"useGpu":false}""", requests.last { it.first.startsWith("POST /api/speech/gpu") }.second)

        composeRule.onNodeWithText("Use the sample (11 s, English)").performClick()
        waitFor { composeRule.onAllNodesWithTagExists("whisper-test-result") }
        assertEquals("POST /api/speech/test?lang=en&device=default", requests.last().first)
        composeRule.onNodeWithText("And so my fellow Americans").assertExists()
        composeRule.onNodeWithText("0.84 s · GPU — RTX 4070 (CUDA) · Large v3 Turbo").assertExists()

        routes["POST /api/speech/test"] = """{"text":"And so my fellow Americans","ms":5376,"ranOn":"cpu","backend":"none","fellBack":false,"model":"Large v3 Turbo"}"""
        composeRule.onNodeWithText("Compare with the CPU").performClick()
        waitFor { composeRule.onAllNodesWithTagExists("whisper-test-compare") }
        assertEquals("POST /api/speech/test?lang=en&device=cpu", requests.last().first)
        composeRule.onNodeWithText("Same audio on the CPU: 5.4 s — 6.4× faster on the GPU").assertExists()
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun `on a phone the CPU build offers the GPU one, and installing sends the build`() {
        val cpuBuild = """{"cudaBuild":{"bytes":180000000,"unpackedBytes":600000000},"nvidia":{"name":"RTX 4070"},"installedBuild":"cpu",
            "backend":"none","probing":false,"useGpu":true}"""
        routes["GET /api/speech/status"] = speechStatus(cpuBuild)
        routes["POST /api/speech/install"] = "{}"
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) { VoiceSection(model) }
            }
        }
        waitFor { composeRule.onAllNodesWithTagExists("whisper-build-choice") }
        // No voice-message routes here: the dictation engine choice stays.
        composeRule.onNodeWithText("Speech to text").assertExists()
        composeRule.onNodeWithText("This host has RTX 4070. Choose the GPU build below to transcribe in under a second.").assertExists()
        composeRule.onNodeWithText("Installed").assertExists()
        composeRule.onNodeWithText("GPU (NVIDIA)").performScrollTo().performClick()
        composeRule.onNodeWithText("Switch to the GPU build").performScrollTo().performClick()
        waitFor { requests.any { it.first == "POST /api/speech/install" } }
        assertEquals("""{"model":"turbo","build":"cuda"}""", requests.first { it.first == "POST /api/speech/install" }.second)
    }

    @Test
    fun `on a tablet voice messages on hide the dictation engine choice`() {
        routes["GET /api/speech/voice-settings"] = view
        routes["GET /api/speech/status"] = speechStatus(onGpu)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) { VoiceSection(model) }
            }
        }
        waitFor { composeRule.onAllNodesWithTagExists("voice-message-settings") }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Speech to text").assertDoesNotExist()
        composeRule.onNodeWithTag("whisper-gpu").assertExists()
    }

    /** `waitUntil`, running the main looper each time: [AppModel.scope] resumes there, which the test's clock does not run for it. */
    private fun waitFor(condition: () -> Boolean) = composeRule.waitUntil(5_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        condition()
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTagExists(tag: String): Boolean =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
}
