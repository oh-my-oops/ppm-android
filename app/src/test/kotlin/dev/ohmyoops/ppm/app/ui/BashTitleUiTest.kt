package dev.ohmyoops.ppm.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.LocalCompactToolRows
import dev.ohmyoops.ppm.chat.ToolCardView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.ToolBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PHONE = "w400dp-h860dp-xxhdpi"
private const val TABLET = "w1280dp-h800dp-xhdpi"

/**
 * A shell call's title on the card (ppm/188, ported from `tests/web/bash-title.test.tsx`): the AI's
 * description bright and at the tool name's size, a name derived from the command when there is
 * none, silent when the command names nothing, and compact rows keeping their argument bright.
 * Tested on both phone and tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class BashTitleUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val theme = BuiltInThemes.auroraDark

    private fun show(tool: String, inputJson: String, mobile: Boolean) {
        val block = ToolBlock("t1", tool, WireJson.parse(inputJson))
        composeRule.setContent {
            PpmThemeProvider(theme = theme, mobile = mobile) {
                CompositionLocalProvider(LocalCompactToolRows provides true) {
                    ToolCardView(block, completed = true)
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun layoutOfTag(tag: String): TextLayoutResult {
        val out = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(out)
        return out.single()
    }

    private fun descriptionBright(mobile: Boolean) {
        val tokens = if (mobile) theme.mobileTokens else theme.tokens
        show("Bash", """{"command":"git status","description":"Count the open questions"}""", mobile)
        composeRule.onNodeWithTag("bash-title-description", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Bash Count the open questions", useUnmergedTree = true).assertIsDisplayed()
        val result = layoutOfTag("bash-title-description")
        val text = result.layoutInput.text
        assertEquals("Bash Count the open questions", text.text)
        assertEquals(12.sp, result.layoutInput.style.fontSize)
        assertEquals(tokens.text2.color, result.layoutInput.style.color)
        assertEquals(3, result.layoutInput.maxLines)
        val titleSpan = text.spanStyles.single { it.start == "Bash ".length && it.end == text.length }
        assertEquals(tokens.text.color, titleSpan.item.color)
        assertEquals(FontWeight.Medium, titleSpan.item.fontWeight)
    }

    @Test
    fun `description is bright and the size of the tool name on a tablet`() = descriptionBright(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `description is bright and the size of the tool name on a phone`() = descriptionBright(mobile = true)

    private fun derivedFromCommand(mobile: Boolean) {
        val tokens = if (mobile) theme.mobileTokens else theme.tokens
        show("Bash", """{"command":"git status","timeout":5000}""", mobile)
        composeRule.onNodeWithTag("bash-title-command", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Bash Check git status", useUnmergedTree = true).assertIsDisplayed()
        val result = layoutOfTag("bash-title-command")
        val titleSpan = result.layoutInput.text.spanStyles.single { it.start == "Bash ".length }
        assertEquals(tokens.text.color, titleSpan.item.color)
        assertEquals(FontWeight.Medium, titleSpan.item.fontWeight)
    }

    @Test
    fun `named from the command without a description on a tablet`() = derivedFromCommand(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `named from the command without a description on a phone`() = derivedFromCommand(mobile = true)

    @Test
    fun `blank description falls back to the command title`() {
        show("Bash", """{"command":"git status","description":"  "}""", mobile = false)
        composeRule.onNodeWithTag("bash-title-command", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Bash Check git status", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `PowerShell command also derives its title`() {
        show("PowerShell", """{"command":"Get-Content a.txt"}""", mobile = true)
        composeRule.onNodeWithTag("bash-title-command", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("PowerShell Read files", useUnmergedTree = true).assertIsDisplayed()
    }

    private fun silentCommand(mobile: Boolean) {
        show("Bash", """{"command":"cd src"}""", mobile)
        composeRule.onNodeWithTag("bash-title-description", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("bash-title-command", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithText("Bash", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("bash-command", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `title is absent when the command names nothing on a tablet`() = silentCommand(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `title is absent when the command names nothing on a phone`() = silentCommand(mobile = true)

    private fun compactRowBrightArgument(mobile: Boolean) {
        val tokens = if (mobile) theme.mobileTokens else theme.tokens
        show("WebSearch", """{"query":"rust axum sse"}""", mobile)
        val out = mutableListOf<TextLayoutResult>()
        composeRule.onNodeWithText("rust axum sse", substring = true, useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(out)
        val result = out.single()
        assertEquals(tokens.text2.color, result.layoutInput.style.color)
        val argSpan = result.layoutInput.text.spanStyles.firstOrNull {
            result.layoutInput.text.text.substring(it.start, it.end).contains("rust axum sse")
        }
        assertTrue("expected bright span for argument", argSpan != null)
        assertEquals(tokens.text.color, argSpan!!.item.color)
        assertEquals(FontWeight.Medium, argSpan.item.fontWeight)
    }

    @Test
    fun `compact row keeps its argument bright on a tablet`() = compactRowBrightArgument(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `compact row keeps its argument bright on a phone`() = compactRowBrightArgument(mobile = true)
}
