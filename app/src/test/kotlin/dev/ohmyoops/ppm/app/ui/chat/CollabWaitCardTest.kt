package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.AgentSessionOpener
import dev.ohmyoops.ppm.chat.CollabWaitStopper
import dev.ohmyoops.ppm.chat.LocalAgentSessionOpener
import dev.ohmyoops.ppm.chat.LocalCollabWaitStopper
import dev.ohmyoops.ppm.chat.ToolCardView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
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

/**
 * A session tool card's wait (b91916a28, `session-collab-tool-card.tsx`): Stop waiting while it
 * waits, a hand-off as "sent · awaiting reply", and who ended a wait, on a tablet and a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xxhdpi")
class CollabWaitCardTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private data class Stop(val project: String, val sessionId: String, val target: String?)

    private fun tool(name: String, input: String, output: String? = null) =
        ToolBlock(toolUseId = "c1", name = name, input = WireJson.parse(input), result = output?.let { ToolOutcome(it, false) })

    private fun show(mobile: Boolean, block: ToolBlock, stopper: CollabWaitStopper? = null) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(
                    LocalAgentSessionOpener provides AgentSessionOpener(AgentSessionIdentity("ppm", "claude", "this-session-1")) { _, _ -> },
                    LocalCollabWaitStopper provides stopper,
                ) { ToolCardView(block, completed = false) }
            }
        }
        composeRule.waitForIdle()
    }

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun checkStop(mobile: Boolean) {
        val stops = mutableListOf<Stop>()
        var answer = 0
        show(mobile, tool("mcp__ppm-sessions__send_to_session", """{"session_id":"s-2","message":"Ping","wait":true}""")) { p, s, t ->
            stops += Stop(p, s, t)
            answer
        }
        composeRule.onNodeWithText("Waiting for its reply. A message to this chat also ends the wait.").assertExists()
        val height = with(composeRule.density) { composeRule.onNodeWithTag("collab-stop-waiting").fetchSemanticsNode().size.height.toDp() }
        assertEquals(if (mobile) 44.dp else 28.dp, height)
        composeRule.onNodeWithTag("collab-stop-waiting").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(Stop("ppm", "this-session-1", "s-2")), stops)
        // Nothing ended: the call is still behind a card.
        composeRule.onNodeWithText("Nothing to stop yet: the call is still waiting for a card to be answered.").assertExists()
        answer = 1
        composeRule.onNodeWithTag("collab-stop-waiting").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Waiting for its reply. A message to this chat also ends the wait.").assertExists()
    }

    @Test
    fun `tablet - a waiting message offers Stop waiting on the call's own target`() = checkStop(mobile = false)

    @Test
    fun `phone - a waiting message offers a 44 dp Stop waiting`() = checkStop(mobile = true)

    @Test
    fun `a waiting create stops every wait of the chat, and with no stopper there is no button`() {
        val stops = mutableListOf<Stop>()
        show(false, tool("mcp__ppm-sessions__create_session", """{"title":"T","task":"t","wait":true}""")) { p, s, t -> stops += Stop(p, s, t); 1 }
        composeRule.onNodeWithTag("collab-stop-waiting").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(Stop("ppm", "this-session-1", null)), stops)
    }

    @Test
    fun `no stopper - the waiting line has no button`() {
        show(true, tool("mcp__ppm-sessions__send_to_session", """{"session_id":"s-2","message":"Ping","wait":true}"""))
        composeRule.onNodeWithTag("collab-waiting", useUnmergedTree = true).assertExists()
        assertEquals(0, count("collab-stop-waiting"))
    }

    private val handOff = """{"sessionId":"s-2","title":"Other","delivered":"queued"}"""

    @Test
    fun `tablet - a hand-off reads sent, awaiting reply, in the header`() {
        show(false, tool("mcp__ppm-sessions__send_to_session", """{"session_id":"s-2","message":"Ping"}""", handOff))
        composeRule.onNodeWithText("sent · awaiting reply").assertExists()
        assertEquals(0, composeRule.onAllNodesWithText("Sent · awaiting reply. Its answer comes in as a message.").fetchSemanticsNodes().size)
    }

    @Test
    fun `phone - a hand-off says it in a line under the header`() {
        show(true, tool("mcp__ppm-sessions__send_to_session", """{"session_id":"s-2","message":"Ping"}""", handOff))
        composeRule.onNodeWithText("Sent · awaiting reply. Its answer comes in as a message.").assertExists()
        assertEquals(0, composeRule.onAllNodesWithText("sent · awaiting reply").fetchSemanticsNodes().size)
    }

    private val interrupted = """{"sessionId":"s-2","title":"Other","delivered":"inserted","reply":{"replied":false,"reason":"interrupted","by":{"kind":"user","stopped":true},"note":""}}"""

    @Test
    fun `tablet - a wait the user stopped says so`() {
        show(false, tool("mcp__ppm-sessions__send_to_session", """{"session_id":"s-2","message":"Ping","wait":true}""", interrupted))
        composeRule.onNodeWithText("stopped waiting").assertExists()
        composeRule.onNodeWithText("You stopped waiting, so this chat went on.", substring = true).assertExists()
        assertEquals(0, count("collab-stop-waiting"))
    }

    @Test
    fun `phone - a wait the user stopped says so without the header label`() {
        show(true, tool("mcp__ppm-sessions__send_to_session", """{"session_id":"s-2","message":"Ping","wait":true}""", interrupted))
        composeRule.onNodeWithText("You stopped waiting, so this chat went on.", substring = true).assertExists()
        assertEquals(0, composeRule.onAllNodesWithText("stopped waiting").fetchSemanticsNodes().size)
    }
}
