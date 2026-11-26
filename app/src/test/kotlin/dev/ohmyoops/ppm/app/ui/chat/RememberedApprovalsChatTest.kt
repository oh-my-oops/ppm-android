package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.AutoApprovedNotice
import dev.ohmyoops.ppm.chat.LocalOpenSettings
import dev.ohmyoops.ppm.chat.LocalPpmApprovals
import dev.ohmyoops.ppm.chat.PendingApprovalCard
import dev.ohmyoops.ppm.chat.PpmApprovals
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ApprovalRemember
import dev.ohmyoops.ppm.protocol.ApprovalRequest
import dev.ohmyoops.ppm.protocol.ChatClientMessage
import dev.ohmyoops.ppm.protocol.SessionCollabAnswer
import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PHONE = "w411dp-h891dp-xxhdpi"
private const val TABLET = "w1280dp-h900dp-xhdpi"

/**
 * Remembered approvals in a chat (web f7e2cea78, ad08e44df, d7fcd704f): "Allow & remember" on a
 * tool's card and a session tool's card, the line a rule leaves where it approved a request, and
 * the cards' answers at the button standard. Each on a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class RememberedApprovalsChatTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val answers = mutableListOf<Pair<Boolean, JsonElement?>>()

    private fun bash(remember: ApprovalRemember?) =
        ApprovalRequest("r1", "Bash", WireJson.parse("""{"command":"git status"}"""), remember = remember)

    private fun toolCard(mobile: Boolean) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                PendingApprovalCard(bash(ApprovalRemember("Run `git status`", suggest = true)), { approved, data -> answers += approved to data })
            }
        }
        composeRule.onNodeWithText("You have allowed this 3 times. Remember it?").assertExists()
        val height = if (mobile) 26.dp else 28.dp
        composeRule.onNode(hasText("Allow") and hasClickAction()).assertHeightIsEqualTo(height)
        composeRule.onNode(hasText("Deny") and hasClickAction()).assertHeightIsEqualTo(height)
        composeRule.onNodeWithTag("remember-approval", useUnmergedTree = true).assertHeightIsEqualTo(height).performClick()
        assertEquals(1, answers.size)
        assertEquals(true, answers.single().first)
        assertSame(ChatClientMessage.ApprovalResponse.REMEMBER, answers.single().second)
    }

    @Test
    fun `a tool's card offers Allow and remember on a tablet`() = toolCard(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a tool's card offers Allow and remember on a phone`() = toolCard(mobile = true)

    @Test
    fun `a card with nothing to remember offers no such button`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                PendingApprovalCard(bash(null), { approved, data -> answers += approved to data })
            }
        }
        assertEquals(0, composeRule.onAllNodes(hasText("Allow & remember"), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    private fun collab(mobile: Boolean) {
        val calls = mutableListOf<String>()
        val approvals = object : PpmApprovals {
            override suspend fun answerCollab(requestId: String, answer: SessionCollabAnswer) {
                calls += "answer:" + answer.wire
            }

            override suspend fun answerCollabRemembering(requestId: String, answer: SessionCollabAnswer) {
                calls += "remember:" + answer.wire
            }

            override suspend fun answerDb(requestId: String, approved: Boolean, password: String?) = Unit
        }
        val request = ApprovalRequest(
            "c1", "ppm:session_collab",
            WireJson.parse(
                """{"kind":"message","targetSessionId":"s1","targetTitle":"Fix login","projectName":"web","providerId":"claude",""" +
                    """"permissionMode":"default","modeSource":"chat","message":"go on"}""",
            ),
            remember = ApprovalRemember("Message Fix login", suggest = false),
        )
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalPpmApprovals provides approvals) {
                    PendingApprovalCard(request, { _, _ -> })
                }
            }
        }
        composeRule.onNodeWithText("Message Fix login", substring = true, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("remember-approval", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) { calls.isNotEmpty() }
        assertEquals(listOf("remember:allow_once"), calls)
    }

    @Test
    fun `a session tool's card remembers through its own route on a tablet`() = collab(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a session tool's card remembers through its own route on a phone`() = collab(mobile = true)

    private fun notice(mobile: Boolean) {
        val opened = mutableListOf<String>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalOpenSettings provides { c: String -> opened += c }) {
                    AutoApprovedNotice("Run `git status`", "rule-1")
                }
            }
        }
        composeRule.onNodeWithText("Approved by your rule: Run `git status`. Review rules", useUnmergedTree = true).assertExists()
        // "Review rules" is the line's one link.
        composeRule.onNode(hasClickAction() and hasAnyAncestor(hasTestTag("auto-approved-notice-rule-1")), useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("approvals"), opened)
    }

    @Test
    fun `the line a rule leaves opens Settings - Approvals on a tablet`() = notice(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `the line a rule leaves opens Settings - Approvals on a phone`() = notice(mobile = true)
}
