package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.state.AgentSessionIdentity
import dev.ohmyoops.ppm.chat.AgentSessionOpener
import dev.ohmyoops.ppm.chat.ChatMessageView
import dev.ohmyoops.ppm.chat.LocalAgentSessionOpener
import dev.ohmyoops.ppm.chat.LocalAssistantShortName
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ASSISTANT_PROJECT_NAME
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
 * Messages a manager chat's AI wrote to the PPM Assistant (`ai-messages-line.tsx`): one row per
 * message in the Assistant's chat, never the block.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AiMessagesLineTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val stored = "PPM woke you.\n\n<ppm-ai-messages-v1>\n1. A header line the Assistant reads.\n" +
        "{\"version\":1,\"messages\":[" +
        "{\"id\":\"m1\",\"fromTitle\":\"ppm manager\",\"urgent\":true,\"via\":\"tool\",\"text\":\"Build is red.\\nSecond line of the report.\"}," +
        "{\"id\":\"m2\",\"fromTitle\":\"shop manager\",\"urgent\":false,\"via\":\"blocked_card\",\"text\":\"Need a key.\"}" +
        "]}\n</ppm-ai-messages-v1>"

    private fun bubble(mobile: Boolean = true, project: String = ASSISTANT_PROJECT_NAME) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(
                    LocalAgentSessionOpener provides AgentSessionOpener(AgentSessionIdentity(project, "claude", "s1")) { _, _ -> },
                    LocalAssistantShortName provides "Jarvis",
                ) {
                    ChatMessageView(ChatItem("u1", ChatItem.Role.USER, listOf(ChatBlock.Text(stored)), Instant.parse("2026-12-20T07:08:09Z")), actions = null)
                }
            }
        }
    }

    private fun shows(text: String) = composeRule.drawnText().let { assertTrue("not shown: $text in\n$it", text in it) }

    private fun hides(text: String) = composeRule.drawnText().let { assertFalse("shown: $text in\n$it", text in it) }

    private fun rows(mobile: Boolean) {
        bubble(mobile)
        shows("PPM woke you.")
        shows("ppm manager → Jarvis: Build is red.")
        shows("urgent")
        shows("shop manager → Jarvis: Need a key.")
        shows("from a blocked card")
        hides("Second line of the report.")
        hides("ppm-ai-messages-v1")
        hides("A header line")

        composeRule.onNodeWithTag("ai-message-m1").performClick()
        shows("Build is red.\nSecond line of the report.")
        // Open, the row no longer repeats the first line.
        hides("Jarvis: Build is red.")
        composeRule.onNodeWithTag("ai-message-m1").performClick()
        hides("Second line of the report.")
        shows("ppm manager → Jarvis: Build is red.")
    }

    @Test
    fun `on a phone each message is a row that opens and closes`() = rows(mobile = true)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `on a tablet each message is a row that opens and closes`() = rows(mobile = false)

    @Test
    fun `in a project's chat the block stays the text it is`() {
        bubble(project = "shop")
        composeRule.onNodeWithText("Show more", useUnmergedTree = true).performClick()
        shows("ppm-ai-messages-v1")
        composeRule.onNodeWithTag("ai-message-m1").assertDoesNotExist()
    }
}
