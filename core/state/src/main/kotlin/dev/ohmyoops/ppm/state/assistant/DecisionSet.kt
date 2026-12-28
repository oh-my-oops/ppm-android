package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.client.CardRefusal
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.CardPayload
import dev.ohmyoops.ppm.protocol.CardVoiceRoute
import dev.ohmyoops.ppm.protocol.HeldVoice
import dev.ohmyoops.ppm.protocol.InlineImage
import kotlinx.coroutines.CancellationException

/*
 * The PPM Assistant's set of decisions (`decision-set-model.ts`, `decision-set-send.ts`): what the
 * user picked on each waiting decision card, what "Send all" would send, and how each send went.
 * A pick remembers the card as it was picked ([cardVersion]); a card that changes loses its pick,
 * so an OK never goes out for a draft the user did not see.
 */

/** Most pictures one reply carries; the server refuses more. */
const val MAX_REPLY_IMAGES = 5

/** A reply to a card older than this asks "send anyway?" on the server (`STALE_REPLY_MS`). */
const val STALE_REPLY_MS = 24 * 60 * 60_000L

/** A picture attached to a reply, ready to send. */
data class ReplyImage(val id: String, val name: String, val image: InlineImage)

sealed interface DecisionAnswer {
    data class Ok(val draftSha256: String?) : DecisionAnswer
    data class Choose(val optionId: String) : DecisionAnswer
    /** The ticked choices of a card that takes several, in the card's order. */
    data class ChooseMany(val optionIds: List<String>) : DecisionAnswer
    /** [voice]: the words were spoken (`ReplyValue.voice`); a reply with one carries no pictures. */
    data class Reply(val text: String, val images: List<ReplyImage> = emptyList(), val voice: HeldVoice? = null) : DecisionAnswer
}

data class DecisionPick(val answer: DecisionAnswer, val version: String)

data class MultiSelectLimits(val min: Int, val max: Int)

/** How many choices a card takes, or null for a card that takes one. */
fun multiSelectLimits(payload: CardPayload): MultiSelectLimits? {
    val count = payload.options.size
    if (!payload.multiple || count < 2) return null
    return MultiSelectLimits(maxOf(1, payload.min ?: 1), minOf(count, payload.max ?: count))
}

fun multiSelectHint(limits: MultiSelectLimits, count: Int): String = when {
    limits.min == limits.max -> "Choose exactly ${limits.min}"
    limits.min <= 1 && limits.max >= count -> "Choose one or more"
    limits.min <= 1 -> "Choose up to ${limits.max}"
    else -> "Choose ${limits.min} to ${limits.max}"
}

/** [current] with [optionId] ticked or unticked, in the card's order; null when nothing is left. */
fun toggleOption(card: AssistantCard, current: DecisionAnswer?, optionId: String): DecisionAnswer.ChooseMany? {
    val ticked = (current as? DecisionAnswer.ChooseMany)?.optionIds.orEmpty().toSet()
    val next = if (optionId in ticked) ticked - optionId else ticked + optionId
    val ids = card.payload.options.map { it.id }.filter { it in next }
    return if (ids.isEmpty()) null else DecisionAnswer.ChooseMany(ids)
}

/** One pressable answer on a card: one of its choices, or one OK. */
data class DecisionTile(
    val key: String,
    val label: String,
    val description: String,
    val answer: DecisionAnswer,
    val irreversible: Boolean = false,
    val effectsText: String? = null,
)

/** What a pick depends on, and only that: the words read, the draft and who it goes to, the choices. */
fun cardVersion(card: AssistantCard): String {
    val draft = card.payload.draft
    val p = card.payload
    val options = p.options.joinToString("\u0001") {
        "${it.id}\u0002${it.label}\u0002${it.description.orEmpty()}\u0002${it.irreversible}\u0002${it.effectsText.orEmpty()}"
    }
    val effects = "${p.irreversible}\u0002${p.does.orEmpty()}\u0002${p.effectsText.orEmpty()}\u0002${p.rev}" +
        multiSelectLimits(p)?.let { "\u0002${it.min}\u0002${it.max}" }.orEmpty()
    return listOf(card.title, card.body, draft?.let { "${it.sha256}\u0002${it.to}" } ?: "-", options, card.okOffered.toString(), effects)
        .joinToString("\u0000")
}

/**
 * Characters a reader cannot see, written as `⟨U+202E⟩` (`escapeHiddenCharacters`): controls and
 * format characters other than tab and newline, the common default-ignorables, and the line and
 * paragraph separators.
 */
