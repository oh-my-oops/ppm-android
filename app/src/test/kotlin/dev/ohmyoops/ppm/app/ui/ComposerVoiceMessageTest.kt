package dev.ohmyoops.ppm.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.app.ChatVoiceMessage
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.StoredVoiceDraft
import dev.ohmyoops.ppm.protocol.StoredVoiceTranscript
import dev.ohmyoops.ppm.protocol.VoiceSettingsView
import dev.ohmyoops.ppm.state.VoiceCompose.TranscriptStatus
import dev.ohmyoops.ppm.state.VoiceCompose.UploadStatus
import dev.ohmyoops.ppm.state.VoiceDraft
import dev.ohmyoops.ppm.state.VoiceSendDecision
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mockwebserver3.MockWebServer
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
import org.robolectric.annotation.Config

/**
 * The composer's voice message (`voice-transcript-block.tsx`, `voice-message-chip.tsx`,
 * `voice-whisper-missing-dialog.tsx`, the send gate of `message-input.tsx`), on a phone and a
 * tablet. Nothing records: a draft comes back from the chat's draft, as after a restart, or is
 * drawn from a state.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ComposerVoiceMessageTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private lateinit var model: AppModel
    private val toasts = mutableListOf<ErrorToastMessage>()
    private val path = "/home/u/.ppm/uploads/voice-20261126T101500.wav"

    @Before
    fun setUp() {
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "secret")
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    /** A box in project `p` with voice messages on, its voice restored from the chat's draft. */
    private fun tab(stored: StoredVoiceDraft, review: Boolean = true): ChatTab {
        model.voiceMessages.changed(VoiceSettingsView(enabled = true, reviewBeforeSend = review, whisperReady = true), "p")
        val tab = ChatTab("t1", session = null, project = "p", providerId = "claude")
        tab.voiceMessage.host = ChatVoiceMessage.Host(ApplicationProvider.getApplicationContext<Application>(), model.voiceMessages, { toasts += it }) {}
        tab.voiceMessage.attach(model.api!!, scope) {}
        tab.voiceMessage.restore(stored)
        return tab
    }

    private fun transcript(text: String) = StoredVoiceTranscript(text = text, shown = text, raw = "mở pi pi em", cleaned = true, transcribeMs = 2100.0, cleanupMs = 900.0)

    private fun box(tab: ChatTab, mobile: Boolean) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column {
                    VoiceMessageMicButton(tab.voiceMessage.micBlockedReason, mobile = mobile, enabled = true) {}
                    ComposerVoiceChip(tab)
                    ComposerVoiceTranscript(tab, enabled = true)
                }
            }
        }
    }

    @Test
    fun `on a phone a restored voice is ready to send, and emptying its transcript holds the message`() {
        val tab = tab(StoredVoiceDraft(path, 42, transcript("Mở PPM rồi chạy test")))
        box(tab, mobile = true)
        assertTrue(tab.voiceMessage.enabled)
        composeRule.onNodeWithTag("voice-chip", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("0:42", substring = true, useUnmergedTree = true).assertExists()
        // One voice per message: the mic says why it does nothing.
        composeRule.onNodeWithContentDescription(ChatVoiceMessage.MIC_BLOCKED).assertExists()
        composeRule.onNodeWithTag("voice-transcript-text").assertExists()
        composeRule.onNodeWithText("Mở PPM rồi chạy test").assertExists()
        assertEquals(VoiceSendDecision.SEND, tab.voiceMessage.decide())
        assertEquals("Mở PPM rồi chạy test", tab.voiceMessage.voicePart()?.transcript)
        assertEquals(path, tab.voiceMessage.voicePart()?.path)

        composeRule.onNodeWithTag("voice-transcript-text").performTextClearance()
        composeRule.onNodeWithTag("voice-blank").assertExists()
        composeRule.onNodeWithText("Write something or remove the voice.").assertExists()
        assertTrue(tab.voiceHolds)
        assertEquals(VoiceSendDecision.HOLD, tab.voiceMessage.decide())
        composeRule.runOnIdle { assertFalse(tab.voiceMessage.allowsSend()) }

        composeRule.onNodeWithTag("voice-transcript-text").performTextInput("Chạy test")
        composeRule.onNodeWithTag("voice-blank").assertDoesNotExist()
        assertFalse(tab.voiceHolds)
        assertEquals("Chạy test", tab.voiceMessage.voicePart()?.transcript)

        // The chat's draft keeps the edit, so it comes back as typed.
        assertEquals("Chạy test", tab.voiceMessage.stored()?.transcript?.text)

        composeRule.onNodeWithContentDescription("Remove voice message").performClick()
        composeRule.waitForIdle()
        assertNull(tab.voiceMessage.draft)
        composeRule.onNodeWithTag("voice-chip", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(ChatVoiceMessage.RECORD_LABEL).assertExists()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `on a tablet a voice restored with no transcript offers Transcribe again and refuses Send`() {
        val tab = tab(StoredVoiceDraft(path, 7))
        box(tab, mobile = false)
        composeRule.onNodeWithText("Transcribe again").assertExists()
        composeRule.onNodeWithText("Remove").assertExists()
        assertEquals(VoiceSendDecision.REFUSE, tab.voiceMessage.decide())
        composeRule.runOnIdle { assertFalse(tab.voiceMessage.allowsSend()) }
        assertEquals("The voice message cannot be sent yet", toasts.single().title)
        assertFalse(tab.pendingSend)
    }

    @Test
    fun `a message whose voice comes back as text says so`() {
        assertEquals("", ChatVoiceMessage.backNote("plain"))
        val content = "hi\n" + dev.ohmyoops.ppm.protocol.VoiceMessage.encode(dev.ohmyoops.ppm.protocol.VoicePart(path, 3, "xin chào"))
        assertEquals("; the voice message came back as its transcript, without the recording", ChatVoiceMessage.backNote(content))
    }

    private fun drawn(draft: VoiceDraft, mobile: Boolean, queued: Boolean = false, review: Boolean = true): MutableList<String> {
        val calls = mutableListOf<String>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                VoiceTranscriptBlock(
                    draft, reviewBeforeSend = review, queued = queued, enabled = true,
                    onTextChange = { calls += "text:$it" }, onRetry = { calls += "retry" }, onRemove = { calls += "remove" }, onSubmit = { calls += "submit" },
                )
            }
        }
        return calls
    }

    @Test
    fun `on a phone a queued voice still transcribing says it will go without being read`() {
        val draft = VoiceDraft("d1", 12, local = true, upload = UploadStatus.UPLOADING, transcript = VoiceDraft.Transcript(TranscriptStatus.PROCESSING, System.currentTimeMillis()))
        drawn(draft, mobile = true, queued = true)
        composeRule.onNodeWithText("Voice", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("voice-queued", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Sending when ready, without waiting to be read · press Send again to cancel", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("voice-transcript-text").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `on a tablet a failed transcript offers Retry and Remove, and a failed tidy-up keeps the raw text`() {
        val failed = VoiceDraft("d1", 12, local = true, upload = UploadStatus.DONE, uploadPath = path, transcript = VoiceDraft.Transcript(TranscriptStatus.ERROR, 0, error = "whisper exited 1"))
        val calls = drawn(failed, mobile = false)
        composeRule.onNodeWithText("Couldn't transcribe: whisper exited 1", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Retry", useUnmergedTree = true).performClick()
        composeRule.onNodeWithText("Remove", useUnmergedTree = true).performClick()
        assertEquals(listOf("retry", "remove"), calls)
    }

    @Test
    fun `on a phone a transcript the clean-up could not tidy says so, and a failed upload offers Retry`() {
        val draft = VoiceDraft(
            "d1", 12, local = true, upload = UploadStatus.ERROR,
            transcript = VoiceDraft.Transcript(TranscriptStatus.READY, 0, shown = "mở pi pi em", raw = "mở pi pi em", cleanupError = "Haiku timed out", transcribeMs = 2000.0),
        )
        drawn(draft, mobile = true)
        composeRule.onNodeWithText("Couldn't tidy up: Haiku timed out. This is the raw transcript.", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("The recording could not be uploaded, so it cannot be sent yet.", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("mở pi pi em").assertExists()
    }

    @Test
    fun `on a phone the Whisper dialog is a sheet whose button opens Settings after closing`() {
        val calls = mutableListOf<String>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                VoiceWhisperMissingDialog(mobile = true, onOpenSettings = { calls += "settings" }, onClose = { calls += "close" })
            }
        }
        composeRule.onNodeWithTag("whisper-missing", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Open Settings → Voice Input", useUnmergedTree = true).performClick()
        assertEquals(listOf("close", "settings"), calls)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `on a tablet the Whisper dialog's Not now only closes it`() {
        val calls = mutableListOf<String>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                VoiceWhisperMissingDialog(mobile = false, onOpenSettings = { calls += "settings" }, onClose = { calls += "close" })
            }
        }
        composeRule.onNodeWithTag("whisper-missing", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Not now", useUnmergedTree = true).performClick()
        assertEquals(listOf("close"), calls)
    }
}
