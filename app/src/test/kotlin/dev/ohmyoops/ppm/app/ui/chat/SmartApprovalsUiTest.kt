package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.AgentSessionOpener
import dev.ohmyoops.ppm.chat.AssistantBlocks
import dev.ohmyoops.ppm.chat.CollabApprovalCard
import dev.ohmyoops.ppm.chat.LocalAgentSessionOpener
import dev.ohmyoops.ppm.chat.LocalAiApprovedMarks
import dev.ohmyoops.ppm.chat.LocalPpmApprovals
import dev.ohmyoops.ppm.chat.PendingApprovalCard
import dev.ohmyoops.ppm.chat.PpmApprovals
import dev.ohmyoops.ppm.chat.ToolCardView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AiApprovedMark
import dev.ohmyoops.ppm.protocol.ApprovalRequest
import dev.ohmyoops.ppm.protocol.SESSION_COLLAB_APPROVAL
import dev.ohmyoops.ppm.protocol.SessionCollabAnswer
import dev.ohmyoops.ppm.protocol.SessionCollabApprovalInput
import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.AgentSessionIdentity
import dev.ohmyoops.ppm.state.ChatBlock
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
 * Smart approvals in a chat (6b4ee8cfa, 78b676397, cf3e1959f, b3d65e4e6, 0c97dd62d): the "AI-approved"
 * mark under a tool card, the hard-limit banner on a card, the `mode` card, a create card that gives
 * more rights than its creator, and `session_set_mode`'s card, on a tablet and on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class SmartApprovalsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private class RecordingApprovals : PpmApprovals {
        val collab = mutableListOf<Pair<String, SessionCollabAnswer>>()

        override suspend fun answerCollab(requestId: String, answer: SessionCollabAnswer) {
            collab += requestId to answer
        }

        override suspend fun answerDb(requestId: String, approved: Boolean, password: String?) = Unit
    }

    private fun show(mobile: Boolean, body: @Composable () -> Unit) {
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

    private fun aiApprovedMark(mobile: Boolean) {
        val tool = ToolBlock(toolUseId = "tu-1", name = "Bash", input = WireJson.parse("""{"command":"bun test"}"""), result = ToolOutcome("ok", false))
        val other = ToolBlock(toolUseId = "tu-2", name = "Bash", input = WireJson.parse("""{"command":"ls"}"""), result = ToolOutcome("ok", false))
        val marks = mapOf("tu-1" to AiApprovedMark("tu-1", "Bash", "Runs the project's tests; nothing leaves the machine.", "req-1"))
        show(mobile) {
            CompositionLocalProvider(LocalAiApprovedMarks provides marks) {
                AssistantBlocks(listOf(ChatBlock.Tool(tool), ChatBlock.Tool(other)), live = false, actions = null)
            }
        }
        composeRule.onNodeWithTag("ai-approved-req-1", useUnmergedTree = true).assertExists()
        assertEquals(1, composeRule.onAllNodes(hasText("AI-approved"), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(false, has("Runs the project's tests"))
        composeRule.onNodeWithText("AI-approved", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("ai-approved-reason", useUnmergedTree = true).assertExists()
        assertEquals(true, has("Runs the project's tests; nothing leaves the machine."))
        composeRule.onNodeWithText("AI-approved", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(false, has("Runs the project's tests"))
    }

    @Test
    fun `tablet - the AI-approved mark sits under its card and shows the judge's reason on a tap`() = aiApprovedMark(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - the AI-approved mark sits under its card and shows the judge's reason on a tap`() = aiApprovedMark(mobile = true)

    private fun hardLimits(mobile: Boolean) {
        val request = ApprovalRequest.from(
            WireJson.parse(
                """{"requestId":"r1","tool":"Bash","input":{"command":"slack post"},"hardLimits":[{"category":"message","reason":"posts to Slack"},{"category":"production","reason":"names prod"}]}""",
            ),
        )!!
        show(mobile) { PendingApprovalCard(request, respond = { _, _ -> }) }
        composeRule.onNodeWithTag("hard-limits", useUnmergedTree = true).assertExists()
        assertEquals(true, has("Always asks: Message to other people, Production"))
        assertEquals(true, has("posts to Slack; names prod. This always asks, whatever the chat's mode, and is never remembered."))
    }

    @Test
    fun `tablet - a card that hits a hard limit says so and why`() = hardLimits(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - a card that hits a hard limit says so and why`() = hardLimits(mobile = true)

    private fun noBannerWithoutLimits(mobile: Boolean) {
        val request = ApprovalRequest.from(WireJson.parse("""{"requestId":"r2","tool":"Bash","input":{"command":"ls"}}"""))!!
        show(mobile) { PendingApprovalCard(request, respond = { _, _ -> }) }
        composeRule.onNodeWithTag("hard-limits", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `tablet - an ordinary card has no hard-limit banner`() = noBannerWithoutLimits(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - an ordinary card has no hard-limit banner`() = noBannerWithoutLimits(mobile = true)

    private fun modeCard(mobile: Boolean) {
        val approvals = RecordingApprovals()
        val input = SessionCollabApprovalInput.from(
            SESSION_COLLAB_APPROVAL,
            WireJson.parse(
                """{"kind":"mode","targetSessionId":"s-1","targetTitle":"Fix the build","projectName":"app","providerId":"claude","fromMode":"default","toMode":"bypassPermissions","askedBy":"assistant","summary":{"headline":"Move \"Fix the build\" from Ask to Bypass","facts":[{"label":"Project","value":"app"}]}}""",
            ),
        )!!
        show(mobile) { CompositionLocalProvider(LocalPpmApprovals provides approvals) { CollabApprovalCard("m1", input) } }
        assertEquals(true, has("The Assistant wants to give a chat more rights"))
        assertEquals(true, has("Move \"Fix the build\" from Ask to Bypass"))
        assertEquals(true, has("Allow once"))
        assertEquals(true, has("Deny"))
        assertEquals(false, has("for this session"))
        composeRule.onNodeWithText("Allow once", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000L) { approvals.collab.isNotEmpty() }
        assertEquals(listOf("m1" to SessionCollabAnswer.ALLOW_ONCE), approvals.collab)
    }

    @Test
    fun `tablet - the mode card names who asks and answers once or not at all`() = modeCard(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - the mode card names who asks and answers once or not at all`() = modeCard(mobile = true)

    private fun createWithMoreRights(mobile: Boolean) {
        val input = SessionCollabApprovalInput.from(
            SESSION_COLLAB_APPROVAL,
            WireJson.parse(
                """{"kind":"create","title":"Deploy","providerId":"claude","task":"Ship it.","depth":1,"permissionMode":"bypassPermissions","moreRightsThanCreator":{"creatorMode":"default"}}""",
            ),
        )!!
        show(mobile) { CompositionLocalProvider(LocalPpmApprovals provides RecordingApprovals()) { CollabApprovalCard("c1", input) } }
        assertEquals(true, has("Runs in "))
        composeRule.onNodeWithTag("collab-more-rights", useUnmergedTree = true).assertExists()
        assertEquals(
            true,
            has("More rights than the chat asking for it, which runs in Ask mode: this project starts its chats in at least Bypass permissions mode."),
        )
        assertEquals(true, has("Allow once"))
        assertEquals(false, has("for this session"))
    }

    @Test
    fun `tablet - a create card with more rights than its creator says so`() = createWithMoreRights(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - a create card with more rights than its creator says so`() = createWithMoreRights(mobile = true)

    private fun setModeCard(mobile: Boolean) {
        val answer = """{"ok":true,"session_id":"s-1","provider":"claude","title":"Fix the build","from":"plan","to":"bypassPermissions","changed":true,"approved_by_user":true,"takes_effect":"next_turn"}"""
        show(mobile) {
            ToolCardView(
                ToolBlock(toolUseId = "t1", name = "mcp__ppm-sessions__session_set_mode", input = WireJson.parse("""{"session_id":"s-1","mode":"bypassPermissions"}"""), result = ToolOutcome(answer, false)),
                completed = true,
            )
        }
        assertEquals(true, has("Changed chat mode"))
        assertEquals(true, has("Fix the build · Plan → Bypass · you allowed it"))
        assertEquals(true, has("next turn"))
        assertEquals(false, has("mcp__"))
    }

    @Test
    fun `tablet - session_set_mode reads as words`() = setModeCard(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - session_set_mode reads as words`() = setModeCard(mobile = true)
}
