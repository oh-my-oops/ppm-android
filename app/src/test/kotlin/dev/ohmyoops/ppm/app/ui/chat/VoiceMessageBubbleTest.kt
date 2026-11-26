package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatMessageView
import dev.ohmyoops.ppm.chat.LocalOpensVoiceAnswer
import dev.ohmyoops.ppm.chat.opensVoiceAnswer
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ChatVoiceHints
import dev.ohmyoops.ppm.protocol.VoiceMessage
import dev.ohmyoops.ppm.protocol.VoicePart
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * A voice message in the transcript (`message-voice-part.tsx`, `voice-understood-line.tsx`): the
 * typed text, then a player and the transcript; the hints never shown; and the answer's
 * "Hiểu là" line drawn as "AI hiểu" when it opens the answer to a voice message.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class VoiceMessageBubbleTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val at = Instant.parse("2026-11-26T10:15:00Z")
    private val stored = "/home/u/.ppm/uploads/voice-20261126T101500.wav"
    private val hints = "${ChatVoiceHints.BLOCK_START}Hints (JSON): {\"version\":1,\"misheard\":[{\"heard\":\"pi pi em\",\"meant\":\"PPM\"}],\"close\":[]}${ChatVoiceHints.BLOCK_END}"

    private fun user(text: String) = ChatItem("u1", ChatItem.Role.USER, listOf(ChatBlock.Text(text)), at)
    private fun answer(text: String) = ChatItem("a1", ChatItem.Role.ASSISTANT, listOf(ChatBlock.Text(text)), at)

    private fun voiceMessage(transcript: String = "mở pi pi em rồi chạy test") =
        "Look at this first\n" + VoiceMessage.encode(VoicePart(stored, 42, transcript)) + hints

    private fun bubble(mobile: Boolean, text: String) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                ChatMessageView(user(text), actions = null)
            }
        }
    }

    @Test
    fun `on a phone the bubble shows the typed text, a player and the transcript, never the marker or the hints`() {
        bubble(mobile = true, voiceMessage())
        composeRule.onNodeWithText("Look at this first", substring = true).assertExists()
        composeRule.onNodeWithTag("voice-part", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithContentDescription("Play voice message", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("0:42", substring = true, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("mở pi pi em rồi chạy test", substring = true, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("[Voice message", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Transcribed automatically", substring = true, useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("ppm-voice-hints", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `on a tablet the bubble draws the same voice part`() {
        bubble(mobile = false, voiceMessage())
        composeRule.onNodeWithTag("voice-part", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithContentDescription("Play voice message", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("mở pi pi em rồi chạy test", substring = true, useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a marker naming a file PPM did not store stays text, with no player`() {
        bubble(mobile = true, VoiceMessage.encode(VoicePart("/etc/passwd", 3, "hello")))
        composeRule.onNodeWithTag("voice-part", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Play voice message", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `an answer that opens on a voice message draws its Hiểu là line as AI hiểu`() {
        val items = listOf(user(voiceMessage()), answer("Hiểu là: pi pi em → PPM\nĐã chạy test."))
        assertTrue(opensVoiceAnswer(1) { items.getOrNull(it) })
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                CompositionLocalProvider(LocalOpensVoiceAnswer provides true) {
                    ChatMessageView(items[1], actions = null)
                }
            }
        }
        composeRule.onNodeWithTag("voice-understood", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("AI hiểu:", substring = true, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Đã chạy test.", substring = true, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Hiểu là", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `on a tablet an answer that does not open on a voice message keeps its line as text`() {
        val items = listOf(user("plain text"), answer("Hiểu là: a → b\nok"))
        assertFalse(opensVoiceAnswer(1) { items.getOrNull(it) })
        // An earlier answer in the run already said something: the line is the AI's own words.
        val run = listOf(user(voiceMessage()), answer("Đang xem."), answer("Hiểu là: a → b"))
        assertFalse(opensVoiceAnswer(2) { run.getOrNull(it) })
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                ChatMessageView(items[1], actions = null)
            }
        }
        composeRule.onNodeWithTag("voice-understood", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Hiểu là", substring = true, useUnmergedTree = true).assertExists()
    }
}
