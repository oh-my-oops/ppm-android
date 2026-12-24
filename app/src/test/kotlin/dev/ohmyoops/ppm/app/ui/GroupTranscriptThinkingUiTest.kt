package dev.ohmyoops.ppm.app.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ChatEvent
import dev.ohmyoops.ppm.protocol.GroupTranscript
import dev.ohmyoops.ppm.protocol.HistoryMessage
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ppm/299: a group member's reasoning is the same line a chat draws (`group-transcript-messages.tsx`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp")
class GroupTranscriptThinkingUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test
    fun `reasoning in a member's transcript is one line that opens`() {
        val message = HistoryMessage("m1", HistoryMessage.Role.ASSISTANT, "", listOf(ChatEvent.Thinking("Weigh the two plans")), null)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                TranscriptMessages(GroupTranscript(listOf(message), config = null), Modifier)
            }
        }
        composeRule.onNodeWithTag("thinking-body", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("tool-line-head").performClick()
        composeRule.onNodeWithTag("thinking-body", useUnmergedTree = true).assertIsDisplayed()
    }
}
