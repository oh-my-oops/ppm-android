package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.chat.LocalShellBackground
import dev.ohmyoops.ppm.chat.LocalTaskCodeOpener
import dev.ohmyoops.ppm.chat.TaskCodeOpener
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.BashPartial
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.ChatState
import dev.ohmyoops.ppm.state.ToolBlock
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** ppm/299: on a narrow phone with large type a line keeps its name, its status and its chevron. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToolLineNarrowUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private fun show(tool: ToolBlock, fontScale: Float) {
        RuntimeEnvironment.setFontScale(fontScale)
        val state = ChatState(
            sessionId = "s",
            items = listOf(ChatItem("a1", ChatItem.Role.ASSISTANT, listOf(ChatBlock.Tool(tool)), Instant.parse("2026-12-24T00:00:00Z"))),
            runningParts = setOf("a1"),
            bashOutput = mapOf("t1" to BashPartial("compiling\n", 1234)),
            hasLoadedHistory = true,
        )
        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                CompositionLocalProvider(
                    LocalShellBackground provides { _: String -> },
                    LocalTaskCodeOpener provides TaskCodeOpener { _, _ -> },
                ) {
                    Box(Modifier.fillMaxSize()) { ChatTranscriptView(state, onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {}) }
                }
            }
        }
        composeRule.mainClock.advanceTimeBy(1_000)
    }

    private fun bounds(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()

    private fun runningCommand(fontScale: Float) {
        show(ToolBlock("t1", "Bash", WireJson.parse("""{"command":"./gradlew test","description":"Run the unit tests"}""")), fontScale)
        composeRule.onNodeWithTag("tool-status-running", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("bash-background", useUnmergedTree = true).assertIsDisplayed()
        assertTrue("the name is squeezed: " + bounds("bash-title-description").width, bounds("bash-title-description").width >= 60.dp)
        assertTrue("Run in background is beside the line", bounds("bash-background").top >= bounds("tool-line-head").bottom)
    }

    @Test
    fun `a streaming command keeps its name and status`() = runningCommand(1f)

    @Test
    fun `a streaming command keeps its name and status with large type`() = runningCommand(1.5f)

    @Test
    fun `a task call keeps its name beside no button with large type`() {
        val done = ToolOutcome("""{"task":{"code":"ppm/299","title":"Chat blocks on Android","status":"In progress"}}""", isError = false)
        show(ToolBlock("t2", "mcp__ppm-sessions__ppm_task_get", WireJson.parse("""{"task":"ppm/299"}"""), done), 1.5f)
        assertTrue("the name is squeezed: " + bounds("ppm-tool-summary").width, bounds("ppm-tool-summary").width >= 120.dp)
        assertTrue("the button is beside the line", bounds("ppm-tool-task").top >= bounds("tool-line-head").bottom)
        composeRule.onNodeWithTag("tool-status-done", useUnmergedTree = true).assertIsDisplayed()
    }
}
