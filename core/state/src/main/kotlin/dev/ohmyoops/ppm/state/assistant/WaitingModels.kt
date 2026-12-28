package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.CardPriority
import dev.ohmyoops.ppm.protocol.REPORT_CARD_KINDS
import dev.ohmyoops.ppm.protocol.SHOWN_WAITING_CARD_KINDS

// The web's Waiting screen rules: which cards it lists, their order, selection and unread marks.

private const val REMINDER_ON_TOP_MS = 12 * 60 * 60_000L

val AssistantCard.hasReplyRequest: Boolean get() = replyRequests.any { it.state != "closed" }

fun isWaitingCard(card: AssistantCard): Boolean = card.status == "open" && card.kind in SHOWN_WAITING_CARD_KINDS && card.snooze == null

/** A sign-in notice goes away when the server signs in; putting it off would only hide it. */
fun canSnooze(card: AssistantCard): Boolean = isWaitingCard(card) && !(card.kind == "failed" && card.payload.mcpServer != null)

fun isReportCard(card: AssistantCard): Boolean = card.kind in REPORT_CARD_KINDS

/** A change does not carry the task's priority: the held one stays while the task is the same. */
internal fun keepPriority(held: AssistantCard?, card: AssistantCard): AssistantCard =
    if (card.priority == null && held?.priority != null && held.payload.aboutTask?.taskId == card.payload.aboutTask?.taskId) {
        card.copy(priority = held.priority)
    } else card

/** Whether card [id] is about a task whose priority nothing held here knows, so only the list can tell it. */
fun lacksPriority(cards: List<AssistantCard>, id: String): Boolean {
    val task = cards.firstOrNull { it.id == id }?.payload?.aboutTask?.taskId ?: return false
    return cards.none { it.priority != null && it.payload.aboutTask?.taskId == task }
}

data class WaitingSplit(val decisions: Int, val reports: Int)

fun waitingSplit(cards: List<AssistantCard>): WaitingSplit {
    val waiting = cards.filter(::isWaitingCard)
    val reports = waiting.count(::isReportCard)
    return WaitingSplit(waiting.size - reports, reports)
}

/** The one Waiting tab: its type is also its id (`LayoutRules`), and every entrance opens this one. */
const val WAITING_TAB_TYPE = "waiting"
const val WAITING_TAB_TITLE = "Waiting on you"

enum class WaitingKind(val key: String, val label: String) {
    REPLIES("replies", "Waiting for result"),
    DECISIONS("decisions", "Needs decision"),
    REPORTS("reports", "Unread reports"),
    APPROVALS("approvals", "Tool approvals"),
    QUESTIONS("questions", "Chat questions"),
    RULES("rules", "Rules changes"),
    TASKS("tasks", "Tasks waiting on you");

    companion object {
        fun from(key: String?): WaitingKind? = entries.firstOrNull { it.key == key }
    }
}

fun matchesWaitingKind(card: AssistantCard, kind: WaitingKind?): Boolean {
    if (kind == WaitingKind.REPLIES) return card.hasReplyRequest
    if (kind != null && card.hasReplyRequest && card.status != "open") return false
    return when (kind) {
        WaitingKind.DECISIONS -> !isReportCard(card)
        WaitingKind.REPORTS -> isReportCard(card)
        WaitingKind.APPROVALS -> card.kind == "approval"
        WaitingKind.QUESTIONS -> card.kind == "question"
        WaitingKind.RULES -> card.kind == "rules_change"
        WaitingKind.TASKS -> !isReportCard(card) && (card.payload.aboutTask != null || card.payload.tasks.orEmpty().isNotEmpty())
        WaitingKind.REPLIES, null -> true
    }
}

private val byWaited = compareBy<AssistantCard>({ it.createdAt }, { it.id })

/** What one project and filter show: urgent first, then the longest wait. */
fun waitingView(cards: List<AssistantCard>, project: String? = null, kind: WaitingKind? = null): List<AssistantCard> =
    cards.filter { isWaitingCard(it) && (project == null || it.projectName == project) && matchesWaitingKind(it, kind) }
        .sortedWith(compareBy<AssistantCard> { it.kind != "urgent" }.then(byWaited))

// Priority order. The tiers are declared in the order they are listed.

enum class WaitingTier(val key: String, val label: String) {
    REMINDER("reminder", "Reminders"),
    URGENT("urgent", "Urgent"),
    ANSWER("answer", "Needs your answer"),
    READ("read", "To read"),
    RESULT("result", "Waiting for result"),
}

