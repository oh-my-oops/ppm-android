package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.HistoryMessage
import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** The answer-side Bookmark's place and label (`turnBookmarkPlan`, tests/web/answer-bookmark.test.tsx). */
class TurnBookmarksTest {
    private val at = Instant.parse("2026-12-16T07:00:00Z")

    private fun user(id: String, text: String, turnId: String? = null, turnN: Int? = null, sdkUuid: String? = null, notPrompt: Boolean = false) =
        ChatItem(id, ChatItem.Role.USER, listOf(ChatBlock.Text(text)), at, sdkUuid = sdkUuid, turnId = turnId, turnN = turnN, notPrompt = notPrompt)

    private fun answer(id: String, text: String, turnId: String? = null, turnN: Int? = null, sdkUuid: String? = null, synthetic: Boolean = false) =
        ChatItem(id, ChatItem.Role.ASSISTANT, listOf(ChatBlock.Text(text)), at, sdkUuid = sdkUuid, turnId = turnId, turnN = turnN, synthetic = synthetic)

    private fun system(id: String, text: String) = ChatItem(id, ChatItem.Role.SYSTEM, listOf(ChatBlock.Text(text)), at)

    private fun plan(items: List<ChatItem>, bindings: Map<String, String> = emptyMap(), known: Map<String, String> = emptyMap()) =
        TurnBookmarks.plan(items, { TurnIdResolver.known(it, bindings) }, known)

    private fun target(owner: ChatItem?, prompt: String) = TurnBookmarks.Target(owner, prompt)

    @Test
    fun onlyEachTurnsLastAnswer_getsItsOpeningPrompt() {
        val u1 = user("u1", "First prompt", "turn-0001", 1)
        val u2 = user("u2", "Second prompt", "turn-0002", 2)
        val p = plan(listOf(u1, answer("a1", "Step 1", "turn-0001", 1), answer("a2", "Final answer 1", "turn-0001", 1), u2, answer("a3", "Final answer 2", "turn-0002", 2)))
        assertEquals(mapOf(2 to target(u1, "First prompt"), 4 to target(u2, "Second prompt")), p.assistantTargets)
        assertEquals(emptyMap<Int, Any>(), p.steeredUserPrompt)
    }

    @Test
    fun aTaskNotificationOrANoticeMidTurn_keepsOneButtonOnTheLastAnswer() {
        val u1 = user("u1", "Run the build", "turn-0001", 1)
        val items = listOf(
            u1,
            answer("a1", "Starting...", "turn-0001", 1),
            user("u-sys", "<task-notification><status>completed</status></task-notification>", "turn-0001", 1, notPrompt = true),
            system("sys-1", "Context compacted here"),
            answer("a2", "All done", "turn-0001", 1),
        )
        assertEquals(mapOf(4 to target(u1, "Run the build")), plan(items).assistantTargets)
    }

    @Test
    fun aTaskNotificationTheServerDidNotFlag_isStillNoPrompt() {
        val u1 = user("u1", "Run the build", "turn-0001", 1)
        val items = listOf(u1, answer("a1", "Starting..."), user("n", "<task-notification><status>completed</status></task-notification>"), answer("a2", "All done"))
        assertEquals(mapOf(3 to target(u1, "Run the build")), plan(items).assistantTargets)
    }

    @Test
    fun aSteeredCodexMessage_staysInTheOpeningTurnAndTakesItsPrompt() {
        val u1 = user("u1", "Fix login", "turn-codex-1", 1)
        val items = listOf(u1, answer("a1", "Looking at login...", "turn-codex-1", 1), user("u2", "Also check signup", "turn-codex-1", 1), answer("a2", "Fixed both", "turn-codex-1", 1))
        val p = plan(items)
        assertEquals(mapOf(3 to target(u1, "Fix login")), p.assistantTargets)
        assertEquals(mapOf(2 to "Fix login"), p.steeredUserPrompt)
    }

    @Test
    fun aLiveSteeredCodexMessage_isGroupedByTheTurnsItsSendsWereBoundTo() {
        val u1 = user("c1", "Opening live prompt")
        val items = listOf(u1, answer("final-1", "Mid-turn answer"), user("c2", "Steered live prompt"), answer("final-2", "Final answer"))
        val p = plan(items, bindings = mapOf("c1" to "turn-live-codex", "c2" to "turn-live-codex"))
        assertEquals(mapOf(3 to target(u1, "Opening live prompt")), p.assistantTargets)
        assertEquals(mapOf(2 to "Opening live prompt"), p.steeredUserPrompt)
    }

    @Test
    fun aListOpeningMidTurn_looksThePromptUpByTurnOrLeavesTheButtonOut() {
        val u6 = user("u6", "Next question", "turn-0006", 6)
        val items = listOf(answer("a1", "Part 1", "turn-0005", 5), answer("a2", "Part 2", "turn-0005", 5), u6, answer("a3", "Next answer", "turn-0006", 6))
        assertEquals(mapOf(3 to target(u6, "Next question")), plan(items).assistantTargets)
        assertEquals(
            mapOf(1 to target(null, "Prompt for turn 5"), 3 to target(u6, "Next question")),
            plan(items, known = mapOf("turn-0005" to "Prompt for turn 5")).assistantTargets,
        )
    }

    @Test
    fun aListOpeningOnASteeredMessage_labelsItWithTheKnownOpeningPrompt() {
        val steered = user("u2", "Also check signup", "turn-codex-1", 1)
        val p = plan(listOf(steered, answer("a2", "Fixed both", "turn-codex-1", 1)), known = mapOf("turn-codex-1" to "Fix login"))
        assertEquals(mapOf(1 to target(steered, "Fix login")), p.assistantTargets)
        assertEquals(mapOf(0 to "Fix login"), p.steeredUserPrompt)
    }

