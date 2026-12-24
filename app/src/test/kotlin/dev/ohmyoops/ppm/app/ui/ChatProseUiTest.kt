package dev.ohmyoops.ppm.app.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.AssistantBlocks
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.ChatBlock
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ppm/299: a task item in a chat answer shows its state where its bullet would be. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class ChatProseUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test
    fun `task items are boxes that only show their state`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                AssistantBlocks(listOf(ChatBlock.Text("- [x] done\n- [ ] open")), live = false, actions = null)
            }
        }
        val boxes = composeRule.onAllNodesWithTag("md-task-box", useUnmergedTree = true)
        boxes.assertCountEquals(2)
        boxes[0].assertIsOn().assertIsNotEnabled()
        boxes[1].assertIsOff().assertIsNotEnabled()
    }
}
