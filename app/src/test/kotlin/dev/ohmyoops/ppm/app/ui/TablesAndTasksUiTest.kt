package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.AssistantBlocks
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.chat.ToolCardView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.TaskItem
import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.protocol.WireJson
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

/** ppm/299: a wide table on a phone is a block per row, and the tasks bar names the task under way. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class TablesAndTasksUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val wide = "| Name | State | Owner | Notes |\n|---|---|---|---|\n| alpha | done | an | |\n| beta | open | | later |"

    private val narrow = "| Name | State | Owner |\n|---|---|---|\n| alpha | done | an |"

    private fun show(mobile: Boolean, content: @androidx.compose.runtime.Composable () -> Unit) {
        composeRule.setContent { PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { content() } }
    }

    private fun answer(markdown: String, mobile: Boolean) = show(mobile) { AssistantBlocks(listOf(ChatBlock.Text(markdown)), live = false, actions = null) }

    @Test
    fun `a four column table on a phone names each value and marks the empty ones`() {
        answer(wide, mobile = true)
        composeRule.onNodeWithTag("md-table-stacked", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithText("State", useUnmergedTree = true).assertCountEquals(2)
        composeRule.onAllNodesWithText("—", useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun `the same table stays a table on a tablet`() {
        answer(wide, mobile = false)
        composeRule.onNodeWithTag("md-table-stacked", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a three column table stays a table on a phone`() {
        answer(narrow, mobile = true)
        composeRule.onNodeWithTag("md-table-stacked", useUnmergedTree = true).assertDoesNotExist()
    }

    /** Columns written `---:` and `:---:`, which GFM sets on each cell. */
    private val aligned = "| Name | State | Owner | Lines |\n|---|:---:|---|---:|\n| alpha | done | an | 212 |"

    /** How far into the box of its line [text]'s first ink stands, and how wide that box is, px. */
    private fun inkOf(text: String): Pair<Int, Int> {
        val pixels = composeRule.onNodeWithText(text, useUnmergedTree = true).captureToImage().toPixelMap()
        val paper = pixels[0, 0]
        val first = (0 until pixels.width).first { x -> (0 until pixels.height).any { y -> pixels[x, y] != paper } }
        return first to pixels.width
    }

    @Test
    fun `a stacked value starts beside its name however its column is aligned`() {
        answer(aligned, mobile = true)
        for (value in listOf("212", "done")) assertTrue("$value starts at ${inkOf(value).first}", inkOf(value).first < 6)
    }

    @Test
    fun `a table that stays a table keeps its column alignment`() {
        answer(aligned, mobile = false)
        val (first, width) = inkOf("212")
        assertTrue("212 starts at $first of $width", first > width / 2)
    }

    private val head = "<thead><tr><th>Name</th><th>State</th><th>Owner</th><th>Notes</th></tr></thead>"

    private fun staysATable(html: String) {
        answer(html, mobile = true)
        composeRule.onNodeWithText("alpha", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("md-table-stacked", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a table with merged cells stays a table`() =
        staysATable("<table>$head<tbody><tr><td>alpha</td><td colspan=\"2\">done</td><td>x</td></tr></tbody></table>")

    @Test
    fun `a table holding a table stays a table`() = staysATable(
        "<table>$head<tbody><tr><td>alpha</td><td><table><tbody><tr><td>in</td></tr></tbody></table></td><td>an</td><td>x</td></tr></tbody></table>",
    )

    @Test
    fun `a table with no head stays a table`() =
        staysATable("<table><tbody><tr><td>alpha</td><td>done</td><td>an</td><td>x</td></tr></tbody></table>")

    @Test
    fun `an empty cell of a table still being written says nothing`() {
        show(mobile = true) { AssistantBlocks(listOf(ChatBlock.Text(wide)), live = true, actions = null) }
        composeRule.onNodeWithTag("md-table-stacked", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onAllNodesWithText("—", useUnmergedTree = true).assertCountEquals(0)
    }

    private val tasks = listOf(
        TaskItem("1", "Read the parser", TaskItem.Status.COMPLETED),
        TaskItem("2", "Fix the guard", TaskItem.Status.IN_PROGRESS),
        TaskItem("3", "Write a test", TaskItem.Status.PENDING),
    )

    @Test
    fun `the folded tasks bar says how far along and what is under way`() {
        // An empty chat shows the welcome instead, so there is a message above which the bar stands.
        val asked = ChatItem("u1", ChatItem.Role.USER, listOf(ChatBlock.Text("fix the parser")), Instant.parse("2026-12-24T01:00:00Z"))
        val state = ChatState(sessionId = "s", items = listOf(asked), tasks = tasks, hasLoadedHistory = true)
        show(mobile = true) {
            Box(Modifier.fillMaxSize()) { ChatTranscriptView(state, onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {}) }
        }
        composeRule.onNodeWithText("1/3", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Fix the guard", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Write a test", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("tasks-bar-head").performClick()
        composeRule.onNodeWithText("Write a test", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("task-row-in_progress", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `an opened TodoWrite call draws the same rows`() {
        val todos = """{"todos":[{"status":"completed","content":"Read"},{"status":"in_progress","content":"Fix"},{"status":"pending","content":"Test"}]}"""
        val call = ToolBlock("t1", "TodoWrite", WireJson.parse(todos), ToolOutcome("ok", isError = false))
        show(mobile = false) { ToolCardView(call, completed = true) }
        composeRule.onNodeWithTag("tool-line-head").performClick()
        for (status in listOf("completed", "in_progress", "pending")) {
            composeRule.onNodeWithTag("task-row-$status", useUnmergedTree = true).assertIsDisplayed()
        }
    }
}