fun escapeHiddenCharacters(text: String): String = buildString {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        val type = Character.getType(cp)
        val hidden = cp != '\t'.code && cp != '\n'.code && (
            type == Character.CONTROL.toInt() || type == Character.FORMAT.toInt() ||
                cp == 0x2028 || cp == 0x2029 || cp == 0x034F || cp == 0x115F || cp == 0x1160 || cp == 0x3164 || cp == 0xFFA0 ||
                cp in 0x180B..0x180F || cp in 0xFE00..0xFE0F || cp in 0xE0000..0xE0FFF
            )
        if (hidden) append("⟨U+").append(Integer.toHexString(cp).uppercase().padStart(4, '0')).append('⟩') else appendCodePoint(cp)
        i += Character.charCount(cp)
    }
}

/**
 * Whether an answer pressed or written here can go anywhere: every OK, choice and reply goes to the
 * card's manager chat, and the server refuses all three ("This card has no manager chat") on a card
 * that names none, such as the handed-off work checker's in a project without a manager chat
 * (ppm/121). The server may still say `okOffered` on such a card. An Overnight card PPM asks itself
 * (ppm/162: the evening card, a level change) has no manager chat either, but its choices can be
 * pressed; it takes no words.
 */
fun cardTakesAnswersHere(card: AssistantCard): Boolean = card.sessionId != null || isOvernightCard(card)

/** `isOvernightCard`: PPM's own Overnight question, with choices and no chat behind it. */
fun isOvernightCard(card: AssistantCard): Boolean =
    card.sessionId == null && card.payload.overnight != null && card.payload.options.isNotEmpty()

/** What a card that cannot take an answer says instead of its buttons. */
const val NO_MANAGER_CHAT_NOTE = "This project has no manager chat, so no answer can be sent from this card. Dismiss it once you have read it."

/** The tiles a card offers; none when the server says it is not shown whole here, or there is no manager chat to send to. */
fun decisionTiles(card: AssistantCard): List<DecisionTile> {
    if (!card.okOffered || !cardTakesAnswersHere(card)) return emptyList()
    val options = card.payload.options
    if (options.isNotEmpty()) {
        val several = multiSelectLimits(card.payload) != null
        return options.map {
            val answer = if (several) DecisionAnswer.ChooseMany(listOf(it.id)) else DecisionAnswer.Choose(it.id)
            DecisionTile("choose:${it.id}", it.label, it.description.orEmpty(), answer, it.irreversible, it.effectsText)
        }
    }
    val draft = card.payload.draft
    if (draft != null) {
        return listOf(
            DecisionTile(
                "ok",
                "OK, send this draft",
                "Sends the draft above to ${escapeHiddenCharacters(draft.to)}, character for character.",
                DecisionAnswer.Ok(draft.sha256),
                card.payload.okIrreversible,
                card.payload.effectsText,
            ),
        )
    }
    val go = card.payload.okDoes?.let(::escapeHiddenCharacters) ?: "Tells the manager to go ahead as the card describes."
    return listOf(DecisionTile("ok", "OK, go ahead", go, DecisionAnswer.Ok(null), card.payload.okIrreversible, card.payload.effectsText))
}

fun sameAnswer(a: DecisionAnswer?, b: DecisionAnswer?): Boolean = when {
    a is DecisionAnswer.Ok && b is DecisionAnswer.Ok -> a.draftSha256 == b.draftSha256
    a is DecisionAnswer.Choose && b is DecisionAnswer.Choose -> a.optionId == b.optionId
    a is DecisionAnswer.ChooseMany && b is DecisionAnswer.ChooseMany -> a.optionIds == b.optionIds
    else -> false
}

/** Whether [answer] can be sent for [card] as the card is now. */
fun answerIsReady(card: AssistantCard, answer: DecisionAnswer?): Boolean = when (answer) {
    null -> false
    is DecisionAnswer.Reply -> (answer.text.isNotBlank() || answer.images.isNotEmpty()) && card.sessionId != null
    is DecisionAnswer.ChooseMany -> multiSelectLimits(card.payload)?.let { limits ->
        val offered = decisionTiles(card).mapNotNull { (it.answer as? DecisionAnswer.ChooseMany)?.optionIds?.single() }
        val ids = answer.optionIds
        ids.size in limits.min..limits.max && ids.distinct().size == ids.size && offered.containsAll(ids)
    } ?: false
    else -> decisionTiles(card).any { sameAnswer(it.answer, answer) }
}

fun currentPick(card: AssistantCard, picks: Map<String, DecisionPick>): DecisionPick? =
    picks[card.id]?.takeIf { it.version == cardVersion(card) }

/** The picks that no longer fit their card; picks of cards not in [cards] are left alone. */
fun outdatedPicks(cards: List<AssistantCard>, picks: Map<String, DecisionPick>): List<String> =
    cards.filter { c -> picks[c.id]?.let { it.version != cardVersion(c) } == true }.map { it.id }

