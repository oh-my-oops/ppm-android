package dev.ohmyoops.ppm.app.ui.assistant

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.CardVoiceMic
import dev.ohmyoops.ppm.chat.CardVoiceTarget
import dev.ohmyoops.ppm.chat.LocalCardVoice
import dev.ohmyoops.ppm.chat.rememberCardVoice
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.CARD_MIC_DRAFT_REASON
import dev.ohmyoops.ppm.protocol.CARD_MIC_LABEL
import dev.ohmyoops.ppm.protocol.VoiceSettingsView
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
import org.junit.Assert.assertFalse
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

/**
 * A card's voice recorder (`useCardVoiceReply`) over the chat composer's voice flow, against a
 * stand-in PPM: the recording is handed over as the recorder would, uploaded and transcribed, and
 * becomes the reply the card's route takes (transcript + path + the upload route's receipt).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AssistantCardVoiceTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private lateinit var model: AppModel
    private val requests = mutableListOf<String>()
    private val transcribeBodies = mutableListOf<String>()
    private val path = "/home/u/.ppm/uploads/voice-20261126T120000.wav"

    /** The receipt the upload route gives; null as for a server that gives none. */
    @Volatile private var receipt: String? = "rcpt-1"

    /** "Read the transcript before sending" as the transcription route answers it. */
    @Volatile private var serverReview = false

    private val target = CardVoiceTarget("p", "manager-1", "claude")
    private val wav = ByteArray(44) { 0 }

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val at = request.url.encodedPath
                synchronized(requests) { requests += "${request.method} $at" }
                val body = when {
                    at.endsWith("/chat/upload") -> {
                        val r = receipt?.let { ""","voiceReceipt":"$it"""" }.orEmpty()
                        """{"ok":true,"data":[{"name":"voice.wav","path":"$path","type":"audio/wav","size":44$r}]}"""
                    }
                    at == "/api/speech/voice-message" -> {
                        synchronized(transcribeBodies) { transcribeBodies += request.body?.utf8().orEmpty() }
                        """{"ok":true,"data":{"raw":"mở bê pê em","text":"Mở PPM","cleaned":true,"transcribeMs":10,"cleanupMs":5,"reviewBeforeSend":$serverReview,"cleanupSkipped":false}}"""
                    }
                    else -> """{"ok":true,"data":{}}"""
                }
                return MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "secret")
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun settings(review: Boolean) =
        model.voiceMessages.changed(VoiceSettingsView(enabled = true, reviewBeforeSend = review, whisperReady = true), "p")

    private fun card(): CardVoiceMessage = CardVoiceMessage(target, model.voiceMessageHost).also { it.attach(model.api!!, scope) }

    // Real requests to the stand-in server: 5 s timed out once in a full parallel suite (11-26).
    private fun waitFor(what: String, condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "timed out waiting for $what" }
            Thread.sleep(10)
        }
    }

    private fun deletes() = synchronized(requests) { requests.filter { it.startsWith("DELETE") } }

    @Test
    fun `a recording becomes the reply with its receipt, transcribed for the manager chat, and sending keeps the upload`() {
        settings(review = false)
        val card = card()
        assertTrue(card.enabled)
        assertFalse(card.hasDraft)
        assertNull(card.ready)

        card.message.recorded(wav, 4)
        assertTrue(card.hasDraft)
        waitFor("the reply") { card.ready != null }
        val ready = card.ready!!
        assertEquals(path, ready.path)
        assertEquals("rcpt-1", ready.receipt)
        assertEquals("Mở PPM", ready.shown)
        assertEquals("mở bê pê em", ready.raw)
        assertEquals(4.0, ready.durationSec, 0.0)
        // Review off and tidied: the card may send it at once.
        assertTrue(card.autoSend)

        // The tidy-up read the card's manager chat, as the web's hook asks it to.
        val sent = transcribeBodies.single()
        assertTrue(sent.contains("manager-1"))
        assertTrue(sent.contains("claude"))

        card.sent()
        assertFalse(card.hasDraft)
        assertNull(card.ready)
        card.close()
        Thread.sleep(50)
        assertEquals(emptyList<String>(), deletes())
    }

    @Test
    fun `with review on nothing goes by itself, and a field that goes unsent deletes its recording`() {
        settings(review = true)
        serverReview = true
        val card = card()
        card.message.recorded(wav, 2)
        waitFor("the reply") { card.ready != null }
        // The transcript waits to be read: the card's Send is the user's.
        assertFalse(card.autoSend)
        card.close()
        waitFor("the delete") { deletes().isNotEmpty() }
        assertTrue(deletes().single().endsWith("/uploads/voice-20261126T120000.wav"))
    }

    @Test
    fun `without the upload route's receipt the recording is no reply, and removing it deletes it`() {
        receipt = null
        settings(review = false)
        val card = card()
        card.message.recorded(wav, 2)
        waitFor("the transcript") { card.message.voicePart() != null }
        assertNull(card.ready)
        card.remove()
        assertFalse(card.hasDraft)
        waitFor("the delete") { deletes().isNotEmpty() }
    }

    @Test
    fun `voice messages off leave the card without a mic`() {
        model.voiceMessages.changed(VoiceSettingsView(enabled = false, reviewBeforeSend = true, whisperReady = true), "p")
        assertFalse(card().enabled)
    }

    private fun micOnly(mobile: Boolean) {
        settings(review = true)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalCardVoice provides AppCardVoice(model)) {
                    val voice = rememberCardVoice(target)
                    Column {
                        CardVoiceMic(voice, typed = "")
                        voice?.Area(onSubmit = {})
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(CARD_MIC_LABEL).assertExists()
        composeRule.onNodeWithTag("card-voice-area").assertDoesNotExist()
    }

    @Test
    fun `on a phone the app gives every card field a mic`() = micOnly(mobile = true)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `on a tablet the app gives every card field a mic`() = micOnly(mobile = false)

    @Test
    fun `a recording shows its transcript under the field and blocks a second one`() {
        settings(review = true)
        lateinit var voice: CardVoiceMessage
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                CompositionLocalProvider(LocalCardVoice provides AppCardVoice(model)) {
                    val recorder = rememberCardVoice(target)
                    if (recorder is CardVoiceMessage) voice = recorder
                    Column {
                        CardVoiceMic(recorder, typed = "")
                        recorder?.Area(onSubmit = {})
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.runOnIdle { voice.message.recorded(wav, 3) }
        // The app's scope resumes on the main looper, which Robolectric runs only when asked.
        val until = System.currentTimeMillis() + 5_000
        while (voice.ready == null) {
            check(System.currentTimeMillis() < until) { "timed out waiting for the reply" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("card-voice-area").assertExists()
        composeRule.onNodeWithTag("voice-chip", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("voice-transcript").assertExists()
        composeRule.onNodeWithContentDescription(CARD_MIC_DRAFT_REASON).assertExists()
        composeRule.runOnIdle { voice.remove() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("card-voice-area").assertDoesNotExist()
        composeRule.onNodeWithContentDescription(CARD_MIC_LABEL).assertExists()
    }
}
