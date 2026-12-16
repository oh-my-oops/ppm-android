package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.VoiceReplies
import dev.ohmyoops.ppm.app.ui.files.installBlankFileIcons
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.chat.LocalAnswerListen
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.AnswerListen
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.ChatState
import dev.ohmyoops.ppm.state.ListenPlayback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** Listen and Pause under an answer, on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class PhoneAnswerListenUiTest : AnswerListenUiTest(mobile = true)

/** The same on a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class TabletAnswerListenUiTest : AnswerListenUiTest(mobile = false)

abstract class AnswerListenUiTest(private val mobile: Boolean) {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Before
    fun setUp() {
        installBlankFileIcons()
    }

    private val at = Instant.parse("2026-12-16T08:00:00Z")
    private val items = listOf(
        ChatItem("u1", ChatItem.Role.USER, listOf(ChatBlock.Text("Kiểm tra giúp em")), at),
        ChatItem("a1", ChatItem.Role.ASSISTANT, listOf(ChatBlock.Text("Dạ, em đã xem.")), at),
        ChatItem("a2", ChatItem.Role.ASSISTANT, listOf(ChatBlock.Text("Mọi thứ ổn.")), at),
    )

    private class FakeListen : AnswerListen {
        override val playback = MutableStateFlow(ListenPlayback())
        val pressed = mutableListOf<String>()
        var pauses = 0
        override fun idOf(text: String) = "s|$text"
        override fun press(text: String) {
            pressed += text
            playback.update { if (it.playing == idOf(text)) ListenPlayback() else ListenPlayback(playing = idOf(text), pausable = true) }
        }
        override fun pause() {
            pauses++
            playback.update { it.copy(paused = true) }
        }
        override fun resume() = playback.update { it.copy(paused = false) }
    }

    private fun show(listen: AnswerListen?) {
        val state = ChatState(sessionId = "s", providerId = "claude", items = items)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalAnswerListen provides listen) {
                    ChatTranscriptView(state, onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {})
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun listen_readsTheWholeTurnThenStopsAndPauses() {
        val fake = FakeListen()
        show(fake)
        composeRule.onNodeWithText("Listen").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("Dạ, em đã xem.\n\nMọi thứ ổn."), fake.pressed)
        composeRule.onNodeWithText("Stop").assertExists()
        composeRule.onNodeWithText("Pause").performClick()
        composeRule.waitForIdle()
        assertEquals(1, fake.pauses)
        composeRule.onNodeWithText("Resume").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Pause").assertExists()
        composeRule.onNodeWithText("Stop").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Listen").assertExists()
        composeRule.onNodeWithText("Pause").assertDoesNotExist()
    }

    @Test
    fun preparing_showsWhileTheHostReadsIt() {
        val fake = FakeListen()
        fake.playback.value = ListenPlayback(making = setOf("s|Dạ, em đã xem.\n\nMọi thứ ổn."))
        show(fake)
        composeRule.onNodeWithText("Preparing…").assertExists()
    }

    @Test
    fun nothingToReadWith_noButton() {
        show(null)
        composeRule.onNodeWithText("Listen").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Listen").assertDoesNotExist()
    }

    @Test
    fun lastAnswerText_isTheTurnAsCopyTakesIt() {
        assertEquals("Dạ, em đã xem.\n\nMọi thứ ổn.", VoiceReplies.lastAnswerText(items))
        assertEquals("", VoiceReplies.lastAnswerText(items.take(1)))
    }
}