/** What "Send all" sends: every open card with a ready pick, in the set's order. */
fun sendPlan(cards: List<AssistantCard>, picks: Map<String, DecisionPick>): List<Pair<AssistantCard, DecisionAnswer>> =
    cards.mapNotNull { card ->
        if (card.status != "open") return@mapNotNull null
        val pick = currentPick(card, picks) ?: return@mapNotNull null
        if (answerIsReady(card, pick.answer)) card to pick.answer else null
    }

fun isStaleForReply(card: AssistantCard, now: Long): Boolean = now - card.createdAt > STALE_REPLY_MS

private fun quotedLabel(card: AssistantCard, optionId: String): String =
    "“${card.payload.options.firstOrNull { it.id == optionId }?.label ?: optionId}”"

/** The answer in a few words, as the review step and the line after a send name it. */
fun answerLabel(card: AssistantCard, answer: DecisionAnswer): String = when (answer) {
    is DecisionAnswer.Choose -> "Chose ${quotedLabel(card, answer.optionId)}"
    is DecisionAnswer.ChooseMany -> "Chose " + answer.optionIds.joinToString(", ") { quotedLabel(card, it) }
    is DecisionAnswer.Ok -> card.payload.draft?.let { "OK — send the draft to ${escapeHiddenCharacters(it.to)}" } ?: "OK — go ahead"
    is DecisionAnswer.Reply -> {
        val n = answer.images.size
        val pictures = if (n > 0) " + $n picture${if (n == 1) "" else "s"}" else ""
        val text = answer.text.trim()
        if (text.isNotEmpty()) "Reply: “$text”$pictures" else "Reply with $n picture${if (n == 1) "" else "s"}"
    }
}

/** "alpha 2 · beta 1": where the waiting cards come from. */
fun projectCounts(cards: List<AssistantCard>): String =
    cards.groupingBy { it.projectName ?: "Assistant" }.eachCount().entries.joinToString(" · ") { "${it.key} ${it.value}" }

/**
 * The order the set's tabs keep: the order it had, with cards that arrived since added at the end
 * (a new card never moves the tab the user is on), and ids that are neither waiting nor kept (a
 * card being sent from here) dropped.
 */
fun nextTabOrder(previous: List<String>, waitingInOrder: List<String>, keep: Set<String>): List<String> {
    val waiting = waitingInOrder.toSet()
    val kept = previous.filter { it in waiting || it in keep }.toMutableList()
    val known = kept.toHashSet()
    for (id in waitingInOrder) if (known.add(id)) kept += id
    return kept
}

/**
 * The set's tabs (`decisionTabs`): every card that still waits, plus a card whose answer is on its
 * way from here. That one leaves the waiting list the moment the server marks it answered, before
 * the answer comes back, and keeps its tab until the send says how it went (a failed forward puts
 * it back). A card answered anywhere else — Telegram, another window, dismissed, closed by its
 * manager — is simply gone: what happened to it is told where the conversation is, never in the set.
 */
fun decisionTabs(
    order: List<String>,
    waiting: List<AssistantCard>,
    inFlight: Map<String, AssistantCard>,
    scope: (AssistantCard) -> Boolean,
): List<AssistantCard> {
    val byId = waiting.associateBy { it.id }
    val tabs = mutableListOf<AssistantCard>()
    val placed = HashSet<String>()
    for (id in order) {
        val card = byId[id] ?: inFlight[id]
        if (card != null && id !in placed && scope(card)) tabs += card
        placed += id
    }
    // The order catches up a moment later; a card shown before that still gets its tab.
    for (card in waiting) if (card.id !in placed && scope(card)) {
        tabs += card
        placed += card.id
    }
    return tabs
}

/**
 * Which tab is open (`activeTabIndex`). The card the user chose while it is still there; else the
 * tab now standing where the open one stood — the next waiting card, or the last one when it was at
 * the end — so a card answered elsewhere under the user's eyes moves them on rather than back to
 * the start; else (a set just shown) the first. -1 with no tab.
 */
fun activeTabIndex(tabIds: List<String>, activeId: String?, lastIndex: Int): Int {
    if (tabIds.isEmpty()) return -1
    val at = activeId?.let(tabIds::indexOf) ?: -1
    if (at >= 0) return at
    if (activeId == null) return 0
    return lastIndex.coerceAtLeast(0).coerceAtMost(tabIds.size - 1)
}

/** The next card after [fromId] that still waits (not being sent), wrapping round; null when none. */
fun nextWaitingTab(tabIds: List<String>, fromId: String, sending: Set<String>): String? {
    val at = tabIds.indexOf(fromId)
    for (i in 1..tabIds.size) {
        val next = tabIds[Math.floorMod(at + i, tabIds.size)]
        if (next != fromId && next !in sending) return next
    }
    return null
}

