package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.AgentSessionOpener
import dev.ohmyoops.ppm.chat.CollabApprovalCard
import dev.ohmyoops.ppm.chat.LocalAgentSessionOpener
import dev.ohmyoops.ppm.chat.LocalPpmApprovals
import dev.ohmyoops.ppm.chat.PpmApprovals
import dev.ohmyoops.ppm.chat.ToolCardView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.SESSION_COLLAB_APPROVAL
import dev.ohmyoops.ppm.protocol.SessionCollabAnswer
import dev.ohmyoops.ppm.protocol.SessionCollabApprovalInput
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
 * The agent org chart in a chat (e6a89da14, 3fb6c373a, b88600038): the org tools' cards, `create_session`
 * with a role, and the `org` approval card, on a tablet and on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class OrgToolCardsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private fun tool(name: String, input: String, output: String? = null, isError: Boolean = false) =
        ToolBlock(toolUseId = "t1", name = name, input = WireJson.parse(input), result = output?.let { ToolOutcome(it, isError) })

    private fun show(mobile: Boolean, body: @androidx.compose.runtime.Composable () -> Unit) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(
                    LocalAgentSessionOpener provides AgentSessionOpener(AgentSessionIdentity("ppm", "claude", "this-session")) { _, _ -> },
                ) { body() }
            }
        }
        composeRule.waitForIdle()
    }

    private fun has(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun noRawName() {
        assertEquals(false, has("mcp__"))
        assertEquals(false, has("ppm_sessions:"))
    }

    private fun orgToolsRead(mobile: Boolean) {
        show(mobile) {
            androidx.compose.foundation.layout.Column {
                ToolCardView(
                    tool(
                        "mcp__ppm-sessions__org_member_update", """{"session":"agent-1","title":"Release manager","icon":"git-merge"}""",
                        """{"updated":true,"agent":{"session":"agent-1","title":"Release manager","changed":["Title","Icon"]}}""",
                    ),
                    completed = true,
                )
                ToolCardView(
                    tool("ppm_sessions:org_rules_propose", """{"server":"ppm_sessions","tool":"org_rules_propose","arguments":{"scope":"self","text":"- x"}}""", """{"applied":false,"held":true,"layer":"Own"}"""),
                    completed = true,
                )
                ToolCardView(tool("mcp__ppm-assistant__org_overview", """{"project":"alpha"}""", "1. Manager · idle · session m\n2. Tester · idle · session t"), completed = true)
            }
        }
        assertEquals(true, has("Changed agent"))
        assertEquals(true, has("“Release manager” · title, icon"))
        assertEquals(true, has("Proposed a rule change"))
        assertEquals(true, has("waits for the user"))
        assertEquals(true, has("Showed agent team"))
        assertEquals(true, has("2 agents"))
        noRawName()
    }

    @Test
    fun `tablet - the org tools read as words`() = orgToolsRead(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - the org tools read as words`() = orgToolsRead(mobile = true)

    private fun createWithRole(mobile: Boolean) {
        val input = """{"title":"Mail","task":"Go through the inbox.","role":{"title":"Mail manager","department":"Ops","rules":"- never send without asking"}}"""
        val answer = """{"sessionId":"s1","title":"Mail","providerId":"claude","note":"the agent exists, but its rules were not saved"}"""
        show(mobile) { ToolCardView(tool("mcp__ppm-sessions__create_session", input, answer), completed = true) }
        assertEquals(true, has("Created agent"))
        composeRule.onNodeWithText("Created agent", substring = true, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        // No agent in the answer: the role did not go through.
        composeRule.onNodeWithTag("collab-role", useUnmergedTree = true).assertExists()
        assertEquals(true, has("Agent role: Mail manager · Ops · not made an agent"))
        assertEquals(true, has("- never send without asking"))
        composeRule.onNodeWithTag("collab-note", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `tablet - create_session with a role says Created agent and shows the role, its rules and the note`() = createWithRole(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - create_session with a role says Created agent and shows the role, its rules and the note`() = createWithRole(mobile = true)

    private class RecordingApprovals : PpmApprovals {
        val collab = mutableListOf<Pair<String, SessionCollabAnswer>>()

        override suspend fun answerCollab(requestId: String, answer: SessionCollabAnswer) {
            collab += requestId to answer
        }

        override suspend fun answerDb(requestId: String, approved: Boolean, password: String?) = Unit
    }

    private fun orgApproval(mobile: Boolean) {
        val approvals = RecordingApprovals()
        val input = SessionCollabApprovalInput.from(
            SESSION_COLLAB_APPROVAL,
            WireJson.parse("""{"kind":"org","action":"update_member","summary":{"headline":"Change agent \"Tester\": reports to Reviewer","facts":[{"label":"Reports to","value":"Reviewer"}]}}"""),
        )!!
        show(mobile) { CompositionLocalProvider(LocalPpmApprovals provides approvals) { CollabApprovalCard("r1", input) } }
        assertEquals(true, has("The AI wants to change an agent"))
        assertEquals(true, has("Change agent \"Tester\": reports to Reviewer"))
        assertEquals(true, has("Allow once"))
        assertEquals(true, has("Deny"))
        assertEquals(false, has("for this session"))
        composeRule.onNodeWithText("Allow once", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000L) { approvals.collab.isNotEmpty() }
        assertEquals(listOf("r1" to SessionCollabAnswer.ALLOW_ONCE), approvals.collab)
    }

    @Test
    fun `tablet - the org approval card asks once or not at all`() = orgApproval(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - the org approval card asks once or not at all`() = orgApproval(mobile = true)
}
