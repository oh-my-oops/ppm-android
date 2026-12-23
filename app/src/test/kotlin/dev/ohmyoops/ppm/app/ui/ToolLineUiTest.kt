package dev.ohmyoops.ppm.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.LocalCompactToolRows
import dev.ohmyoops.ppm.chat.ToolCardView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.ToolBlock
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** ppm/299: each job the AI did is one line (`tool-line.tsx`), on a phone and a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class ToolLineUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private fun tool(name: String, input: String, result: ToolOutcome?) = ToolBlock("t1", name, WireJson.parse(input), result)

    private fun show(tool: ToolBlock, mobile: Boolean = true, compact: Boolean = true, completed: Boolean = false) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalCompactToolRows provides compact) { ToolCardView(tool, completed = completed) }
            }
        }
    }

    @Test
    fun `a finished command is one closed line that opens to the command and its output`() {
        show(tool("Bash", """{"command":"git status","description":"Look around"}""", ToolOutcome("clean tree", isError = false)))
        composeRule.onNodeWithTag("tool-line").assertIsDisplayed()
        composeRule.onNodeWithTag("tool-status-done", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("bash-command", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("clean tree").assertDoesNotExist()
        composeRule.onNodeWithTag("tool-line-head").assertHeightIsAtLeast(44.dp).performClick()
        composeRule.onNodeWithTag("bash-command", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("clean tree").assertIsDisplayed()
    }

    @Test
    fun `a failed command says why while closed, past the exit code line`() {
        show(tool("Bash", """{"command":"git push"}""", ToolOutcome("Exit code 1\nfatal: no remote", isError = true, exitCode = 1)))
        composeRule.onNodeWithText("fatal: no remote").assertIsDisplayed()
        composeRule.onNodeWithText("exit 1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("tool-status-error", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a file read is the same line on a tablet`() {
        show(tool("Read", """{"file_path":"/a/b.kt"}""", ToolOutcome("x", isError = false)), mobile = false)
        composeRule.onNodeWithTag("tool-line").assertIsDisplayed()
        composeRule.onNodeWithTag("tool-line-head").assertHeightIsAtLeast(44.dp)
    }

    @Test
    fun `a call its turn left without an answer says Stopped`() {
        show(tool("Read", """{"file_path":"/a/b.kt"}""", null), completed = true)
        composeRule.onNodeWithText("Stopped", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("tool-status-stopped", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `with Compact tool rows off a file read is the bordered card`() {
        show(tool("Read", """{"file_path":"/a/b.kt"}""", ToolOutcome("x", isError = false)), compact = false)
        composeRule.onNodeWithTag("tool-line").assertDoesNotExist()
    }
}
