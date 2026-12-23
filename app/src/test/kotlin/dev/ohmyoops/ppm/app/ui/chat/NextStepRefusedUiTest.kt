package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ToolCardView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.ToolBlock
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val TABLET = "w1280dp-h900dp-xhdpi"
private const val PHONE = "w411dp-h891dp-xxhdpi"

/** ppm/281, web `next-step.test.tsx` "a box refused for want of an answer is one gray line". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class NextStepRefusedUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val line = "Next step · not shown, the answer comes first"
    private val old = "Not shown: your turn has no answer text after its last tool call, and the box's question points at that answer. " +
        "Write your full answer now as normal text, then call next_step again."
    private val new = "Not shown: your turn has no answer text after its last tool call. This is not a PPM error: do not tell the user the box is broken."
    private val args = """{"ask":"Commit the fix?","replies":["Commit","Not yet"],"recap":"Fixed."}"""

    private fun blocks(text: String) = """[{"type":"text","text":${JsonPrimitive(text)}}]"""

    private fun tool(id: String, name: String, input: String, output: String, isError: Boolean = true) =
        ToolBlock(toolUseId = id, name = name, input = WireJson.parse(input), result = ToolOutcome(output, isError))

    private fun show(mobile: Boolean, vararg tools: ToolBlock) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column { tools.forEach { ToolCardView(it, completed = true) } }
            }
        }
        composeRule.waitForIdle()
    }

    /** How often [text] is drawn, read without the invisible line-break marks of a result. */
    private fun count(text: String) = composeRule.drawnText().split(text).size - 1

    private fun tagged(tag: String) =
        composeRule.onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun quietLine(mobile: Boolean) {
        show(
            mobile,
            tool("t1", "mcp__ppm-tabs__next_step", args, blocks(old)),
            tool("t2", "mcp__ppm-tabs__next_step", args, blocks(new)),
            tool("t3", "ppm_tabs:next_step", """{"server":"ppm_tabs","tool":"next_step","arguments":$args}""", new),
            tool("t4", "ppm_tabs:next_step", """{"server":"ppm_tabs","tool":"next_step","arguments":$args}""", new, isError = false),
        )
        assertEquals(4, count(line))
        assertEquals(4, tagged("ppm-tool-quiet"))
        assertEquals(0, tagged("ppm-tool-error"))
        // Nothing the AI was told, and nothing of the call, until the line is opened.
        assertEquals(0, count("Not shown:"))
        assertEquals(0, count("Commit the fix?"))
    }

    @Test
    fun `tablet - a box refused for want of an answer is one gray line`() = quietLine(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - a box refused for want of an answer is one gray line`() = quietLine(mobile = true)

    private fun opens(mobile: Boolean) {
        show(mobile, tool("t1", "mcp__ppm-tabs__next_step", args, blocks(new)))
        composeRule.onNodeWithText(line, substring = true, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(true, count("Commit the fix?") > 0)
        assertEquals(true, count("Not shown:") > 0)
        composeRule.onNodeWithText(line, substring = true, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(0, count("Not shown:"))
    }

    @Test
    fun `tablet - the gray line opens to the call and the reason`() = opens(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - the gray line opens to the call and the reason`() = opens(mobile = true)

    @Test
    fun `any other refusal stays a red card, also one that only quotes the words`() {
        show(
            mobile = false,
            tool("t1", "mcp__ppm-tabs__next_step", args, blocks("Not shown: ask needs one to three replies that answer it.")),
            tool("t2", "mcp__ppm-tabs__next_step", args, blocks("Tool is off. $old")),
        )
        assertEquals(2, tagged("ppm-tool-error"))
        assertEquals(0, tagged("ppm-tool-quiet"))
        assertEquals(0, count("not shown, the answer comes first"))
        assertEquals(true, count("Commit the fix? · Commit · Not yet") > 0)
    }
}
