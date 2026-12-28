package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.CardAboutTask
import dev.ohmyoops.ppm.protocol.CardAnswer
import dev.ohmyoops.ppm.protocol.CardPayload
import dev.ohmyoops.ppm.protocol.CardPriority
import dev.ohmyoops.ppm.protocol.CardReplyRequest
import dev.ohmyoops.ppm.protocol.CardSnooze
import dev.ohmyoops.ppm.protocol.CardWithdrawal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MIN = 60_000L
private const val HOUR = 60 * MIN
private const val DAY = 24 * HOUR
private const val NOW = 100 * DAY

private fun about(task: String) = CardPayload(aboutTask = CardAboutTask(task, "ppm/1", null))

private fun request(id: String, state: String = "pending", at: Long = 0, unread: Boolean = false) =
    CardReplyRequest(id, "c", state, "do it", null, null, null, at, at, unread)

private fun ids(cards: List<AssistantCard>) = cards.map { it.id }

/** `waiting/window-model.ts`, `waiting-inbox-model.ts`, `waiting-sort.ts`, `waiting-selection-model.ts` and their stores. */
class WaitingModelsTest {
    @Test
    fun `the waiting list shows open decisions and reports, not snoozed ones`() {
        assertTrue(isWaitingCard(card("a", "needs_decision")))
        assertTrue(isWaitingCard(card("b", "done")))
        assertTrue(isWaitingCard(card("c", "failed")))
        assertFalse(isWaitingCard(card("d", "digest")))
        assertFalse(isWaitingCard(card("e", status = "answered")))
        assertFalse(isWaitingCard(card("f").copy(snooze = CardSnooze(NOW, null, null, null))))
    }

    @Test
    fun `a waiting request can be snoozed, a sign-in notice and a finished one cannot`() {
        assertTrue(canSnooze(card("a", "needs_decision")))
        assertTrue(canSnooze(card("b", "failed")))
        assertFalse(canSnooze(card("c", "failed").copy(payload = CardPayload(mcpServer = "notion"))))
        assertFalse(canSnooze(card("d", status = "answered")))
    }

    @Test
    fun `a live report stays in the held list and a snoozed card leaves it`() {
        val held = listOf(card("a", at = 1))
        assertEquals(listOf("a", "r"), ids(applyOpenCard(held, card("r", "done", at = 2))))
        assertEquals(emptyList<String>(), ids(applyOpenCard(held, card("a", at = 1).copy(snooze = CardSnooze(NOW, null, null, null)))))
        assertEquals(emptyList<String>(), ids(applyOpenCard(held, card("a", at = 1, status = "answered"))))
    }

    @Test
    fun `a live update keeps the priority the list gave the card`() {
        val priority = CardPriority("now", "must")
        val held = listOf(card("a", payload = about("t")).copy(priority = priority))
        assertEquals(priority, applyOpenCard(held, card("a", payload = about("t"))).single().priority)
        assertNull(applyOpenCard(held, card("a", payload = about("other"))).single().priority)
    }

    @Test
    fun `a task with no known priority asks for the list again`() {
        val known = card("a", payload = about("t")).copy(priority = CardPriority("now", "must"))
        assertFalse(lacksPriority(listOf(known, card("b", payload = about("t"))), "b"))
        assertTrue(lacksPriority(listOf(card("b", payload = about("t"))), "b"))
        assertFalse(lacksPriority(listOf(card("b")), "b"))
    }

    @Test
    fun `the split counts decisions and reports`() {
        val cards = listOf(card("a"), card("r", "done"), card("x", "approval").copy(replyRequests = listOf(request("1"))))
        assertEquals(WaitingSplit(decisions = 2, reports = 1), waitingSplit(cards))
        assertFalse(card("a").copy(replyRequests = listOf(request("1", "closed"))).hasReplyRequest)
    }

