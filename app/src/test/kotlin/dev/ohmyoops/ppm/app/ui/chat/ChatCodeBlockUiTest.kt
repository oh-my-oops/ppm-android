package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.ui.test.onNodeWithTag
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.graphics.asAndroidBitmap
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.ui.shellCodeActions
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatTabs
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.chat.CodeBlockHost
import dev.ohmyoops.ppm.chat.LocalChatTabs
import dev.ohmyoops.ppm.chat.LocalCodeBlockHost
import dev.ohmyoops.ppm.chat.LocalShellCodeActions
import dev.ohmyoops.ppm.chat.LocalTurnChanges
import dev.ohmyoops.ppm.chat.MarkdownContent
import dev.ohmyoops.ppm.chat.MarkdownView
import dev.ohmyoops.ppm.state.workspace.SourceLine
import dev.ohmyoops.ppm.chat.TurnChangesHost
import dev.ohmyoops.ppm.client.ShellRunResult
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.ChatState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

private const val F = "```"

private fun fence(info: String, code: String) = "$F$info\n$code\n$F"

private fun numbered(n: Int) = (1..n).joinToString("\n") { "line-%03d".format(it) }

/** A chat's code block with its bar (ppm/286), as `code-block.test.tsx` checks on the web. */
abstract class ChatCodeBlockUiTestBase(private val mobile: Boolean) {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val cap = if (mobile) 14 else 20
    private val typed = mutableListOf<String>()
    private val opened = mutableListOf<String>()
    private val runner: suspend (String) -> ShellRunResult = { awaitCancellation() }

    private var text by mutableStateOf("")
    private var streaming by mutableStateOf(false)
    private var shown by mutableStateOf(true)
    private var chat by mutableStateOf("tab-1")

    private val tabs = object : ChatTabs {
        override fun openFile(path: String) = Unit
        override fun openDiff(path: String, original: String, modified: String) = Unit
        override fun openToolFile(tool: String, path: String, line: Int?) = Unit
        override fun openFileOrSearch(path: String, line: SourceLine?) {
            opened += path
        }
    }

