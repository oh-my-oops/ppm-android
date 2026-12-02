package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.AgentSessionOpener
import dev.ohmyoops.ppm.chat.ChatSessionOpener
import dev.ohmyoops.ppm.chat.ChatSessionTarget
import dev.ohmyoops.ppm.chat.LocalAgentSessionOpener
import dev.ohmyoops.ppm.chat.LocalChatSessionOpener
import dev.ohmyoops.ppm.chat.ToolCardView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ASSISTANT_PROJECT_NAME
import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.AgentSessionIdentity
import dev.ohmyoops.ppm.state.ToolBlock
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val TABLET = "w1280dp-h900dp-xhdpi"
private const val PHONE = "w411dp-h891dp-xxhdpi"

/**
 * The PPM Assistant's `card_lookup` in its chat (b83f179dd): the card it looked up, how the user
 * answered it and Open chat for the chat it came from; the list of latest answers; never a raw tool
 * name. On a tablet and on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class CardLookupToolCardUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val opened = mutableListOf<ChatSessionTarget>()

    private fun tool(id: String, name: String, input: String, output: String?, isError: Boolean = false) =
        ToolBlock(toolUseId = id, name = name, input = WireJson.parse(input), result = output?.let { ToolOutcome(it, isError) })

    private fun show(mobile: Boolean, body: @Composable () -> Unit) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(
                    LocalChatSessionOpener provides ChatSessionOpener { opened += it },
                    LocalAgentSessionOpener provides AgentSessionOpener(AgentSessionIdentity(ASSISTANT_PROJECT_NAME, "claude", "assistant-1")) { _, _ -> },
                ) { body() }
            }
        }
        composeRule.waitForIdle()
    }

    private fun has(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun readsAsWords(mobile: Boolean) {
        val one = """{"card":{"id":"ad8f1fb8-1111","project":"nxsys","status":"answered","title":"Which release plan?",
            "chat":"0b6e3c2a-1d2f","answer":{"what":"choice","label":"Ship tonight"}}}"""
        val list = """{"answered":[{"id":"a","title":"Post it?","answer":{"what":"ok"}}]}"""
        show(mobile) {
            androidx.compose.foundation.layout.Column {
                ToolCardView(tool("t1", "mcp__ppm-assistant__card_lookup", """{"card":"ad8f1fb8"}""", one), completed = true)
                ToolCardView(
                    tool("t2", "ppm_assistant:card_lookup", """{"server":"ppm_assistant","tool":"card_lookup","arguments":{}}""", list),
                    completed = true,
                )
                ToolCardView(tool("t3", "mcp__ppm-assistant__card_lookup", """{"card":"ffff0000"}""", "No card has an id starting with ffff0000.", isError = true), completed = true)
            }
        }
        assertEquals(true, has("Looked up card"))
        assertEquals(true, has("“Which release plan?” · chose “Ship tonight”"))
        assertEquals(true, has("Listed answered cards"))
        assertEquals(true, has("latest: “Post it?” · OK"))
        assertEquals(true, has("1 card"))
        assertEquals(true, has("Look up card"))
        assertEquals(false, has("mcp__"))
        assertEquals(false, has("ppm_assistant:"))
        assertEquals(false, has("undefined"))
        // Only the looked-up card names a chat; it opens in the card's own project, not the Assistant's.
        assertEquals(1, composeRule.onAllNodesWithTag("ppm-tool-open-chat", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("ppm-tool-open-chat", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals("nxsys", opened.single().projectName)
        assertEquals("0b6e3c2a-1d2f", opened.single().sessionId)
    }

    @Test
    fun `tablet - card_lookup reads as words and opens the card's chat`() = readsAsWords(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - card_lookup reads as words and opens the card's chat`() = readsAsWords(mobile = true)
}