/** One line about the last send from here, the card itself having left the set (`SetFlash`). */
data class SetFlash(val sent: Boolean, val text: String)

/** The routes a send goes through; the app passes its API client, a test a fake. */
interface DecisionSendApi {
    suspend fun chooseMany(cardId: String, optionIds: List<String>, rev: Long, confirmed: Boolean): AssistantCard?
    suspend fun ok(cardId: String, draftSha256: String?, rev: Long, confirmed: Boolean): AssistantCard?
    suspend fun choose(cardId: String, optionId: String, rev: Long, confirmed: Boolean): AssistantCard?
    suspend fun reply(cardId: String, text: String, confirmAge: Boolean, images: List<InlineImage>): AssistantCard?

    /** A spoken reply: [text] is the transcript as the user left it, [voice] its recording. */
    suspend fun replySpoken(cardId: String, text: String, confirmAge: Boolean, voice: CardVoiceRoute): AssistantCard? =
        throw UnsupportedOperationException("This answer was spoken, and nothing here can send a voice reply.")
}

sealed interface SendOutcome {
    val card: AssistantCard?

    data class Sent(override val card: AssistantCard?) : SendOutcome
    data class Elsewhere(val message: String, override val card: AssistantCard?) : SendOutcome
    data class Confirm(val question: String, override val card: AssistantCard?) : SendOutcome
    data class Changed(val message: String, override val card: AssistantCard?) : SendOutcome
    data class Failed(val message: String, override val card: AssistantCard?) : SendOutcome
}

const val ALREADY_ANSWERED_ELSEWHERE = "This card was already answered elsewhere."
private val CHANGED = Regex("not the one this OK was given for|not one of this card's choices|not shown in full|updated after you saw it", RegexOption.IGNORE_CASE)

/**
 * Sends one card's answer and says how it went. Never throws (but for cancellation). [confirmAge]
 * is the person's second press: it answers the server's question, about the card's age or about what
 * cannot be undone, so a first press never carries it.
 */
suspend fun sendDecision(
    card: AssistantCard,
    answer: DecisionAnswer,
    api: DecisionSendApi,
    confirmAge: Boolean = false,
    confirmStale: Boolean = false,
): SendOutcome = try {
    SendOutcome.Sent(
        when (answer) {
            is DecisionAnswer.Ok -> api.ok(card.id, answer.draftSha256, card.payload.rev, confirmAge)
            is DecisionAnswer.Choose -> api.choose(card.id, answer.optionId, card.payload.rev, confirmAge)
            is DecisionAnswer.ChooseMany -> api.chooseMany(card.id, answer.optionIds, card.payload.rev, confirmAge)
            is DecisionAnswer.Reply -> answer.voice?.let { api.replySpoken(card.id, answer.text, confirmAge, it.route()) }
                ?: api.reply(card.id, answer.text, confirmAge, answer.images.map { it.image })
        },
    )
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    val refusal = CardRefusal.of(e)
    val now = refusal.card
    when {
        refusal.error == "already_answered" -> SendOutcome.Elsewhere(refusal.question ?: ALREADY_ANSWERED_ELSEWHERE, now)
        refusal.error == "confirm" -> when {
            now != null && now.status != "open" -> SendOutcome.Elsewhere(refusal.question ?: ALREADY_ANSWERED_ELSEWHERE, now)
            confirmStale && !confirmAge && answer is DecisionAnswer.Reply && now?.status == "open" ->
                sendDecision(card, answer, api, confirmAge = true)
            else -> SendOutcome.Confirm(refusal.question ?: "Send anyway?", now)
        }
        // Never retried here: only the person may confirm what cannot be undone.
        refusal.error == "confirm_irreversible" -> when {
            now != null && now.status != "open" -> SendOutcome.Elsewhere(ALREADY_ANSWERED_ELSEWHERE, now)
            else -> SendOutcome.Confirm(refusal.question ?: "This cannot be undone. Go ahead?", now)
        }
        refusal.error == "choice_count" -> SendOutcome.Failed(refusal.question ?: refusal.error, now)
        CHANGED.containsMatchIn(refusal.error) -> SendOutcome.Changed(refusal.error, now)
        else -> SendOutcome.Failed(refusal.error, now)
    }
}

/** Sends every planned answer one after another; one that fails does not stop the rest. */
suspend fun sendAllDecisions(
    plan: List<Pair<AssistantCard, DecisionAnswer>>,
    api: DecisionSendApi,
    onEach: (String, SendOutcome) -> Unit,
): Map<String, SendOutcome> {
    val results = LinkedHashMap<String, SendOutcome>()
    for ((card, answer) in plan) {
        val outcome = sendDecision(card, answer, api, confirmStale = true)
        results[card.id] = outcome
        onEach(card.id, outcome)
    }
    return results
}
