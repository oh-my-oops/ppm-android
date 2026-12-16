package dev.ohmyoops.ppm.app.ui.chat

import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteractionCollection
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.ui.files.installBlankFileIcons
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.chat.ChatTurnTools
import dev.ohmyoops.ppm.client.TurnWindowPage
import dev.ohmyoops.ppm.client.WindowTurn
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.HistoryMessage
import dev.ohmyoops.ppm.protocol.SessionBookmark
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.ChatJumpRequest
import dev.ohmyoops.ppm.state.ChatState
import dev.ohmyoops.ppm.state.HistoryWindowController
import dev.ohmyoops.ppm.state.SessionBookmarks
import dev.ohmyoops.ppm.state.SessionBookmarksBackend
import dev.ohmyoops.ppm.state.monotonicMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

/** Bookmark under a turn's last answer (ppm/181, tests/web/answer-bookmark.test.tsx), on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
class PhoneAnswerBookmarkUiTest : AnswerBookmarkUiTest(mobile = true)

/** The same on a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xxhdpi")
class TabletAnswerBookmarkUiTest : AnswerBookmarkUiTest(mobile = false)

abstract class AnswerBookmarkUiTest(private val mobile: Boolean) {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Before
    fun setUp() {
        installBlankFileIcons()
    }

    private val sid = "0f8e2a4c-1111-4000-8000-000000000001"
    private val at = Instant.parse("2026-12-16T07:00:00Z")

    private fun user(id: String, text: String, turnId: String? = null, turnN: Int? = null, sdkUuid: String? = null, notPrompt: Boolean = false) =
        ChatItem(id, ChatItem.Role.USER, listOf(ChatBlock.Text(text)), at, sdkUuid = sdkUuid, turnId = turnId, turnN = turnN, notPrompt = notPrompt)

    private fun answer(id: String, text: String, turnId: String? = null, turnN: Int? = null, sdkUuid: String? = null) =
        ChatItem(id, ChatItem.Role.ASSISTANT, listOf(ChatBlock.Text(text)), at, sdkUuid = sdkUuid, turnId = turnId, turnN = turnN)

    /** The server's bookmarks, and every change asked of it in order. */
    private class FakeBookmarks : SessionBookmarksBackend {
        val saved = mutableListOf<SessionBookmark>()
        val calls = mutableListOf<String>()
        override suspend fun list(project: String, sessionId: String): List<SessionBookmark> = saved.toList()
        override suspend fun put(project: String, sessionId: String, turnId: String, turnN: Int?, label: String): List<SessionBookmark> {
            calls += "PUT $sessionId $turnId $turnN $label"
            saved.removeAll { it.turnId == turnId }
            saved += SessionBookmark(turnId, turnN, label, "now")
            return saved.toList()
        }
        override suspend fun delete(project: String, sessionId: String, turnId: String): List<SessionBookmark> {
            calls += "DELETE $sessionId $turnId"
            saved.removeAll { it.turnId == turnId }
            return saved.toList()
        }
    }

    private val fake = FakeBookmarks()
    private val store = SessionBookmarks({ fake }, CoroutineScope(Dispatchers.Main))

    /** The record uuids asked of the server's turn index, and what it answers for each. */
    private val resolved = mutableListOf<String>()
    private val index = mutableMapOf<String, String>()

    private fun tools(fetch: suspend (dev.ohmyoops.ppm.client.TurnWindowQuery) -> TurnWindowPage = { error("no window") }) = ChatTurnTools(
        projectName = "ppm",
        origin = "http://localhost:8080",
        resolveTurnId = { _, _, uuid -> resolved += uuid; index[uuid] },
        history = HistoryWindowController(CoroutineScope(Dispatchers.Main), fetch),
        toast = {},
        bookmarks = store,
    )

    private fun show(state: ChatState, turnTools: ChatTurnTools = tools()) {
        var shown by mutableStateOf(state)
        current = { shown = it }
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                ChatTranscriptView(shown, onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {}, turnTools = turnTools)
            }
        }
        settle()
    }

    private var current: (ChatState) -> Unit = {}

    /** Lets the bookmark calls and a waiting button's polls run. */
    private fun settle(millis: Long = 0) {
        composeRule.waitForIdle()
        if (millis > 0) {
            composeRule.mainClock.advanceTimeBy(millis)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        }
        composeRule.waitForIdle()
    }

    /** Every button so labelled, top to bottom: its icon alone on a phone, named for the reader. */
    private fun buttons(label: String): SemanticsNodeInteractionCollection =
        if (mobile) composeRule.onAllNodesWithContentDescription(label) else composeRule.onAllNodesWithText(label)

    private fun count(label: String) = buttons(label).fetchSemanticsNodes().size

    private fun boundsOf(label: String) = buttons(label).fetchSemanticsNodes().map { it.boundsInRoot }.sortedBy { it.top }

    private fun textBounds(text: String): Rect =
        composeRule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().first().boundsInRoot

    private fun click(label: String, nth: Int) {
        val nodes = buttons(label)
        val order = nodes.fetchSemanticsNodes().withIndex().sortedBy { it.value.boundsInRoot.top }.map { it.index }
        nodes[order[nth]].performClick()
        settle()
    }

    @Test
    fun onlyTheTurnsLastAnswer_getsOne_andItSharesTheUserButtonsMark() {
        val tid = "turn-0001"
        show(
            ChatState(
                sessionId = sid, providerId = "claude",
                items = listOf(
                    user("u1", "Explain React memo\nwith an example", tid, 1),
                    answer("a1", "Launching the example", tid, 1),
                    user("note", "<task-notification><status>completed</status></task-notification>", tid, 1, notPrompt = true),
                    answer("a2", "Here is the final explanation.", tid, 1),
                ),
            ),
        )
        // The prompt's and the last answer's; the answer before the notification ends no turn of its own.
        assertEquals(2, count("Bookmark"))
        val (userButton, answerButton) = boundsOf("Bookmark")
        assertTrue("the prompt's sits above the first answer", userButton.bottom <= textBounds("Launching the example").top)
        assertTrue("the answer's sits under the last answer", answerButton.top >= textBounds("Here is the final explanation.").bottom)

        click("Bookmark", 1)
        assertEquals(listOf("PUT $sid $tid 1 Explain React memo"), fake.calls)
        assertEquals(2, count("Bookmarked"))
        click("Bookmarked", 0)
        assertEquals("DELETE $sid $tid", fake.calls.last())
        assertEquals(2, count("Bookmark"))
        // The other way round: saved from the prompt, removed from the answer.
        click("Bookmark", 0)
        assertEquals(2, count("Bookmarked"))
        click("Bookmarked", 1)
        assertEquals(0, count("Bookmarked"))
        assertEquals(2, count("Bookmark"))
    }

    @Test
    fun aCodexSteeredTurn_isLabelledWithItsOpeningPrompt_fromEitherBar() {
        val tid = "turn-codex-01"
        show(
            ChatState(
                sessionId = sid, providerId = "codex",
                items = listOf(
                    user("u1", "Fix login flow", tid, 2),
                    answer("a1", "Checking login...", tid, 2),
                    user("u2", "And check logout too", tid, 2),
                    answer("a2", "Fixed both login and logout.", tid, 2),
                ),
            ),
        )
        // The opening prompt, the steered one and the turn's last answer: none on the answer cut by the steer.
        assertEquals(3, count("Bookmark"))
        assertTrue(boundsOf("Bookmark")[2].top >= textBounds("Fixed both login and logout.").bottom)
        // Saved from the steered message: still the turn's opening prompt.
        click("Bookmark", 1)
        assertEquals(listOf("PUT $sid $tid 2 Fix login flow"), fake.calls)
        assertEquals(3, count("Bookmarked"))
        click("Bookmarked", 2)
        assertEquals(3, count("Bookmark"))
        click("Bookmark", 2)
        assertEquals("PUT $sid $tid 2 Fix login flow", fake.calls.last())
    }

    @Test
    fun aTurnWhosePromptIsNotKnown_hasNone() {
        // An answer of another turn than the prompt above it never borrows that prompt.
        show(
            ChatState(
                sessionId = sid, providerId = "claude",
                items = listOf(user("u1", "Old prompt", "turn-0001", 1), answer("a1", "Old turn answer", "turn-0001", 1), answer("a2", "New turn answer", "turn-0002", 2)),
            ),
        )
        assertEquals(1, count("Bookmark"))
        assertTrue(boundsOf("Bookmark")[0].bottom <= textBounds("Old turn answer").top)
    }

    @Test
    fun aListThatOpensMidTurn_hasNoneUntilThePromptIsKnown() {
        show(ChatState(sessionId = sid, providerId = "claude", items = listOf(answer("a5", "Answer headline\nMore details below", "turn-0005", 5))))
        assertEquals(0, count("Bookmark"))
    }

    @Test
    fun aHistoryWindowOpeningMidTurn_takesThePromptTheLiveChatHasForIt() {
        val t5 = "7a1b9c3d-2222-4000-8000-000000000005"
        val t9 = "7a1b9c3d-2222-4000-8000-000000000009"
        fun msg(id: String, role: HistoryMessage.Role, text: String, turnId: String, n: Int) = HistoryMessage(id, role, text, emptyList(), at, turnId = turnId, turnN = n)
        // The window opens on turn 6 with the end of turn 5 above it, whose prompt only the live chat holds.
        val page = TurnWindowPage(
            sessionId = sid,
            turns = listOf(WindowTurn(t5, 5, false), WindowTurn(t9, 6, false)),
            messages = listOf(
                msg("w-a5", HistoryMessage.Role.ASSISTANT, "Turn five's answer", t5, 5),
                msg("w-u9", HistoryMessage.Role.USER, "Later question", t9, 6),
                msg("w-a9", HistoryMessage.Role.ASSISTANT, "Later answer", t9, 6),
            ),
            hasOlder = false,
            hasNewer = true,
            latestTurnId = "7a1b9c3d-2222-4000-8000-00000000000f",
        )
        var jump by mutableStateOf<ChatJumpRequest?>(null)
        val state = ChatState(sessionId = sid, providerId = "claude", items = listOf(user("u5", "Original prompt for turn 5\nsecond line", t5, 5)), hasLoadedHistory = true)
        val turnTools = tools(fetch = { page })
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                ChatTranscriptView(
                    state, onRespond = { _, _, _ -> }, onLoadEarlier = {}, onReload = {},
                    jumpRequest = jump, onJumpTaken = { if (jump === it) jump = null }, turnTools = turnTools,
                )
            }
        }
        settle()
        jump = ChatJumpRequest(sid, null, null, monotonicMillis(), turnId = t9)
        composeRule.waitUntil(3_000) { composeRule.onAllNodesWithTag("history-window").fetchSemanticsNodes().isNotEmpty() }
        settle()
        val inWindow = hasAnyAncestor(hasTestTag("history-window"))
        val label = if (mobile) hasContentDescription("Bookmark") else hasText("Bookmark")
        val windowButtons = composeRule.onAllNodes(label and inWindow)
        // Turn five's answer (its prompt from the live chat), turn six's prompt and its answer.
        assertEquals(3, windowButtons.fetchSemanticsNodes().size)
        val top = windowButtons.fetchSemanticsNodes().withIndex().minBy { it.value.boundsInRoot.top }.index
        assertTrue(windowButtons[top].fetchSemanticsNode().boundsInRoot.top >= textBounds("Turn five's answer").bottom)
        windowButtons[top].performClick()
        settle()
        assertEquals(listOf("PUT $sid $t5 5 Original prompt for turn 5"), fake.calls)
    }

    @Test
    fun aTurnFoundByTheRecordUuid_marksBothButtons_andIsNotAskedForAgain() {
        index["sdk-u-only"] = "turn-uuid-only"
        val items = listOf(user("u-uuid-only", "Prompt without clientId", sdkUuid = "sdk-u-only"), answer("a-uuid-only", "Answer without clientId", sdkUuid = "sdk-a-only"))
        val turnTools = tools()
        show(ChatState(sessionId = sid, providerId = "claude", items = items), turnTools)
        assertEquals(2, count("Bookmark"))
        click("Bookmark", 1)
        assertEquals(listOf("sdk-u-only"), resolved)
        assertEquals(listOf("PUT $sid turn-uuid-only null Prompt without clientId"), fake.calls)
        assertEquals(2, count("Bookmarked"))
        click("Bookmarked", 0)
        assertEquals("DELETE $sid turn-uuid-only", fake.calls.last())
        assertEquals("the prompt's button knew the turn already", listOf("sdk-u-only"), resolved)
        assertEquals(2, count("Bookmark"))
        // The same record uuid in another session is another turn.
        index["sdk-u-only"] = "turn-other-sess"
        current(ChatState(sessionId = "other-session", providerId = "claude", items = items))
        settle()
        click("Bookmark", 1)
        assertEquals("PUT other-session turn-other-sess null Prompt without clientId", fake.calls.last())
    }

    @Test
    fun aLiveTurnWaitsForItsId_andMarksBothOnceTheServerBindsIt() {
        val items = listOf(user("client-live-1", "Live prompt text"), answer("final-live", "Live answer text"))
        show(ChatState(sessionId = sid, providerId = "codex", items = items))
        click("Bookmark", 1)
        assertTrue("nothing saved while the turn's id is not known", fake.calls.isEmpty())
        // `turn_started` names the turn the message this device sent opened.
        current(ChatState(sessionId = sid, providerId = "codex", items = items, turnBindings = mapOf("client-live-1" to "turn-live-01")))
        settle(millis = 400)
        assertEquals(listOf("PUT $sid turn-live-01 null Live prompt text"), fake.calls)
        assertEquals(2, count("Bookmarked"))
    }

    @Test
    fun aLiveTurnFoundByTheAnswersUuid_marksThePromptsButtonToo() {
        index["sdk-a-99"] = "turn-uuid-99"
        show(ChatState(sessionId = sid, providerId = "claude", items = listOf(user("client-uuid-99", "Prompt via uuid"), answer("final-uuid", "Answer via uuid", sdkUuid = "sdk-a-99"))))
        click("Bookmark", 1)
        assertEquals(listOf("PUT $sid turn-uuid-99 null Prompt via uuid"), fake.calls)
        assertEquals(2, count("Bookmarked"))
    }

    @Test
    fun noneWhereThePromptsButtonIsNotShown() {
        val turn = listOf(user("u1", "Hello", "turn-0001", 1), answer("a1", "Hi there", "turn-0001", 1))
        show(ChatState(sessionId = null, providerId = "claude", items = turn))
        assertEquals("no session yet", 0, count("Bookmark"))
        current(ChatState(sessionId = sid, providerId = "antigravity", items = turn))
        settle()
        assertEquals("another provider", 0, count("Bookmark"))
        // An answer still streaming ends no turn yet.
        current(ChatState(sessionId = sid, providerId = "claude", items = listOf(user("u1", "Hello", "turn-0001", 1), answer("s1", "Typing...")), phase = dev.ohmyoops.ppm.protocol.SessionPhase.STREAMING))
        settle()
        assertEquals(1, count("Bookmark"))
        current(ChatState(sessionId = sid, providerId = "claude", items = listOf(answer("a-orphan", "Unattached notice"))))
        settle()
        assertEquals("an answer of no known turn", 0, count("Bookmark"))
    }
}