    @Test
    fun `each filter matches its own cards`() {
        val cards = listOf(
            card("decision", at = 1),
            card("approval", "approval", at = 2),
            card("question", "question", at = 3),
            card("rules", "rules_change", at = 4),
            card("report", "done", at = 5),
            card("task", at = 6, payload = about("t")),
            card("urgent", "urgent", at = 7),
            card("asked", at = 8).copy(replyRequests = listOf(request("1"))),
            card("other", at = 9, project = "api"),
        )
        fun view(kind: WaitingKind?, project: String? = "web") = ids(waitingView(cards, project, kind))
        assertEquals(listOf("urgent", "decision", "approval", "question", "rules", "report", "task", "asked"), view(null))
        assertEquals(listOf("urgent", "decision", "approval", "question", "rules", "task", "asked"), view(WaitingKind.DECISIONS))
        assertEquals(listOf("report"), view(WaitingKind.REPORTS))
        assertEquals(listOf("approval"), view(WaitingKind.APPROVALS))
        assertEquals(listOf("question"), view(WaitingKind.QUESTIONS))
        assertEquals(listOf("rules"), view(WaitingKind.RULES))
        assertEquals(listOf("task"), view(WaitingKind.TASKS))
        assertEquals(listOf("asked"), view(WaitingKind.REPLIES))
        assertEquals(listOf("other"), view(null, "api"))
        assertEquals(WaitingKind.REPLIES, WaitingKind.from("replies"))
        assertNull(WaitingKind.from("nope"))
    }

    @Test
    fun `an answered card with a tracked reply is only under waiting for result`() {
        val asked = card("a", status = "answered").copy(replyRequests = listOf(request("1")))
        assertTrue(matchesWaitingKind(asked, WaitingKind.REPLIES))
        assertFalse(matchesWaitingKind(asked, WaitingKind.DECISIONS))
        assertEquals(WaitingTier.RESULT, ownTier(asked, NOW))
    }

    @Test
    fun `reminders are on top, the latest back first, then urgent before a pressing decision`() {
        val cards = listOf(
            card("decision", at = 1).copy(priority = CardPriority("now", "must")),
            card("urgent", "urgent", at = 2),
            card("early", at = 3).copy(resurfacedAt = NOW - 2 * HOUR),
            card("late", "done", at = 4).copy(resurfacedAt = NOW - HOUR),
            card("stale", at = 5).copy(resurfacedAt = NOW - 13 * HOUR),
        )
        assertEquals(listOf("late", "early", "urgent", "decision", "stale"), ids(sortByPriority(cards, NOW)))
    }

    @Test
    fun `within a tier urgency beats importance beats age, and no task is today and should`() {
        val cards = listOf(
            card("plain", at = 1),
            card("week", at = 2).copy(priority = CardPriority("week", "must")),
            card("must", at = 3).copy(priority = CardPriority("today", "must")),
            card("now", at = 4).copy(priority = CardPriority("now", "nice")),
            card("same-b", at = 5),
            card("same-a", at = 5),
        )
        assertEquals(listOf("now", "must", "plain", "same-a", "same-b", "week"), ids(sortByPriority(cards, NOW)))
    }

    @Test
    fun `a task's older decision goes under urgent with its newer urgent card, a newer one does not`() {
        val cards = listOf(
            card("older", at = 1, payload = about("t")),
            card("urgent", "urgent", at = 2, payload = about("t")),
            card("newer", at = 3, payload = about("t")),
            card("urgent-other", "urgent", at = 4),
        )
        assertEquals(listOf("older", "urgent", "urgent-other", "newer"), ids(sortByPriority(cards, NOW)))
        assertEquals(listOf("urgent", "answer"), groupWaitingRows(cards, NOW).map { it.id?.key })
    }