    private fun show(markdown: String, streaming: Boolean = false, sheet: Boolean = true, files: Boolean = true, chatMarkdown: Boolean = true) {
        text = markdown
        this.streaming = streaming
        val host = TurnChangesHost(changes = null, openReview = {}, sheet = { _, content -> Column(Modifier.testTag("sheet")) { content(0.dp) } })
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(
                    LocalShellCodeActions provides shellCodeActions("ppm", false, { typed += it }, runner),
                    LocalChatTabs provides tabs,
                    LocalCodeBlockHost provides CodeBlockHost(chat, files),
                    LocalTurnChanges provides if (sheet) host else null,
                ) {
                    Box(Modifier.width(360.dp)) {
                        if (shown) {
                            if (chatMarkdown) MarkdownContent(text, streaming = this@ChatCodeBlockUiTestBase.streaming) else MarkdownView(text)
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun count(title: String) = composeRule.onAllNodesWithContentDescription(title, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun button(title: String) = composeRule.onNodeWithContentDescription(title, useUnmergedTree = true)

    private fun texts(part: String) = composeRule.onAllNodesWithText(part, substring = true, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun shows(part: String) = composeRule.drawnText().let { assertTrue("not shown: $part in\n$it", part in it) }

    private fun hides(part: String) = composeRule.drawnText().let { assertFalse("shown: $part in\n$it", part in it) }

    private fun press(label: String) {
        composeRule.onNodeWithText(label, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
    }

    private fun clipboard(): String {
        val manager = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        return manager.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
    }

    private val more = if (mobile) 40 - 14 else 40 - 20

    @Test
    fun theBarNamesTheLanguageElsePlainText() {
        show(fence("ts", "const a = 1") + "\n\n" + fence("", "a note"))
        shows("TypeScript")
        shows("Plain text")
        assertEquals(2, count("Copy"))
    }

    @Test
    fun aNamedFileOpensOnATap() {
        show(fence("ts:src/a.ts", "const a = 1"))
        press("src/a.ts")
        assertEquals(listOf("src/a.ts"), opened)
        shows("const a = 1")
    }

    @Test
    fun theAssistantsChatNamesTheFileButDoesNotOpenIt() {
        show(fence("src/a.ts", "const a = 1"), files = false)
        press("src/a.ts")
        assertEquals(emptyList<String>(), opened)
    }

    @Test
    fun aShellBlockNamingItsFileStillRuns_alsoWithoutRawHtml() {
        show(fence("bash:scripts/x.sh", "git status"))
        shows("scripts/x.sh")
        assertEquals(1, count("Run (output below)"))
    }

    @Test
    fun aDoneShellBlocksButtons() {
        show(fence("bash", "git status"))
        assertEquals(1, count("Run (output below)"))
        assertEquals(1, count("Copy"))
        if (mobile) {
            assertEquals(0, count("Run in terminal"))
            assertEquals(0, count("Send to terminal"))
            button("More actions").performClick()
            composeRule.waitForIdle()
            listOf("Copy", "Run (output below)", "Run in terminal", "Send to terminal").forEach {
                composeRule.onNode(hasText(it) and hasAnyAncestor(hasTestTag("sheet")), useUnmergedTree = true).assertExists()
            }
            press("Send to terminal")
        } else {
            assertEquals(1, count("Run in terminal"))
            assertEquals(0, count("More actions"))
            button("Send to terminal").performClick()
            composeRule.waitForIdle()
        }
        // Typed, and left for the person's Enter.
        assertEquals(listOf("git status"), typed)
    }

    @Test
    fun withNoSheetEveryButtonIsOnTheBar() {
        show(fence("bash", "git status"), sheet = false)
        assertEquals(0, count("More actions"))
        assertEquals(1, count("Run (output below)"))
        assertEquals(1, count("Run in terminal"))
        assertEquals(1, count("Send to terminal"))
        assertEquals(1, count("Copy"))
    }

    @Test
    fun whileStreamingAShellBlockSendsButDoesNotRun() {
        show(fence("bash", "git status"), streaming = true, sheet = false)
        assertEquals(1, count("Send to terminal"))
        assertEquals(0, count("Run (output below)"))
        assertEquals(0, count("Run in terminal"))
    }

    @Test
    fun aBlockThatIsNotACommandOffersCopyOnly() {
        show(fence("python", "print(1)"))
        assertEquals(1, count("Copy"))
        assertEquals(0, count("Send to terminal"))
        assertEquals(0, count("Run (output below)"))
        assertEquals(0, count("More actions"))
        assertEquals(0, count("Wrap long lines"))
    }

    @Test
    fun everyBarButtonIsAtLeast44dp() {
        show(fence("bash", "git status"), sheet = false)
        for (title in listOf("Run (output below)", "Run in terminal", "Send to terminal", "Copy")) {
            val bounds = button(title).getBoundsInRoot()
            assertTrue("$title ${bounds.width} x ${bounds.height}", bounds.width >= 43.9.dp && bounds.height >= 43.9.dp)
        }
    }

    @Test
    fun aLongBlockFoldsAndOpensAgain() {
        show(fence("ts", numbered(40)))
        shows("line-001")
        shows("line-%03d".format(cap))
        hides("line-%03d".format(cap + 1))
        press("Show $more more lines")
        shows("line-040")
        press("Show less")
        hides("line-040")
    }

    @Test
    fun aShortBlockHasNothingToFold() {
        show(fence("ts", numbered(cap)))
        assertEquals(0, texts("more line"))
        shows("line-%03d".format(cap))
    }

    @Test
    fun aHugeFoldedBlockLaysOutOnlyWhatItShows() {
        show(fence("", numbered(400)))
        shows("line-%03d".format(cap))
        hides("line-%03d".format(cap + 1))
        hides("line-400")
    }

    @Test
    fun aFoldedBlockBeingWrittenFollowsItsLastLineAndOffersNothingToPress() {
        show("${F}ts\n" + numbered(40), streaming = true)
        shows("line-040")
        hides("line-001")
        assertEquals(0, texts("more line"))
        // Its fence closes and the reply goes on: the block folds from the top again.
        text = fence("ts", numbered(40)) + "\n\nand"
        composeRule.waitForIdle()
        shows("line-001")
        hides("line-040")
        assertEquals(1, texts("Show $more more lines"))
    }

    @Test
    fun whatTheReaderOpenedStaysOpenWhenTheMessageIsDrawnAgain() {
        show(fence("ts", numbered(40) + "\n// remembered $mobile"))
        press("Show ${more + 1} more lines")
        shown = false
        composeRule.waitForIdle()
        shown = true
        composeRule.waitForIdle()
        shows("line-040")
        shows("Show less")
        // The same text in another chat is its own block.
        shown = false
        composeRule.waitForIdle()
        chat = "tab-2"
        shown = true
        composeRule.waitForIdle()
        hides("line-040")
    }

    @Test
    fun finishingTheReplyKeepsABlocksHeight() {
        // A long folded block (its button appears where a place was held), then a shell block (Run
        // appears). Colours arriving is not tested: Robolectric has no JavaScript sandbox.
        show("${F}ts\n" + numbered(40), streaming = true)
        fun height() = composeRule.onNodeWithTag("chat-code-block", useUnmergedTree = true).getBoundsInRoot().let { it.bottom - it.top }
        fun finish(markdown: String) {
            text = markdown
            streaming = false
            composeRule.waitForIdle()
        }
        assertEquals(0, texts("more line"))
        val folded = height()
        finish(fence("ts", numbered(40)))
        assertEquals(1, texts("Show $more more lines"))
        assertEquals(folded, height())
        streaming = true
        text = fence("bash", "git status")
        composeRule.waitForIdle()
        assertEquals(0, count("Run (output below)"))
        val shell = height()
        finish(text)
        assertEquals(1, count("Run (output below)"))
        assertEquals(shell, height())
    }

    @Test
    fun aDiffCountsItsLinesAndCopiesTheSigns() {
        val diff = " keep\n-old line\n+new line\n+one more"
        show(fence("diff", diff))
        shows("Diff")
        shows("+2")
        shows("\u22121")
        shows("keep\nold line\nnew line\none more")
        hides("+new line")
        button("Copy").performClick()
        composeRule.waitForIdle()
        assertEquals(diff, clipboard())
    }

    @Test
    fun aLineTooLongOffersWrap() {
        // Robolectric measures a glyph one pixel wide, so the line is long in characters.
        show(fence("ts", "const long = \"" + "x".repeat(3_000) + "\""))
        assertEquals(1, count("Wrap long lines"))
        button("Wrap long lines").performClick()
        composeRule.waitForIdle()
        // Wrapped, it stays offered, to take the wrap back.
        assertEquals(1, count("Wrap long lines"))
    }

    @Test
    fun otherMarkdownKeepsThePlainBlock() {
        show(fence("ts:src/a.ts", numbered(40)), chatMarkdown = false)
        hides("src/a.ts")
        shows("line-040")
        assertEquals(0, texts("more line"))
    }

    @Test
    fun showLessFromFarDownABlockBringsItsTopBack() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                LazyColumn(Modifier.width(360.dp).height(600.dp)) {
                    item { MarkdownContent(fence("ts", numbered(400) + "\n// far $mobile")) }
                    item { Spacer(Modifier.height(900.dp)) }
                }
            }
        }
        composeRule.waitForIdle()
        press("Show ${401 - cap} more lines")
        composeRule.onNodeWithText("Show less", useUnmergedTree = true).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("TypeScript", useUnmergedTree = true).assertIsDisplayed()
    }

    @OptIn(InternalComposeTracingApi::class)
    @Test
    fun anOpenedBlocksBarStaysInViewAndScrollingComposesNothing() {
        val list = LazyListState()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                LazyColumn(Modifier.width(360.dp).height(600.dp).testTag("list"), list) {
                    item { MarkdownContent(fence("ts", numbered(400) + "\n// stick $mobile")) }
                    item { Spacer(Modifier.height(900.dp)) }
                }
            }
        }
        composeRule.waitForIdle()
        press("Show ${401 - cap} more lines")
        fun name() = composeRule.onNodeWithText("TypeScript", useUnmergedTree = true).assertIsDisplayed().getBoundsInRoot().top
        // Where the bar's name stands in a block at rest: under the block's 1dp border.
        val atRest = name() - composeRule.onNodeWithTag("chat-code-block", useUnmergedTree = true).getBoundsInRoot().top
        composeRule.runOnIdle { runBlocking { list.scrollToItem(0, 1_500) } }
        composeRule.waitForIdle()
        val listTop = composeRule.onNodeWithTag("list").getBoundsInRoot().top
        // Stuck, no border is above the bar: it stands at the very top, with no row of code over it.
        fun assertAtTheTop() = assertEquals((atRest - 1.dp).value, (name() - listTop).value, 0.5f)
        assertAtTheTop()

        var composed = 0
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if ("ChatCodeBlock" in info || "CodeBlockView" in info) composed++
            }
            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
        try {
            repeat(5) {
                composeRule.runOnIdle { runBlocking { list.scrollBy(200f) } }
                composeRule.waitForIdle()
            }
        } finally {
            Composer.setTracer(null)
        }
        assertEquals(0, composed)
        assertAtTheTop()
    }

    @Test
    fun theWholeAnswersCopyKeepsTheFoldedLines() {
        val answer = fence("ts", numbered(60))
        val item = ChatItem("a1", ChatItem.Role.ASSISTANT, listOf(ChatBlock.Text(answer)), Instant.ofEpochSecond(1_700_000_000L))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Box(Modifier.width(360.dp).height(700.dp)) {
                    ChatTranscriptView(ChatState(sessionId = "s", providerId = "claude", items = listOf(item)), onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {})
                }
            }
        }
        composeRule.waitForIdle()
        // The message bar's Copy, a label on a tablet and an icon's name on a phone; not a block's own.
        composeRule.onNode((hasText("Copy") or hasContentDescription("Copy")) and !hasAnyAncestor(hasTestTag("chat-code-block")) and hasClickAction()).performClick()
        composeRule.waitForIdle()
        assertEquals(answer, clipboard())
    }
}

