package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.AssistantBlocks
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.chat.LocalChatViewMode
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.SessionPhase
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.ChatState
import dev.ohmyoops.ppm.state.ChatViewMode
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** ppm/299: the AI's reasoning is one line of its work (`thinking-line.tsx`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class ThinkingLineUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val thought = "First I read the parser.\n\n## The guard is **missing** in `read()`"

    private val long = "A long thought about the parser and its guards. ".repeat(10).trim()

    private fun show(text: String, live: Boolean = false, mobile: Boolean = true, mode: ChatViewMode = ChatViewMode.NORMAL) {
        composeRule.mainClock.autoAdvance = !live
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalChatViewMode provides mode) {
                    AssistantBlocks(listOf(ChatBlock.Thinking(text)), live = live, actions = null)
                }
            }
        }
        if (live) composeRule.mainClock.advanceTimeBy(500)
    }

    @Test
    fun `while it runs the line carries the newest line, plain, and stays closed`() {
        show(thought, live = true)
        composeRule.onNodeWithText("Thinking The guard is missing in read()").assertIsDisplayed()
        composeRule.onNodeWithTag("tool-status-running", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("thinking-body", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `once done it says its size and opens on a tap`() {
        show(long)
        composeRule.onNodeWithText("Thinking").assertIsDisplayed()
        composeRule.onNodeWithText("${Math.round(long.length / 4.0)} tokens", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("tool-status-done", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("thinking-body", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("tool-line-head").assertHeightIsAtLeast(44.dp).performClick()
        composeRule.onNodeWithTag("thinking-body", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `the Thinking view opens it on a tablet, and it still closes on a tap`() {
        show(long, mobile = false, mode = ChatViewMode.THINKING)
        composeRule.onNodeWithTag("thinking-body", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("tool-line-head").performClick()
        composeRule.onNodeWithTag("thinking-body", useUnmergedTree = true).assertDoesNotExist()
    }

    private var chat by mutableStateOf(ChatState(sessionId = "s", hasLoadedHistory = true))

    private fun thinking(text: String) =
        ChatState(sessionId = "s", hasLoadedHistory = true, live = listOf(ChatBlock.Thinking(text)), phase = SessionPhase.THINKING)

    private fun transcript(mode: ChatViewMode) {
        composeRule.mainClock.autoAdvance = false
        chat = thinking("Read")
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                CompositionLocalProvider(LocalChatViewMode provides mode) {
                    Box(Modifier.fillMaxSize()) { ChatTranscriptView(chat, onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {}) }
                }
            }
        }
        step()
    }

    private fun step() = composeRule.mainClock.advanceTimeBy(500)

    private fun tapLine() {
        composeRule.onNodeWithTag("tool-line-head").performClick()
        step()
    }

    private fun assertOpen(open: Boolean) {
        val body = composeRule.onNodeWithTag("thinking-body", useUnmergedTree = true)
        if (open) body.assertExists() else body.assertDoesNotExist()
    }

    private val grown = listOf("Read the parser", "Read the parser, then its guard. ".repeat(4).trim())

    @Test
    fun `a line opened while its thought is still short stays open as it grows and ends`() {
        transcript(ChatViewMode.NORMAL)
        assertOpen(false)
        tapLine()
        assertOpen(true)
        for (text in grown) {
            chat = thinking(text)
            step()
            assertOpen(true)
        }
        val done = ChatItem("a1", ChatItem.Role.ASSISTANT, listOf(ChatBlock.Thinking(grown.last())), Instant.parse("2026-12-24T01:00:00Z"))
        chat = ChatState(sessionId = "s", hasLoadedHistory = true, items = listOf(done))
        step()
        assertOpen(true)
    }

    @Test
    fun `a line closed in the Thinking view stays closed as its thought grows`() {
        transcript(ChatViewMode.THINKING)
        assertOpen(true)
        tapLine()
        assertOpen(false)
        for (text in grown) {
            chat = thinking(text)
            step()
            assertOpen(false)
        }
    }
}