    @Test
    fun `a card without priority inherits its task's, and reports come after decisions`() {
        val cards = listOf(
            card("plain", at = 1),
            card("inherits", at = 2, payload = about("t")),
            card("owner", "done", at = 3, payload = about("t")).copy(priority = CardPriority("now", "must")),
            card("report", "failed", at = 4),
        )
        assertEquals(listOf("inherits", "plain", "owner", "report"), ids(sortByPriority(cards, NOW)))
    }

    @Test
    fun `groups are named as on the web and empty ones are left out`() {
        val cards = listOf(card("a"), card("r", "done"), card("back").copy(resurfacedAt = NOW - HOUR))
        assertEquals(listOf("Reminders", "Needs your answer", "To read"), groupWaitingRows(cards, NOW).map { it.label })
        assertEquals(listOf("back", "a", "r"), ids(orderedWaitingRows(cards, NOW)))
    }

    @Test
    fun `the sort picker regroups only by priority`() {
        val cards = listOf(card("new", at = 2), card("old", at = 1), card("urgent", "urgent", at = 3))
        assertEquals(listOf("old", "new", "urgent"), ids(sortedWaitingRows(cards, WaitingSort.OLDEST, NOW)))
        assertEquals(listOf("urgent", "new", "old"), ids(sortedWaitingRows(cards, WaitingSort.NEWEST, NOW)))
        assertEquals(listOf("urgent", "old", "new"), ids(sortedWaitingRows(cards, WaitingSort.PRIORITY, NOW)))
        assertEquals(listOf("Waiting"), waitingSections(cards, WaitingSort.NEWEST, NOW).map { it.label })
        assertEquals(listOf("Urgent", "Needs your answer"), waitingSections(cards, WaitingSort.PRIORITY, NOW).map { it.label })
        assertEquals(emptyList<String>(), waitingSections(emptyList(), WaitingSort.OLDEST, NOW).map { it.label })
        assertEquals(WaitingSort.PRIORITY, WaitingSort.from("junk"))
        assertEquals(WaitingSort.NEWEST, WaitingSort.from(WaitingSort.NEWEST.key))
    }

    @Test
    fun `the type filters count their lists and the other kinds are extra`() {
        val cards = listOf(card("a"), card("r", "done"), card("o", "approval", project = "api"))
        assertEquals(mapOf(WaitingType.ALL to 2, WaitingType.ANSWER to 1, WaitingType.REPORTS to 1), typeCounts(cards, "web"))
        assertEquals(listOf("All", "Needs answer", "Reports"), WaitingType.entries.map { it.label })
        assertFalse(isExtraKind(null))
        assertFalse(isExtraKind(WaitingKind.REPORTS))
        assertTrue(isExtraKind(WaitingKind.APPROVALS))
    }

    @Test
    fun `the summary reads as on the web`() {
        assertEquals("All caught up", waitingSummary(emptyList()))
        assertEquals("1 needs an answer · 0 to read", waitingSummary(listOf(card("a"))))
        val asked = card("b").copy(replyRequests = listOf(request("1")))
        assertEquals("2 need an answer · 1 to read", waitingSummary(listOf(card("a"), asked, card("r", "done"))))
    }

    @Test
    fun `a row says how long it waited or when it is due`() {
        fun aged(ms: Long) = card("a", at = NOW - ms)
        assertEquals("Just now", waitedLabel(aged(30_000), NOW))
        assertEquals("Waiting 30m", waitedLabel(aged(30 * MIN), NOW))
        assertEquals("Waiting 5h", waitedLabel(aged(5 * HOUR + MIN), NOW))
        assertEquals("Waiting 3d", waitedLabel(aged(3 * DAY), NOW))
        fun due(at: Long, status: String = "open") = card("a", at = NOW, status = status, payload = CardPayload(expiresAt = at))
        assertEquals(RowTime("due 20m", true), rowTime(due(NOW + 20 * MIN), NOW))
        assertEquals("Due in 2h", waitedLabel(due(NOW + 2 * HOUR), NOW))
        assertEquals("Overdue", waitedLabel(due(NOW - 1), NOW))
        assertEquals(RowTime("now", false), rowTime(due(NOW - 1, "answered"), NOW))
    }