/** When a snoozed card came back, while that still puts it on top. */
private fun reminderSince(card: AssistantCard, now: Long): Long? =
    card.resurfacedAt?.takeIf { card.status == "open" && it >= now - REMINDER_ON_TOP_MS }

fun ownTier(card: AssistantCard, now: Long): WaitingTier = when {
    card.status != "open" && card.hasReplyRequest -> WaitingTier.RESULT
    reminderSince(card, now) != null -> WaitingTier.REMINDER
    isReportCard(card) -> WaitingTier.READ
    card.kind == "urgent" -> WaitingTier.URGENT
    else -> WaitingTier.ANSWER
}

private val URGENCY_RANK = listOf("now", "today", "week", "later")
private val IMPORTANCE_RANK = listOf("must", "should", "nice")
private val NO_TASK = CardPriority("today", "should")

private class Ranked(val card: AssistantCard, val tier: WaitingTier, val priority: CardPriority)

private fun rankWaitingCards(cards: List<AssistantCard>, now: Long): List<Ranked> {
    val priorities = HashMap<String, CardPriority>()
    for (card in cards) {
        val task = card.payload.aboutTask?.taskId ?: continue
        card.priority?.let { priorities[task] = it }
    }
    // Newest first, so only an older card about the same task is lifted to the newer one's tier.
    val best = HashMap<String, WaitingTier>()
    val ranked = cards.sortedWith(byWaited).asReversed().map { card ->
        val task = card.payload.aboutTask?.taskId
        var tier = ownTier(card, now)
        if (task != null && (tier == WaitingTier.URGENT || tier == WaitingTier.ANSWER)) {
            tier = minOf(tier, best[task] ?: tier)
            best[task] = tier
        }
        Ranked(card, tier, task?.let { priorities[it] } ?: card.priority ?: NO_TASK)
    }
    return ranked.sortedWith { a, b ->
        when {
            a.tier != b.tier -> a.tier.compareTo(b.tier)
            a.tier == WaitingTier.RESULT -> byWaited.compare(a.card, b.card)
            a.tier == WaitingTier.REMINDER ->
                compareValues(reminderSince(b.card, now), reminderSince(a.card, now)).takeIf { it != 0 } ?: byWaited.compare(a.card, b.card)
            else -> compareValuesBy(a, b, { URGENCY_RANK.indexOf(it.priority.urgency) }, { IMPORTANCE_RANK.indexOf(it.priority.importance) })
                .takeIf { it != 0 } ?: byWaited.compare(a.card, b.card)
        }
    }
}

fun sortByPriority(cards: List<AssistantCard>, now: Long): List<AssistantCard> = rankWaitingCards(cards, now).map { it.card }

/** [id] is null in the one section of a list that is not in priority order. */
data class WaitingGroup(val id: WaitingTier?, val label: String, val rows: List<AssistantCard>)

fun groupWaitingRows(rows: List<AssistantCard>, now: Long): List<WaitingGroup> {
    val byTier = rankWaitingCards(rows, now).groupBy({ it.tier }, { it.card })
    return WaitingTier.entries.mapNotNull { tier -> byTier[tier]?.let { WaitingGroup(tier, tier.label, it) } }
}

fun orderedWaitingRows(rows: List<AssistantCard>, now: Long): List<AssistantCard> = groupWaitingRows(rows, now).flatMap { it.rows }

enum class WaitingSort(val key: String, val label: String) {
    PRIORITY("priority", "Priority"),
    NEWEST("newest", "Newest first"),
    OLDEST("oldest", "Oldest first");

    companion object {
        fun from(key: String?): WaitingSort = entries.firstOrNull { it.key == key } ?: PRIORITY
    }
}

fun sortedWaitingRows(rows: List<AssistantCard>, sort: WaitingSort, now: Long): List<AssistantCard> = when (sort) {
    WaitingSort.PRIORITY -> orderedWaitingRows(rows, now)
    WaitingSort.OLDEST -> rows.sortedWith(byWaited)
    WaitingSort.NEWEST -> rows.sortedWith(byWaited).asReversed()
}

fun waitingSections(rows: List<AssistantCard>, sort: WaitingSort, now: Long): List<WaitingGroup> = when {
    sort == WaitingSort.PRIORITY -> groupWaitingRows(rows, now)
    rows.isEmpty() -> emptyList()
    else -> listOf(WaitingGroup(null, "Waiting", rows.toList()))
}

// The list's head.

enum class WaitingType(val label: String, val kind: WaitingKind?) {
    ALL("All", null),
    ANSWER("Needs answer", WaitingKind.DECISIONS),
    REPORTS("Reports", WaitingKind.REPORTS),
}