/** The colours a diff paints behind its text, read off the screen: needs real glyphs and pixels. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
class ChatCodeBlockDiffWrapTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test
    fun aWrappedAddedLineIsColouredOnEveryRowItTakesAndSignedOnce() {
        val added = "word ".repeat(80).trim()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                Box(Modifier.width(360.dp)) { MarkdownContent("$F" + "diff\n before\n+$added\n after\n$F") }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Wrap long lines", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        val block = composeRule.onNodeWithTag("chat-code-block", useUnmergedTree = true)
        val code = composeRule.onNodeWithText("before", substring = true, useUnmergedTree = true)
        // The text a selection copies: no sign in it.
        code.assertTextEquals("before\n$added\nafter")
        val image = block.captureToImage().asAndroidBitmap()
        val at = block.fetchSemanticsNode().boundsInRoot
        val text = code.fetchSemanticsNode().boundsInRoot
        val top = (text.top - at.top).toInt()
        val bottom = (text.bottom - at.top).toInt()
        val row = 40 // 20sp at xhdpi.
        val card = image.getPixel(image.width - 8, top + row / 2)
        // Right of the text: the added line's colour, unbroken, as tall as the rows it wrapped to.
        val coloured = (top until bottom).filter { image.getPixel(image.width - 8, it) != card }
        val expected = bottom - top - 2 * row
        assertTrue("the line did not wrap: $expected px", expected >= 3 * row)
        assertTrue("coloured $coloured, expected $expected px", kotlin.math.abs(coloured.size - expected) <= 2)
        assertEquals(coloured.size, coloured.last() - coloured.first() + 1)
        val colour = image.getPixel(image.width - 8, coloured[coloured.size / 2])
        // The gutter: the same colour all the way down, and the sign beside the first row only.
        for (y in coloured.drop(2).dropLast(2)) assertEquals("gutter at $y", colour, image.getPixel(4, y))
        val textLeft = (text.left - at.left).toInt()
        val signed = coloured.drop(2).dropLast(2).filter { y -> (6 until textLeft - 2).any { x -> image.getPixel(x, y) != colour } }
        assertTrue("no sign", signed.isNotEmpty())
        assertTrue("sign on rows $signed", signed.all { it < coloured.first() + row })
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xhdpi")
class ChatCodeBlockTabletUiTest : ChatCodeBlockUiTestBase(mobile = false)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
class ChatCodeBlockPhoneUiTest : ChatCodeBlockUiTestBase(mobile = true)