    @Test
    fun anAnswerOfAnotherTurn_neverBorrowsThePreviousPrompt() {
        val items = listOf(user("u1", "Earlier prompt", "turn-0001", 1), answer("a2", "Orphan answer for turn 2", "turn-0002", 2))
        assertEquals(emptyMap<Int, Any>(), plan(items).assistantTargets)
        assertEquals(mapOf(1 to target(null, "Prompt for turn 2")), plan(items, known = mapOf("turn-0002" to "Prompt for turn 2")).assistantTargets)
    }

    @Test
    fun orphanAndSyntheticAnswers_areLeftOut() {
        val u1 = user("u1", "Real prompt", "turn-0001", 1)
        val items = listOf(system("sys", "Error"), answer("a0", "Stray answer"), u1, answer("a1", "Real answer", "turn-0001", 1), answer("a-synth", "Compaction replay", synthetic = true))
        assertEquals(mapOf(3 to target(u1, "Real prompt")), plan(items).assistantTargets)
    }

    @Test
    fun aSyntheticCopyOfAPrompt_opensNoTurn() {
        val u1 = user("u1", "Real prompt", "turn-0001", 1)
        val copy = ChatItem("copy", ChatItem.Role.USER, listOf(ChatBlock.Text("Old prompt copied back")), at, synthetic = true)
        assertEquals(mapOf(2 to target(u1, "Real prompt")), plan(listOf(u1, copy, answer("a1", "Answer"))).assistantTargets)
    }

    @Test
    fun anUnansweredPrompt_givesWayToTheNextOne() {
        val u2 = user("u2", "Answered prompt", "turn-0002", 2)
        val items = listOf(user("u1", "Aborted prompt", "turn-0001", 1), u2, answer("a2", "Answer", "turn-0002", 2))
        assertEquals(mapOf(2 to target(u2, "Answered prompt")), plan(items).assistantTargets)
    }

    @Test
    fun theContinueNudgeAndAnInterruptMarker_openNoTurn() {
        val u1 = user("u1", "Build it")
        val items = listOf(
            u1, answer("a1", "Working"), user("n1", "[Request interrupted by user]"),
            user("n2", "Continue from where you left off."), answer("a2", "Done"),
        )
        assertEquals(mapOf(4 to target(u1, "Build it")), plan(items).assistantTargets)
        assertNull(TurnBookmarks.promptOf(items[3]))
    }

    @Test
    fun knownPrompts_takeEachTurnsFirstPrompt() {
        val items = listOf(user("u1", "Fix login", "t1"), answer("a1", "…", "t1"), user("u2", "Also signup", "t1"), user("u3", "Other", "t2"), user("live", "No turn yet"))
        assertEquals(mapOf("t1" to "Fix login", "t2" to "Other"), TurnBookmarks.knownPrompts(items))
    }

    @Test
    fun theAnswersBookmark_namesTheTurnByThePromptFirst() {
        val owner = user("c-1", "Prompt", turnN = null)
        val a = answer("a", "Answer", "turn-9", 9, sdkUuid = "sdk-a")
        val item = TurnBookmarks.bookmarkItem(owner, a)
        assertEquals("c-1", item.id)
        assertEquals("turn-9", item.turnId)
        assertEquals(9, item.turnN)
        assertEquals("sdk-a", item.sdkUuid)
        assertEquals("sdk-u", TurnBookmarks.bookmarkItem(owner.copy(sdkUuid = "sdk-u"), a).sdkUuid)
        assertSame(a, TurnBookmarks.bookmarkItem(null, a))
    }

    @Test
    fun localBindings_byIdAndBySessionAndUuid() {
        val local = LocalTurnBindings()
        local.bind("sess-1", "c-1", "turn-1")
        local.bindUuid("sess-1", "sdk-u", "turn-2")
        val map = local.map.value
        assertEquals("turn-1", LocalTurnBindings.known(map, user("c-1", "x"), "sess-1"))
        assertNull("a message id binds in its own session only", LocalTurnBindings.known(map, user("c-1", "x"), "sess-2"))
        assertEquals("turn-2", LocalTurnBindings.known(map, user("u", "x", sdkUuid = "sdk-u"), "sess-1"))
        // Another session's record with the same uuid is not the same turn.
        assertNull(LocalTurnBindings.known(map, user("u", "x", sdkUuid = "sdk-u"), "sess-2"))
    }

    @Test
    fun localBindings_keepTheNewestFiveHundred() {
        val local = LocalTurnBindings()
        repeat(LocalTurnBindings.MAX_BINDINGS + 10) { local.bind("s", "c-" + it, "t-" + it) }
        val map = local.map.value
        assertEquals(LocalTurnBindings.MAX_BINDINGS, map.size)
        assertNull(LocalTurnBindings.known(map, user("c-0", "x"), "s"))
        assertEquals("t-509", LocalTurnBindings.known(map, user("c-509", "x"), "s"))
    }

    @Test
    fun historyCarriesTheSyntheticAndNotPromptFlags() {
        val json = WireJson.parse("""{"id":"m","role":"user","content":"x","synthetic":true,"notPrompt":true}""")
        val item = ChatItem.fromHistory(HistoryMessage.from(json)!!)!!
        assertTrue(item.synthetic && item.notPrompt)
    }
}
