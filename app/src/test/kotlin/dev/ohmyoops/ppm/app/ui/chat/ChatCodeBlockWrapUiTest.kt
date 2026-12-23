package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.shellCodeActions
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.chat.ChatTurnTools
import dev.ohmyoops.ppm.chat.CodeBlockHost
import dev.ohmyoops.ppm.chat.LocalCodeBlockHost
import dev.ohmyoops.ppm.chat.LocalShellCodeActions
import dev.ohmyoops.ppm.chat.LocalTurnChanges
import dev.ohmyoops.ppm.chat.TurnChangesHost
import dev.ohmyoops.ppm.client.ShellRunResult
import dev.ohmyoops.ppm.client.TurnWindowPage
import dev.ohmyoops.ppm.client.TurnWindowQuery
import dev.ohmyoops.ppm.client.WindowTurn
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.HistoryMessage
import dev.ohmyoops.ppm.protocol.SessionPhase
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.ChatState
import dev.ohmyoops.ppm.state.HistoryWindowController
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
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
private const val WRAP = "Wrap long lines"

private fun fence(info: String, code: String) = "$F$info\n$code\n$F"

/** [n] numbered lines, the first [long] of them far wider than any screen here. */
private fun code(n: Int, long: Int, prefix: String = "") =
    (1..n).joinToString("\n") { prefix + "line-%04d".format(it) + if (it <= long) " word".repeat(30) else "" }

private fun answer(id: String, markdown: String) =
    ChatItem(id, ChatItem.Role.ASSISTANT, listOf(ChatBlock.Text(markdown)), Instant.ofEpochSecond(1_700_000_000L))

/** What stands after the block, so that the chat does not end where the block does. */
private val AFTER = (1..60).joinToString("\n\n") { "after $it" }

/** Wrap pressed on a stuck bar keeps the line under it where it was (ppm/296). */
abstract class ChatCodeBlockWrapUiTestBase(private val mobile: Boolean) {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val runner: suspend (String) -> ShellRunResult = { awaitCancellation() }

    /** A chat of its own for each test: what was opened or wrapped is remembered by chat and text. */
    @get:Rule
    val testName = TestName()
    private val chatId get() = "wrap-${testName.methodName}-$mobile"

