package dev.ohmyoops.ppm.app.ui.assistant

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.CardVoiceRecorder
import dev.ohmyoops.ppm.chat.CardVoiceRecorders
import dev.ohmyoops.ppm.chat.CardVoiceTarget
import dev.ohmyoops.ppm.chat.LocalCardVoice
import dev.ohmyoops.ppm.chat.MirroredQuestionForm
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.CARD_MIC_LABEL
import dev.ohmyoops.ppm.protocol.CARD_MIC_TYPED_REASON
import dev.ohmyoops.ppm.protocol.HeldVoice
import dev.ohmyoops.ppm.protocol.Question
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

private const val PHONE = "w400dp-h860dp-xxhdpi"
private const val TABLET = "w1280dp-h900dp-xhdpi"

/** A card answered by voice (`a2c621f85`): the card side, against a recorder that stands in for the voice flow. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class AssistantCardVoiceUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private val bodies = CopyOnWriteArrayList<String>()
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** The voice flow as a card sees it, driven by the test. */
    private class FakeRecorder : CardVoiceRecorder {
        override var enabled by mutableStateOf(true)
        override var recording by mutableStateOf(false)
        override var hasDraft by mutableStateOf(false)
        override var ready by mutableStateOf<HeldVoice?>(null)
        override var autoSend by mutableStateOf(false)
        var sentCalls = 0
        var removed = 0
        val targets = mutableListOf<CardVoiceTarget>()

        override fun toggle() {
            recording = !recording
        }

        override fun remove() {
            removed++
            hasDraft = false
            ready = null
        }

        override fun sent() {
            sentCalls++
            hasDraft = false
            ready = null
        }

        @Composable
        override fun Area(onSubmit: () -> Unit) {
            BasicText(if (recording) "Recording…" else "Transcript", Modifier.testTag("fake-voice-area"))
        }

        fun finish(held: HeldVoice, auto: Boolean) {
            recording = false
            hasDraft = true
            autoSend = auto
            ready = held
        }
    }

    private val held = HeldVoice("/up/voice-1.webm", 4.0, "r1", "ship it by voice")

    private fun card(id: String) =
        """{"id":"$id","kind":"needs_decision","projectName":"web","sessionId":"m1","title":"Title $id","body":"Body of $id",
            |"payload":{},"status":"open","okOffered":true,"createdAt":1000,"updatedAt":1000}""".trimMargin()

    private fun start(open: List<String>): Pair<AppModel, AssistantStore> {
        val answered = card("d1").replace("\"open\"", "\"answered\"")
        val routes = mapOf(
            "GET /api/assistant/cards/open" to """{"cards":[${open.joinToString(",")}]}""",
            "GET /api/assistant/cards" to """{"cards":[${open.joinToString(",")}]}""",
            "GET /api/assistant/waiting" to """{"total":${open.size},"byProject":{"web":${open.size}}}""",
            "GET /api/assistant/managers" to """{"managers":[{"projectName":"web","projectPath":"/w","sessionId":"m1","providerId":"claude","phase":"idle","waiting":${open.size}}]}""",
            "GET /api/assistant/main-session" to """{"main":null}""",
            "GET /api/assistant/telegram" to """{"enabled":true,"running":true,"quietWhileInPpm":true,"chats":[]}""",
            "GET /api/assistant/settings" to """{"settings":{"default_provider":"claude"}}""",
            "POST /api/assistant/cards/d1/reply" to """{"card":$answered,"to":"manager"}""",
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val line = request.method + " " + request.target
                asked += line
                request.body?.utf8()?.let(bodies::add)
                val key = routes.keys.filter { line.startsWith(it) }.maxByOrNull { it.length }
                return key?.let { MockResponse.Builder().addHeader("Connection", "close").body("""{"ok":true,"data":${routes[it]}}""").build() }
                    ?: MockResponse.Builder().code(404).addHeader("Connection", "close").build()
            }
        }
        server.start()
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        val api = ApiClient(server.url("/"), java.util.UUID.randomUUID().toString())
        model.api = api
        val store = AssistantStore(api, storeScope)
        store.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (store.view.value.let { it.open == null || it.managers == null || it.telegram == null || it.cards == null } && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        model.assistant.use(store, emptyList())
        return model to store
    }

    @After
    fun stop() {
        storeScope.cancel()
        server.close()
    }

    private fun recorders(fake: FakeRecorder) = object : CardVoiceRecorders {
        @Composable
        override fun rememberFor(target: CardVoiceTarget): CardVoiceRecorder {
            fake.targets += target
            return fake
        }
    }

    /** Waits for [condition], letting the paused main looper run compositions and effects meanwhile. */
    private fun settle(condition: () -> Boolean) = composeRule.waitUntil(5_000) {
        composeRule.waitForIdle()
        condition()
    }

    private fun micState(tag: String, state: String) =
        composeRule.onNodeWithTag(tag).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))

    private fun checkReplyBar(mobile: Boolean) {
        val (model, _) = start(listOf(card("d1")))
        val fake = FakeRecorder()
        var closed = false
        val target = AssistantCard.from(WireJson.parse(card("d1")))!!
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalCardVoice provides recorders(fake)) { CardReplyBar(model, target) { closed = true } }
            }
        }
        assertEquals(CardVoiceTarget("web", "m1", "claude"), fake.targets.last())
        micState("assistant-reply-mic", "ready")
        composeRule.onNodeWithContentDescription(CARD_MIC_LABEL).assertIsDisplayed()
        // A reply is typed or spoken, never both.
        composeRule.onNodeWithTag("assistant-reply-input").performTextInput("typed")
        micState("assistant-reply-mic", "blocked")
        composeRule.onNodeWithContentDescription(CARD_MIC_TYPED_REASON).performClick()
        assertTrue(!fake.recording)
        composeRule.onNodeWithTag("assistant-reply-input").performTextClearance()
        composeRule.onNodeWithTag("assistant-reply-mic").performClick()
        composeRule.onNode(hasText("Recording…")).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("assistant-reply-input")).fetchSemanticsNodes().size)
        // Review off: the tidied transcript sends the reply by itself, as a voice message.
        composeRule.runOnIdle { fake.finish(held, auto = true) }
        settle { asked.any { it.startsWith("POST /api/assistant/cards/d1/reply") } }
        val body = WireJson.parse(bodies.last { it.contains("\"voice\"") }) as kotlinx.serialization.json.JsonObject
        assertEquals(WireJson.parse("""{"path":"/up/voice-1.webm","durationSec":4.0,"receipt":"r1"}"""), body["voice"])
        assertEquals("\"ship it by voice\"", body["text"].toString())
        assertTrue("images" !in body)
        settle { closed }
        assertEquals(1, fake.sentCalls)
    }

    @Test
    fun `the reply bar on a tablet answers by voice`() = checkReplyBar(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `the reply bar on a phone answers by voice`() = checkReplyBar(mobile = true)

    @Test
    fun `with no recorder the reply bar has no mic`() {
        val (model, _) = start(listOf(card("d1")))
        val target = AssistantCard.from(WireJson.parse(card("d1")))!!
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { CardReplyBar(model, target) {} }
        }
        composeRule.onNodeWithTag("assistant-reply-input").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("assistant-reply-mic")).fetchSemanticsNodes().size)
    }

    private fun checkDecisionOther(mobile: Boolean) {
        val (model, store) = start(listOf(card("d1"), card("d2")))
        val fake = FakeRecorder()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalCardVoice provides recorders(fake)) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { DecisionSetView(model, store) }
                }
            }
        }
        composeRule.onNode(hasText("2 decisions waiting")).performClick()
        composeRule.onNodeWithTag("assistant-decision-tab-d1").performClick()
        composeRule.onNodeWithTag("assistant-decision-mic").performScrollTo()
        micState("assistant-decision-mic", "ready")
        // Review on: the transcript lands in the field to be read, and the reply holds the recording.
        composeRule.runOnIdle { fake.finish(held, auto = false) }
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag("card-held-voice")).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("assistant-decision-other").assertTextEquals("ship it by voice")
        val pick = store.view.value.decisions.picks["d1"]?.answer as dev.ohmyoops.ppm.state.assistant.DecisionAnswer.Reply
        assertEquals(held, pick.voice)
        assertEquals(1, fake.sentCalls)
        assertTrue(asked.none { it.startsWith("POST /api/assistant/cards/d1/reply") })
        // The × keeps the words and drops the recording.
        composeRule.onNodeWithContentDescription("Send as typed words, without the recording").performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag("card-held-voice")).fetchSemanticsNodes().isEmpty() }
        val typed = store.view.value.decisions.picks["d1"]?.answer as dev.ohmyoops.ppm.state.assistant.DecisionAnswer.Reply
        assertEquals("ship it by voice", typed.text)
        assertEquals(null, typed.voice)
    }

    @Test
    fun `the decision set's Other on a tablet takes a spoken answer`() = checkDecisionOther(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `the decision set's Other on a phone takes a spoken answer`() = checkDecisionOther(mobile = true)

    private fun checkQuestionOther(mobile: Boolean) {
        val fake = FakeRecorder()
        val answers = mutableListOf<Map<String, List<String>>>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalCardVoice provides recorders(fake)) {
                    MirroredQuestionForm(
                        listOf(Question("Which name?", "Name", listOf(Question.Option("A", null), Question.Option("B", null)), false, id = "q1")),
                        freeText = listOf(true),
                        onSubmit = { answers += it },
                        onSkip = {},
                        voice = CardVoiceTarget("web", "m1"),
                    )
                }
            }
        }
        micState("question-voice-mic", "ready")
        // Review off: the words answer the question at once, and the recording is deleted.
        composeRule.runOnIdle { fake.finish(held.copy(shown = "Call it Nova"), auto = true) }
        settle { answers.isNotEmpty() }
        assertEquals(mapOf("q1" to listOf("Call it Nova")), answers.single())
        assertEquals(1, fake.removed)
    }

    @Test
    fun `a mirrored question's Other on a tablet takes a spoken answer`() = checkQuestionOther(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a mirrored question's Other on a phone takes a spoken answer`() = checkQuestionOther(mobile = true)
}
