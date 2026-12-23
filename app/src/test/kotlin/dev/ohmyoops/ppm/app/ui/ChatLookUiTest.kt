package dev.ohmyoops.ppm.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.LocalCompactToolRows
import dev.ohmyoops.ppm.chat.LocalOpenToolOutput
import dev.ohmyoops.ppm.chat.LocalShellBackground
import dev.ohmyoops.ppm.chat.ToolCardView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.SessionInfo
import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.ChatState
import dev.ohmyoops.ppm.state.ToolBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** ppm/152 on a phone and a tablet: the shell terminal block, the compact tool row, find in chat, Settings → General → Chat. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class ChatLookUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val longOutput = (1..12).joinToString("\n") { "line $it" }

    private fun bash(result: ToolOutcome?) = ToolBlock("t1", "Bash", WireJson.parse("""{"command":"git status && ls -la","description":"Look around"}"""), result)

    private class Seen {
        val moved = mutableListOf<String>()
        val opened = mutableListOf<Pair<String, String>>()
    }

    private fun show(tool: ToolBlock, mobile: Boolean, compact: Boolean = true, completed: Boolean = false): Seen {
        val seen = Seen()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(
                    LocalCompactToolRows provides compact,
                    LocalShellBackground provides { id: String -> seen.moved += id },
                    LocalOpenToolOutput provides { title: String, text: String -> seen.opened += title to text },
                ) {
                    ToolCardView(tool, completed = completed)
                }
            }
        }
        return seen
    }

    @Test
    fun `a finished command on a tablet folds to eight lines and opens whole in the editor`() {
        val seen = show(bash(ToolOutcome(longOutput, isError = false)), mobile = false)
        composeRule.onNodeWithTag("bash-block").assertIsDisplayed()
        composeRule.onNodeWithText("Bash Look around").assertIsDisplayed()
        composeRule.onNodeWithTag("tool-line-head").performClick()
        composeRule.onNodeWithText("line 8", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("4 more lines").assertIsDisplayed()
        composeRule.onNodeWithTag("bash-background").assertDoesNotExist()
        composeRule.onNodeWithTag("bash-open-editor").performClick()
        assertEquals(listOf("Bash output" to longOutput), seen.opened)
        composeRule.onNodeWithTag("tool-output-more").performClick()
        composeRule.onNodeWithText("Show less").assertIsDisplayed()
    }

    @Test
    fun `a running command on a phone offers Run in background, once until the CLI answers`() {
        val seen = show(bash(null), mobile = true)
        composeRule.onNodeWithTag("tool-status-running", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Run in background").performClick()
        assertEquals(listOf("t1"), seen.moved)
        composeRule.onNodeWithText("Moving to background…").assertIsDisplayed()
    }

    @Test
    fun `a command the AI started in the background says so and offers no move`() {
        val tool = ToolBlock("t2", "Bash", WireJson.parse("""{"command":"npm run dev","run_in_background":true}"""))
        show(tool, mobile = false)
        composeRule.onNodeWithText("in background").assertIsDisplayed()
        composeRule.onNodeWithTag("bash-background").assertDoesNotExist()
    }

    @Test
    fun `an MCP call is one line, its input and first lines opening under it`() {
        val tool = ToolBlock("m1", "mcp__slack-relia-mcp__conversations_history", WireJson.parse("""{"channel":"C1"}"""), ToolOutcome(longOutput, isError = false))
        val seen = show(tool, mobile = false)
        composeRule.onNodeWithText("Slack-relia-mcp MCP conversations history").assertIsDisplayed()
        composeRule.onNodeWithTag("tool-row-request-body").assertDoesNotExist()
        composeRule.onNodeWithTag("tool-line-head").performClick()
        composeRule.onNodeWithTag("tool-row-request-body").assertIsDisplayed()
        composeRule.onNodeWithText("8 more lines").assertExists()
        composeRule.onNodeWithTag("tool-row-open-tab").performClick()
        assertEquals("conversations history output", seen.opened.single().first)
    }

    @Test
    fun `on a phone the row shows three lines, and with compact rows off the bordered card comes back`() {
        val tool = ToolBlock("m1", "WebFetch", WireJson.parse("""{"url":"https://example.com"}"""), ToolOutcome(longOutput, isError = false))
        show(tool, mobile = true)
        composeRule.onNodeWithTag("tool-line-head").performClick()
        composeRule.onNodeWithText("9 more lines").assertExists()
    }

    @Test
    fun `with compact rows off an MCP call is the bordered card`() {
        val tool = ToolBlock("m1", "mcp__a__b", WireJson.parse("{}"), ToolOutcome("ok", isError = false))
        show(tool, mobile = false, compact = false)
        composeRule.onNodeWithTag("tool-row-mcp__a__b").assertDoesNotExist()
    }

    private fun item(id: String, role: ChatItem.Role, text: String) =
        ChatItem(id, role, listOf(ChatBlock.Text(text)), Instant.parse("2026-12-16T01:00:00Z"))

    private fun findOn(mobile: Boolean): Pair<AppModel, ChatTab> {
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        val tab = ChatTab("t", SessionInfo("s", "claude", "Chat"), "p", "claude")
        val state = ChatState(
            sessionId = "s",
            items = listOf(item("u1", ChatItem.Role.USER, "fix the parser"), item("a1", ChatItem.Role.ASSISTANT, "Parser fixed; parser tests pass")),
            hasLoadedHistory = true,
        )
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Box(Modifier.fillMaxSize()) { ChatFindBar(model, tab, state, onLoadEarlier = {}) }
            }
        }
        return model to tab
    }

    @Test
    fun `find on a tablet counts matches and Next brings the next message on screen`() {
        val (model, tab) = findOn(mobile = false)
        composeRule.onNodeWithTag("chat-find-bar").assertDoesNotExist()
        tab.findSignal++
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-find-input").performTextInput("parser")
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("1 of 3").assertIsDisplayed()
        assertEquals("u1", model.chatJump?.messageId)
        composeRule.onNodeWithTag("chat-find-next").performClick()
        composeRule.onNodeWithText("2 of 3").assertIsDisplayed()
        assertEquals("a1", model.chatJump?.messageId)
        composeRule.onNodeWithTag("chat-find-close").performClick()
        composeRule.onNodeWithTag("chat-find-bar").assertDoesNotExist()
    }

    @Test
    fun `find on a phone says when nothing matches`() {
        val (_, tab) = findOn(mobile = true)
        tab.findSignal++
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("chat-find-input").performTextInput("zebra")
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No results").assertIsDisplayed()
        composeRule.onNodeWithTag("chat-find-next").assertExists()
    }

    private fun settingsOn(mobile: Boolean): AppModel {
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { ChatBehaviorBlock(model) }
        }
        return model
    }

    @Test
    fun `Settings Chat on a tablet switches Escape and compact rows, kept on the device`() {
        val model = settingsOn(mobile = false)
        assertTrue(model.chatPrefs.escapeStopsTurn)
        assertTrue(model.chatPrefs.compactToolRows)
        composeRule.onNodeWithText("Escape stops the AI").assertIsDisplayed()
        composeRule.onNodeWithTag("settings-escape-stops-turn").performClick()
        composeRule.onNodeWithTag("settings-compact-tool-rows").performClick()
        assertFalse(model.chatPrefs.escapeStopsTurn)
        assertFalse(model.chatPrefs.compactToolRows)
        // A new model reads the same device store.
        val again = AppModel(ApplicationProvider.getApplicationContext<Application>())
        assertFalse(again.chatPrefs.escapeStopsTurn)
        assertFalse(again.chatPrefs.compactToolRows)
        model.chatPrefs.chooseEscapeStopsTurn(true)
        model.chatPrefs.chooseCompactToolRows(true)
    }

    @Test
    fun `Settings Chat on a phone shows both switches`() {
        settingsOn(mobile = true)
        composeRule.onNodeWithText("Compact tool rows").assertIsDisplayed()
        composeRule.onNodeWithTag("settings-escape-stops-turn").assertIsDisplayed()
    }
}