    private fun show(state: ChatState, turnTools: ChatTurnTools? = null) {
        val host = TurnChangesHost(changes = null, openReview = {}, sheet = { _, content -> Column(Modifier.testTag("sheet")) { content(0.dp) } })
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(
                    LocalShellCodeActions provides shellCodeActions("ppm", false, {}, runner),
                    LocalTurnChanges provides host,
                    LocalCodeBlockHost provides CodeBlockHost(chatId, true),
                ) {
                    Box(Modifier.width(360.dp).height(700.dp)) {
                        ChatTranscriptView(state, onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {}, turnTools = turnTools)
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun chat(vararg markdown: String) =
        show(ChatState(sessionId = "s", providerId = "claude", items = markdown.mapIndexed { i, it -> answer("a$i", it) }))

    private val inBlock = hasAnyAncestor(hasTestTag("chat-code-block"))

    private fun node(matcher: SemanticsMatcher): SemanticsNode = composeRule.onNode(matcher, useUnmergedTree = true).fetchSemanticsNode()

    private fun codeNode() = node(hasText("line-0001", substring = true) and inBlock)
    private fun top() = codeNode().positionInRoot.y
    private fun height() = codeNode().size.height
    private fun barBottom() = node(hasContentDescription("Copy") and inBlock).boundsInRoot.bottom

    /** The line under the bar, of [lines] that all take as many rows. */
    private fun reading(lines: Int) = (barBottom() - top()) / height() * lines

    private fun click(matcherText: String) {
        composeRule.onNodeWithText(matcherText, substring = true, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
    }

    private fun wrap() {
        composeRule.onNodeWithContentDescription(WRAP, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
    }

    private fun scrollBy(px: Float, list: SemanticsMatcher = hasTestTag("chat-transcript")) {
        composeRule.onNode(list, useUnmergedTree = true).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        composeRule.waitForIdle()
    }

    /** A finger pulls the chat down a little, which lets go of its end. */
    private fun letGo() {
        composeRule.onNodeWithTag("chat-transcript", useUnmergedTree = true).performTouchInput {
            swipe(center, center.copy(y = center.y + 200f), 600)
        }
        composeRule.waitForIdle()
    }

    /** Brings line [line] of [lines] under the bar. */
    private fun read(line: Int, lines: Int, list: SemanticsMatcher = hasTestTag("chat-transcript")) {
        repeat(3) {
            scrollBy((line - reading(lines)) * height() / lines, list)
        }
        assertEquals(line.toFloat(), reading(lines), 1f)
    }

    /** Opens the chat's one folded block and leaves it read mid-way, the chat's end let go of. */
    private fun open(markdown: String, after: Boolean = true) {
        if (after) chat(markdown, AFTER) else chat(markdown)
        if (after) {
            repeat(40) {
                if (composeRule.onAllNodes(hasText("Show ", substring = true) and inBlock, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) scrollBy(-2000f)
            }
        }
        click("Show ")
        letGo()
    }

    private fun assertStaysAbove(lines: Int) {
        val at = top()
        val tall = height()
        wrap()
        val grown = height() - tall
        assertTrue("did not wrap: $grown", grown > 0)
        // Every row the block gained is above the line read: the text goes up by exactly that.
        assertEquals((at - grown).toFloat(), top(), 2f)
        wrap()
        assertEquals(at, top(), 1f)
        assertTrue(lines > 0)
    }

    @Test
    fun rowsGainedAboveMoveTheTextUpByAsMuch() {
        open(fence("ts", code(400, long = 100)))
        read(200, 400)
        assertStaysAbove(400)
    }

    @Test
    fun theLineReadStaysWhenEveryLineWraps() {
        open(fence("ts", code(400, long = 400)))
        read(200, 400)
        val at = top()
        val line = reading(400)
        wrap()
        assertEquals(line, reading(400), 1f)
        wrap()
        assertEquals(at, top(), 1f)
    }

    @Test
    fun unwrappingNearTheEndKeepsTheLineThoughTheBlockEndsAboveTheOldOffset() {
        open(fence("ts", code(400, long = 400)))
        read(1, 400)
        scrollBy(-300f) // The block's top is on screen: wrapped here, nothing moves.
        wrap()
        read(380, 400)
        val line = reading(400)
        wrap()
        assertEquals(line, reading(400), 1f)
    }

    @Test
    fun aBarThatIsNotStuckMovesNothing_andNeitherDoesAFoldedBlock() {
        chat(fence("ts", code(400, long = 400)), AFTER)
        repeat(40) {
            if (composeRule.onAllNodes(hasText("Show ", substring = true) and inBlock, useUnmergedTree = true).fetchSemanticsNodes().isEmpty()) scrollBy(-2000f)
        }
        letGo()
        // Folded, its top on screen.
        scrollBy(top() - 400f)
        val folded = top()
        wrap()
        assertEquals(folded, top(), 0.5f)
        wrap()
        click("Show ")
        scrollBy(top() - 400f)
        val opened = top()
        wrap()
        assertEquals(opened, top(), 0.5f)
    }

    @Test
    fun aDiffKeepsItsLineToo() {
        open(fence("diff", code(400, long = 100, prefix = "+")))
        read(200, 400)
        assertStaysAbove(400)
    }

    @Test
    fun aShellBlockKeepsItsLineWrappedFromTheSheet() {
        open(fence("bash", code(400, long = 100, prefix = "echo ")))
        read(200, 400)
        if (!mobile) return assertStaysAbove(400)
        val at = top()
        val tall = height()
        composeRule.onNodeWithContentDescription("More actions", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        // The stand-in host draws its sheet under the block, off the screen: no finger reaches it.
        composeRule.onNodeWithText(WRAP).performSemanticsAction(SemanticsActions.OnClick)
        composeRule.waitForIdle()
        val grown = height() - tall
        assertTrue("did not wrap: $grown", grown > 0)
        assertEquals((at - grown).toFloat(), top(), 2f)
    }

    @Test
    fun atTheChatsEndTheLineStaysAndTheEndIsNotFollowed() {
        chat(fence("ts", code(400, long = 400)))
        click("Show ")
        val line = reading(400)
        wrap()
        assertEquals(line, reading(400), 1f)
        wrap()
        assertEquals(line, reading(400), 1f)
    }

    @Test
    fun whileTheReplyStreamsUnderTheBlockTheLineStays() {
        val live = listOf<ChatBlock>(ChatBlock.Text(fence("ts", code(400, long = 400)) + "\n\nand then"))
        show(ChatState(sessionId = "s", providerId = "claude", items = emptyList(), live = live, phase = SessionPhase.STREAMING, hasLoadedHistory = true))
        click("Show ")
        val line = reading(400)
        wrap()
        assertEquals(line, reading(400), 1f)
    }

    @Test
    fun readingPastTheLastLineTheButtonUnderItStaysPut() {
        open(fence("ts", code(400, long = 100)))
        read(400, 400)
        scrollBy(barBottom() - (top() + height()) + 20f)
        assertTrue("a row is still under the bar", top() + height() < barBottom())
        fun less() = node(hasText("Show less")).positionInRoot.y
        val at = less()
        wrap()
        assertEquals(at, less(), 2f)
        wrap()
        assertEquals(at, less(), 2f)
    }

    @Test
    fun twoPressesBeforeTheBlockIsDrawnAgainMoveNothing() {
        open(fence("ts", code(400, long = 400)))
        read(200, 400)
        val at = top()
        val press = composeRule.onNodeWithContentDescription(WRAP, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.OnClick].action!!
        composeRule.runOnUiThread {
            press()
            press()
        }
        composeRule.waitForIdle()
        assertEquals(at, top(), 0.5f)
    }

    @Test
    fun theHistoryViewKeepsTheLineToo() {
        val markdown = fence("ts", code(400, long = 100))
        val stamp = Instant.ofEpochSecond(1_700_000_000L)
        val messages = listOf(
            HistoryMessage("u1", HistoryMessage.Role.USER, "show it", emptyList(), stamp, turnId = "t1", turnN = 1),
            HistoryMessage("m1", HistoryMessage.Role.ASSISTANT, markdown, emptyList(), stamp, turnId = "t1", turnN = 1),
            HistoryMessage("m2", HistoryMessage.Role.ASSISTANT, AFTER, emptyList(), stamp, turnId = "t1", turnN = 1),
        )
        val history = HistoryWindowController(MainScope()) { query ->
            // The window's own page only: what comes after it never arrives.
            if (query !is TurnWindowQuery.Around) awaitCancellation()
            TurnWindowPage("s", listOf(WindowTurn("t1", 1, false)), messages, hasOlder = false, hasNewer = true, latestTurnId = "t9")
        }
        show(ChatState(sessionId = "s", providerId = "claude", hasLoadedHistory = true, items = listOf(answer("live", "live"))), ChatTurnTools("ppm", "http://host", { _, _, _ -> null }, history, {}))
        composeRule.runOnUiThread { runBlocking { history.open("t1") } }
        composeRule.waitForIdle()
        val list = hasContentDescription("Earlier turns")
        click("Show ")
        read(200, 400, list)
        assertStaysAbove(400)
    }

    @Test
    fun aLongBlockInAnOddFontScaleStaysOnItsLine() {
        org.robolectric.RuntimeEnvironment.setFontScale(1.15f)
        open(fence("ts", code(3000, long = 1500)))
        read(2000, 3000)
        assertStaysAbove(3000)
    }

    @Test
    fun timeOfOnePressOnAVeryLongBlock() {
        open(fence("ts", code(4000, long = 4000)))
        read(2000, 4000)
        val heights = mutableListOf(height())
        val times = (1..6).map {
            val from = System.nanoTime()
            wrap()
            val took = (System.nanoTime() - from) / 1_000_000
            heights += height()
            took
        }
        // Each press did draw the block the other way.
        assertTrue("heights $heights", heights.zipWithNext().all { (a, b) -> a != b })
        println("TIMING ${javaClass.simpleName} wrap/unwrap ms $times")
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xhdpi")
class ChatCodeBlockWrapTabletUiTest : ChatCodeBlockWrapUiTestBase(mobile = false)

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
class ChatCodeBlockWrapPhoneUiTest : ChatCodeBlockWrapUiTestBase(mobile = true)