fun typeCounts(cards: List<AssistantCard>, project: String? = null): Map<WaitingType, Int> =
    WaitingType.entries.associateWith { waitingView(cards, project, it.kind).size }

/** A filter none of the types stands for, shown as a chip of its own. */
fun isExtraKind(kind: WaitingKind?): Boolean = kind != null && WaitingType.entries.none { it.kind == kind }

fun waitingSummary(cards: List<AssistantCard>): String {
    if (cards.isEmpty()) return "All caught up"
    val (decisions, reports) = waitingSplit(cards)
    return "$decisions need${if (decisions == 1) "s" else ""} an answer · $reports to read"
}

private fun shortSpan(ms: Long): String {
    val minutes = maxOf(0L, ms / 60_000)
    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "${minutes}m"
        minutes < 1440 -> "${minutes / 60}h"
        else -> "${minutes / 1440}d"
    }
}

data class RowTime(val text: String, val due: Boolean)

fun rowTime(card: AssistantCard, now: Long): RowTime {
    val expires = card.payload.expiresAt?.takeIf { it != 0L && card.status == "open" }
        ?: return RowTime(shortSpan(now - card.createdAt), false)
    return RowTime(if (expires > now) "due ${shortSpan(expires - now)}" else "overdue", true)
}

fun waitedLabel(card: AssistantCard, now: Long): String {
    val time = rowTime(card, now)
    return when {
        time.due -> if (time.text == "overdue") "Overdue" else "Due in ${time.text.removePrefix("due ")}"
        time.text == "now" -> "Just now"
        else -> "Waiting ${time.text}"
    }
}

// Selection: it never moves by itself. When the open request leaves, its neighbour opens.

fun nextSelection(order: List<String>, present: Collection<String>, gone: String): String? {
    val at = order.indexOf(gone)
    if (at < 0) return null
    return order.drop(at + 1).firstOrNull { it in present } ?: order.take(at).lastOrNull { it in present }
}

fun resolveSelection(selected: String?, rowIds: List<String>, order: List<String>): String? {
    if (selected == null) return rowIds.firstOrNull()
    if (selected in rowIds) return selected
    return nextSelection(order, rowIds, selected) ?: rowIds.firstOrNull()
}

// Unread marks: one per row, and one for the whole screen.

private const val SEEN_MAX = 300

fun isUnreadCard(card: AssistantCard, seen: List<String>): Boolean =
    card.replyRequests.any { it.unread } || (card.status == "open" && card.id !in seen)

fun seenAfter(seen: List<String>, id: String): List<String> = if (id in seen) seen else (seen + id).takeLast(SEEN_MAX)

fun hasUnseenWaitingCards(cards: List<AssistantCard>, seenAt: Long): Boolean = cards.any { isWaitingCard(it) && it.createdAt > seenAt }

/** Never behind the newest card here, so a host clock ahead of this one cannot leave the dot on. */
fun waitingSeenAt(cards: List<AssistantCard>, now: Long, old: Long): Long = maxOf(now, cards.maxOfOrNull { it.createdAt } ?: 0L, old)

enum class WaitingLayout { NARROW, MEDIUM, WIDE }

/** By the width of the screen's own container, never of the device. */
fun waitingLayout(widthDp: Float?): WaitingLayout = when {
    widthDp == null || !(widthDp > 0f) -> WaitingLayout.WIDE
    widthDp < 640f -> WaitingLayout.NARROW
    widthDp < 960f -> WaitingLayout.MEDIUM
    else -> WaitingLayout.WIDE
}

// Answered, and the manager still owes a result.

fun owedReplies(card: AssistantCard) = card.replyRequests.filter { it.state == "pending" || it.state == "blocked" }

fun isAwaitingCard(card: AssistantCard): Boolean = card.status != "open" && card.answer?.withdrawn == null && owedReplies(card).isNotEmpty()

fun applyAwaitingCard(cards: List<AssistantCard>, card: AssistantCard): List<AssistantCard> {
    val rest = cards.filter { it.id != card.id }
    if (!isAwaitingCard(card)) return rest
    return (rest + card).sortedWith(compareBy<AssistantCard> { owedReplies(it).minOf { reply -> reply.createdAt } }.thenBy { it.id })
}

/** The Snoozed list: open cards put away for later, the soonest back first. */
fun snoozedOrder(cards: List<AssistantCard>): List<AssistantCard> = cards
    .filter { it.status == "open" && it.snooze != null }
    .sortedWith(compareBy<AssistantCard> { it.snooze?.until }.thenBy { it.id })

fun applySnoozedCard(cards: List<AssistantCard>, card: AssistantCard): List<AssistantCard> =
    snoozedOrder(cards.filter { it.id != card.id } + card)