    @Test
    fun `selection stays put and moves to the neighbour when its request leaves`() {
        val order = listOf("a", "b", "c", "d")
        assertEquals("b", resolveSelection("b", listOf("a", "b"), order))
        assertEquals("c", resolveSelection("b", listOf("a", "c", "d"), order))
        assertEquals("a", resolveSelection("d", listOf("a"), order))
        assertEquals("a", resolveSelection("gone", listOf("a", "b"), order))
        assertEquals("a", resolveSelection(null, listOf("a", "b"), order))
        assertNull(resolveSelection("a", emptyList(), order))
        assertNull(nextSelection(order, emptyList(), "b"))
        assertNull(nextSelection(order, listOf("a"), "gone"))
    }

    @Test
    fun `a row is unread until opened, or while a reply result is unread`() {
        val open = card("a")
        assertTrue(isUnreadCard(open, emptyList()))
        assertFalse(isUnreadCard(open, listOf("a")))
        assertFalse(isUnreadCard(card("a", status = "answered"), emptyList()))
        assertTrue(isUnreadCard(open.copy(replyRequests = listOf(request("1", unread = true))), listOf("a")))
        assertEquals(listOf("a", "b"), seenAfter(listOf("a"), "b"))
        assertEquals(listOf("a"), seenAfter(listOf("a"), "a"))
        val full = (1..300).map { "c$it" }
        assertEquals(full.drop(1) + "new", seenAfter(full, "new"))
    }

    @Test
    fun `the unseen dot compares with the last time the screen was opened`() {
        val cards = listOf(card("a", at = 50), card("r", "done", at = 80))
        assertTrue(hasUnseenWaitingCards(cards, 60))
        assertFalse(hasUnseenWaitingCards(cards, 80))
        assertEquals(100L, waitingSeenAt(cards, 100, 10))
        // A server clock ahead of this device's must not leave the dot on.
        assertEquals(80L, waitingSeenAt(cards, 40, 10))
        assertEquals(90L, waitingSeenAt(cards, 40, 90))
    }

    @Test
    fun `the layout follows the width it is given`() {
        assertEquals(WaitingLayout.NARROW, waitingLayout(639f))
        assertEquals(WaitingLayout.MEDIUM, waitingLayout(640f))
        assertEquals(WaitingLayout.MEDIUM, waitingLayout(959f))
        assertEquals(WaitingLayout.WIDE, waitingLayout(960f))
        assertEquals(WaitingLayout.WIDE, waitingLayout(0f))
        assertEquals(WaitingLayout.WIDE, waitingLayout(Float.NaN))
        assertEquals(WaitingLayout.WIDE, waitingLayout(null))
    }

    @Test
    fun `an answered card is awaited while a reply is pending or blocked, oldest first`() {
        fun answered(id: String, vararg requests: CardReplyRequest) =
            card(id, status = "answered").copy(replyRequests = requests.toList())
        val pending = answered("p", request("1", "pending", at = 20))
        val blocked = answered("b", request("2", "blocked", at = 10))
        assertTrue(isAwaitingCard(pending))
        assertTrue(isAwaitingCard(blocked))
        assertFalse(isAwaitingCard(answered("r", request("3", "result"))))
        assertFalse(isAwaitingCard(card("open").copy(replyRequests = listOf(request("4")))))
        val withdrawn = CardAnswer("user", "ppm", 0, withdrawn = CardWithdrawal("m1", "message", null, null))
        assertFalse(isAwaitingCard(pending.copy(answer = withdrawn)))
        val held = applyAwaitingCard(applyAwaitingCard(emptyList(), pending), blocked)
        assertEquals(listOf("b", "p"), ids(held))
        assertEquals(listOf("b"), ids(applyAwaitingCard(held, answered("p", request("1", "closed")))))
    }
}
