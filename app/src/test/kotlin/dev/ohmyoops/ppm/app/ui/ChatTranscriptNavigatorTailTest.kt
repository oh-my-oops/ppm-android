package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatTimeline
import dev.ohmyoops.ppm.chat.ChatTimelineBuild
import dev.ohmyoops.ppm.chat.ChatTimelineItem
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.chat.navigatorTailClearance
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.PromptCacheState
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.ChatState
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The message navigator floats over the foot of the transcript (`ChatScrollNav`), and the list used
 * to end 28 dp under its last item whatever lay beneath the button: on a phone the 44 dp puck sat
 * on the end of the last item once the list was scrolled to the bottom ("Idle 1h 11m. The prompt
 * cache has likely expired, so your **next** message…" read "so your [puck] message"). The room
 * under the last item has to take the button in, wherever the button lies over the text.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1100dp-h1200dp-xxhdpi")
class ChatTranscriptNavigatorTailTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(compose)

    private fun conversation(turns: Int): List<ChatItem> = (0 until turns).flatMap { i ->
        listOf(
            ChatItem("u$i", ChatItem.Role.USER, listOf(ChatBlock.Text("Question $i")), Instant.ofEpochSecond(1_700_000_000L + 2L * i)),
            ChatItem(
                "a$i",
                ChatItem.Role.ASSISTANT,
                listOf(ChatBlock.Text("Answer $i, long enough to take the full width of the column and wrap onto a second line on a phone.")),
                Instant.ofEpochSecond(1_700_000_001L + 2L * i),
            ),
        )
    }

    /** The reader scrolled all the way down. */
    private fun scrollToEnd() {
        repeat(6) { compose.onNodeWithTag("chat-transcript").performTouchInput { swipeUp() } }
        compose.waitForIdle()
    }

    private fun idleState(): ChatState {
        val longAgo = System.currentTimeMillis() - 71 * 60_000.0
        return ChatState(
            sessionId = "s",
            items = conversation(14),
            hasLoadedHistory = true,
            promptCache = PromptCacheState(ttlMs = 300_000.0, lastTurnEndedAt = longAgo, billedPrefixTokens = 700_000.0, contextTokens = 619_000.0),
        )
    }

    private fun lastReplyState(): ChatState = ChatState(sessionId = "s", items = conversation(14), hasLoadedHistory = true)

    private fun show(state: ChatState, mobile: Boolean, width: Dp, height: Dp) {
        compose.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Box(Modifier.size(width = width, height = height)) {
                    ChatTranscriptView(state, onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {})
                }
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
    }

    /**
     * The last item ends above the button. Vertical on purpose: how far a line runs along the row
     * depends on the font, and a notice that happens to be short must not hide the room it needs.
     */
    private fun clearOf(item: Rect, button: Rect) = item.bottom <= button.top + 1f

    @Test
    fun `a phone's puck never lies over the idle notice at the foot of the list`() {
        show(idleState(), mobile = true, width = 390.dp, height = 700.dp)
        scrollToEnd()
        compose.onNodeWithTag("chat-idle-cache-notice").assertIsDisplayed()
        val notice = compose.onNodeWithTag("chat-idle-cache-notice").fetchSemanticsNode().boundsInRoot
        val puck = compose.onNodeWithContentDescription("Navigate messages").fetchSemanticsNode().boundsInRoot
        assertTrue("the idle notice $notice is not above the puck $puck", clearOf(notice, puck))
    }

    @Test
    fun `a chat opens at its end with the last reply above the puck`() {
        show(lastReplyState(), mobile = true, width = 390.dp, height = 700.dp)
        val reply = compose.onNodeWithText("Answer 13", substring = true).fetchSemanticsNode().boundsInRoot
        val puck = compose.onNodeWithContentDescription("Navigate messages").fetchSemanticsNode().boundsInRoot
        assertTrue("the last reply $reply is not above the puck $puck", clearOf(reply, puck))
    }

    @Test
    fun `a phone's puck never lies over the last reply`() {
        show(lastReplyState(), mobile = true, width = 390.dp, height = 700.dp)
        scrollToEnd()
        val reply = compose.onNodeWithText("Answer 13", substring = true).fetchSemanticsNode().boundsInRoot
        val puck = compose.onNodeWithContentDescription("Navigate messages").fetchSemanticsNode().boundsInRoot
        assertTrue("the last reply $reply is not above the puck $puck", clearOf(reply, puck))
    }

    /** The assistant's decision set is a timeline row after every message, its Send buttons at its foot. */
    @Test
    fun `a phone's puck never lies over the buttons of a last timeline row`() {
        val row = ChatTimelineItem("decision-set", Long.MAX_VALUE, keep = true) {
            Box(Modifier.fillMaxWidth().height(40.dp).testTag("row-buttons"))
        }
        val timeline = ChatTimeline(build = { ChatTimelineBuild(listOf(row), emptySet()) }, manualPaging = true)
        compose.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                Box(Modifier.size(width = 390.dp, height = 700.dp)) {
                    ChatTranscriptView(lastReplyState(), onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {}, timeline = timeline)
                }
            }
        }
        repeat(3) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
        }
        scrollToEnd()
        val buttons = compose.onNodeWithTag("row-buttons").fetchSemanticsNode().boundsInRoot
        val puck = compose.onNodeWithContentDescription("Navigate messages").fetchSemanticsNode().boundsInRoot
        assertTrue("the buttons $buttons are not above the puck $puck", clearOf(buttons, puck))
    }

    @Test
    fun `a narrow tablet pane's open navigator never lies over the last reply`() {
        show(lastReplyState(), mobile = false, width = 600.dp, height = 700.dp)
        scrollToEnd()
        val reply = compose.onNodeWithText("Answer 13", substring = true).fetchSemanticsNode().boundsInRoot
        val navigator = compose.onNodeWithTag("chat-scroll-navigator").fetchSemanticsNode().boundsInRoot
        assertTrue("the last reply $reply is not above the navigator $navigator", clearOf(reply, navigator))
    }

    @Test
    fun `a wide tablet pane keeps the tail it had, the navigator standing in the margin`() {
        assertEquals(
            0.dp,
            navigatorTailClearance(mobile = false, alwaysOpen = true, horizontalPadding = 170.dp, overlappedByFooter = true),
        )
    }

    @Test
    fun `a phone keeps its puck's 44 dp and the 12 dp it floats above the list's edge`() {
        assertEquals(
            56.dp,
            navigatorTailClearance(mobile = true, alwaysOpen = false, horizontalPadding = 16.dp, overlappedByFooter = false),
        )
    }
}
