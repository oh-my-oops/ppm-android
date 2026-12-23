package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.chat.CodeBlockHost
import dev.ohmyoops.ppm.chat.LocalCodeBlockHost
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ChatFromSession
import dev.ohmyoops.ppm.protocol.FromSessionReference
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.ChatState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant

private const val F = "```"

/**
 * A code block inside a box that scrolls on its own, its bar stuck to that box: Wrap moves nothing
 * of the chat around the box (ppm/296).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
class ChatCodeBlockWrapInnerScrollUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @get:Rule
    val testName = TestName()

    private val code = "${F}ts\n" + (1..400).joinToString("\n") { "line-%04d".format(it) + " word".repeat(30) } + "\n$F"
    private val after = (1..60).joinToString("\n\n") { "after $it" }
    private val stamp = Instant.ofEpochSecond(1_700_000_000L)

    private fun answer(id: String, vararg blocks: ChatBlock) = ChatItem(id, ChatItem.Role.ASSISTANT, blocks.toList(), stamp)

    private fun chat(vararg items: ChatItem) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                CompositionLocalProvider(LocalCodeBlockHost provides CodeBlockHost("inner-" + testName.methodName, true)) {
                    Box(Modifier.width(360.dp).height(700.dp)) {
                        ChatTranscriptView(
                            ChatState(sessionId = "s", providerId = "claude", items = items.toList()),
                            onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {},
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private val list = hasTestTag("chat-transcript")
    private val inBlock = hasAnyAncestor(hasTestTag("chat-code-block"))

    /** The box between the list and the block, which scrolls on its own. */
    private val box = hasScrollAction() and hasAnyDescendant(hasTestTag("chat-code-block")) and hasAnyAncestor(list)

    private fun node(matcher: SemanticsMatcher): SemanticsNode = composeRule.onNode(matcher, useUnmergedTree = true).fetchSemanticsNode()

    private fun there(matcher: SemanticsMatcher) = composeRule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun scroll(matcher: SemanticsMatcher, px: Float) {
        composeRule.onNode(matcher, useUnmergedTree = true).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        composeRule.waitForIdle()
    }

    private fun click(text: String) {
        composeRule.onNodeWithText(text, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
    }

    private fun scrollUpTo(text: String) {
        repeat(40) { if (!there(hasText(text))) scroll(list, -1500f) }
    }

    /** With the box open: opens the block, scrolls the box until the bar is stuck, presses Wrap twice. */
    private fun pressInside() {
        scroll(list, node(box).positionInRoot.y - node(list).positionInRoot.y - 20f)
        // The fold stands below what the box shows: pressed through its semantics, not by a finger.
        composeRule.onNode(hasText("Show ", substring = true) and inBlock).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        scroll(box, 3000f)
        val top = node(hasTestTag("chat-code-block")).positionInRoot.y
        val bar = node(hasContentDescription("Copy") and inBlock).positionInRoot.y
        assertTrue("the bar is not stuck: block $top, bar $bar", bar - top > 1000f)
        fun code() = node(hasText("line-0001", substring = true) and inBlock)
        // How far the chat itself is scrolled, and where the box stands on it.
        fun chatAt() = node(list).config[SemanticsProperties.VerticalScrollAxisRange].value()
        fun assertChatStill(at: Float, stands: Float) {
            assertEquals("the chat scrolled", at, chatAt(), 0.5f)
            assertTrue("the box left the screen", node(box).layoutInfo.isPlaced)
            assertEquals("the box moved", stands, node(box).positionInRoot.y, 0.5f)
        }
        val at = chatAt()
        val stands = node(box).positionInRoot.y
        val tall = code().size.height
        composeRule.onNodeWithContentDescription("Wrap long lines", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertTrue("did not wrap", code().size.height > tall)
        assertChatStill(at, stands)
        composeRule.onNodeWithContentDescription("Wrap long lines", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertChatStill(at, stands)
    }

    @Test
    fun insideAnOpenedThinkingBlock() {
        chat(answer("a0", ChatBlock.Thinking(code), ChatBlock.Text("done")), answer("a1", ChatBlock.Text(after)))
        scrollUpTo("Thinking")
        click("Thinking")
        pressInside()
    }

    @Test
    fun insideAMessageFromAnotherSession() {
        val from = FromSessionReference("sender-session-1", "claude", "ppm", "Reporter", null, "2026-11-10T12:00:00.000Z")
        val user = ChatItem("u0", ChatItem.Role.USER, listOf(ChatBlock.Text(ChatFromSession.encode(code, from))), stamp)
        chat(user, answer("a1", ChatBlock.Text(after)))
        scrollUpTo("Show more")
        click("Show more")
        pressInside()
    }
}
