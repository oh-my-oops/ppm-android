package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.CardRefusal
import dev.ohmyoops.ppm.client.OrgRuleScope
import dev.ohmyoops.ppm.client.ReplyRequestAction
import dev.ohmyoops.ppm.client.answerAssistantCard
import dev.ohmyoops.ppm.client.answerAssistantQuestions
import dev.ohmyoops.ppm.client.assistantAwaitingCards
import dev.ohmyoops.ppm.client.assistantBasics
import dev.ohmyoops.ppm.client.assistantCards
import dev.ohmyoops.ppm.client.assistantMainSession
import dev.ohmyoops.ppm.client.assistantOpenCards
import dev.ohmyoops.ppm.client.assistantReplyRequest
import dev.ohmyoops.ppm.client.assistantSettings
import dev.ohmyoops.ppm.client.assistantSnoozedCards
import dev.ohmyoops.ppm.client.assistantTelegram
import dev.ohmyoops.ppm.client.assistantWaiting
import dev.ohmyoops.ppm.client.chooseAssistantCardOption
import dev.ohmyoops.ppm.client.chooseAssistantCardOptions
import dev.ohmyoops.ppm.client.decideOrgRulesLayer
import dev.ohmyoops.ppm.client.decideRulesChange
import dev.ohmyoops.ppm.client.dismissAssistantCard
import dev.ohmyoops.ppm.client.dismissAssistantReports
import dev.ohmyoops.ppm.client.managerChats
import dev.ohmyoops.ppm.client.okAssistantCard
import dev.ohmyoops.ppm.client.patchAssistantSettings
import dev.ohmyoops.ppm.client.replyToAssistantCard
import dev.ohmyoops.ppm.client.restoreAssistantCard
import dev.ohmyoops.ppm.client.restoreAssistantReports
import dev.ohmyoops.ppm.client.setAssistantMainSession
import dev.ohmyoops.ppm.client.setTelegramQuiet
import dev.ohmyoops.ppm.client.assistantSnoozeChoices
import dev.ohmyoops.ppm.client.snoozeAssistantCard
import dev.ohmyoops.ppm.client.unsnoozeAssistantCard
import dev.ohmyoops.ppm.protocol.ASSISTANT_PERMISSION_MODE_EVENT
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.CardSnoozeOffer
import dev.ohmyoops.ppm.protocol.assistantPermissionMode
import dev.ohmyoops.ppm.protocol.AssistantTelegram
import dev.ohmyoops.ppm.protocol.AssistantWaiting
import dev.ohmyoops.ppm.protocol.CardVoiceRoute
import dev.ohmyoops.ppm.protocol.InlineImage
import dev.ohmyoops.ppm.protocol.MainSessionRef
import dev.ohmyoops.ppm.protocol.ManagerChatSummary
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.protocol.SnoozedCards
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What the user picked on each waiting decision, and how each send went (`decision-set-store.ts`).
 * The set holds only cards that still wait. A card answered anywhere — here, on Telegram, in another
 * window, dismissed, closed by its manager — leaves it at once; the one exception is a card whose
 * answer is on its way from here, held in [sending] until the send says how it went.
 */
data class DecisionSetState(
    val picks: Map<String, DecisionPick> = emptyMap(),
    /** A word on a tab: its pick was taken back, or its send failed. */
    val notices: Map<String, String> = emptyMap(),
    /** The server asks before sending this card's reply. */
    val confirms: Map<String, String> = emptyMap(),
    /** The tabs' order: waiting ids, and those being sent from here. */
    val order: List<String> = emptyList(),
    /** Cards being sent from here right now, as they were when sent. */
    val sending: Map<String, AssistantCard> = emptyMap(),
    /** One line about the last send from here; cleared when the user moves to another card. */
    val flash: SetFlash? = null,
)

private const val AWAITING_REREAD_MS = 2_000L

/** Everything the Assistant window and its chips show, read from the server and its events. */
data class AssistantView(
    /** The stream's loaded pages, newest first; null until the first page is in. */
    val cards: List<AssistantCard>? = null,
    val nextBefore: Long? = null,
    val loadingEarlier: Boolean = false,
    /** The project the stream is narrowed to; null shows every project. */
    val filter: String? = null,
    /** Every card still waiting on the user, oldest first; null until read. */
    val open: List<AssistantCard>? = null,
    val waiting: AssistantWaiting = AssistantWaiting.NONE,
    val managers: List<ManagerChatSummary>? = null,
    val mainLoaded: Boolean = false,
    val main: MainSessionRef? = null,
    val telegram: AssistantTelegram? = null,
    /** The persona's name, when the user gave one. */
    val name: String? = null,
    val decisions: DecisionSetState = DecisionSetState(),
    /** The card the reply bar answers, in place of the Assistant's composer. */
    val replyTarget: AssistantCard? = null,
    /** A card the Waiting chip, a count or a stub asked to be shown; [jumpNonce] moves each time. */
    val jumpCardId: String? = null,
    val jumpNonce: Int = 0,
    /**
     * The Assistant's permission mode (`useAssistantPermissionMode`): `full`, `ask`, `unset` while
     * the user has not chosen (the server asks then), null while it is read.
     */
    val permissionMode: String? = null,
    /** Answered cards whose reply the manager still owes, the longest owed first. */
    val awaiting: List<AssistantCard> = emptyList(),
    /** Cards put away for later, and the time zone their times are said in. */
    val snoozed: List<AssistantCard> = emptyList(),
    val snoozeZone: String? = null,
) {
    /** The name in the window's head: the persona's, else "Assistant". */
    val shortName: String get() = name ?: "Assistant"

    /** The name in menus and titles: the persona's, else "PPM Assistant". */
    val displayName: String get() = name ?: "PPM Assistant"

    fun isManagerChat(sessionId: String?): Boolean = sessionId != null && managers.orEmpty().any { it.sessionId == sessionId }

    fun managerOf(sessionId: String?): ManagerChatSummary? = sessionId?.let { id -> managers.orEmpty().firstOrNull { it.sessionId == id } }

    /** Waiting cards in the order the user steps through them, narrowed by the filter. */
    val waitingInOrder: List<AssistantCard>
        get() = orderWaitingCards(open.orEmpty()).filter { filter == null || it.projectName == filter }
}

/** Approve or keep a held rules change by its hash. Null when it went through, else the refusal. */
suspend fun decideHeldRules(api: ApiClient, card: AssistantCard, approve: Boolean): String? {
    val hash = card.payload.rulesHash ?: return "This change can only be decided in Settings."
    // A held glossary or child rules edit is a file of the manager's project; a layer of the agent org
    // chart is decided through the org rules; the manager's own change through its project.
    val scope = card.payload.rulesScope
    val file = when (scope?.kind) {
        "glossary" -> "glossary"
        "child_rules" -> "child-rules"
        else -> null
    }
    val layer = scope?.takeIf { file == null }
    val project = card.projectName
    if (layer == null && project == null) return "This card names no project."
    return try {
        if (layer != null) api.decideOrgRulesLayer(OrgRuleScope(layer.kind, layer.id), approve, hash)
        else api.decideRulesChange(project!!, approve, hash, file ?: "rules")
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: e.toString()
    }
}

/**
 * The PPM Assistant's state on this device: cards (`assistant-cards-store.ts`), the waiting list
 * and counts (`assistant-open-cards-store.ts`, `assistant-waiting-store.ts`), manager chats, the
 * main session, Telegram's quiet switch, the persona's name and the decision set. Fed by HTTP and
 * by the `assistant:*` events of `/ws/global` ([handleEvent]); call from the main thread.
 */
class AssistantStore(
    private val api: ApiClient,
    private val scope: CoroutineScope,
    initialFilter: String? = null,
    /** The filter is kept per device; the app stores it. */
    private val onFilterChanged: (String?) -> Unit = {},
) {
    private val _view = MutableStateFlow(AssistantView(filter = initialFilter))
    val view: StateFlow<AssistantView> = _view.asStateFlow()

    private var cardsJob: Job? = null

    /** Card events since the waiting list was asked for: an older answer must not overwrite them. */
    private var openChanges = 0

    /** Reads everything once; again after a reconnect ([refresh]). */
    fun start() = refresh()

    fun refresh() {
        // A reconnect reads back as far as the stream had loaded: the newest page alone dropped every
        // older page "Load earlier" had brought, and with it the card being read (ppm/161).
        reloadCards(since = _view.value.cards?.lastOrNull()?.createdAt)
        refreshOpen()
        refreshAwaiting()
        refreshSnoozed()
        launchQuiet { val counts = api.assistantWaiting(); _view.update { it.copy(waiting = counts) } }
        refreshManagers()
        launchQuiet {
            val main = api.assistantMainSession()
            _view.update { it.copy(mainLoaded = true, main = main) }
        }.invokeOnCompletion { if (!_view.value.mainLoaded) _view.update { it.copy(mainLoaded = true) } }
        launchQuiet { val telegram = api.assistantTelegram(); _view.update { it.copy(telegram = telegram) } }
        launchQuiet { val name = api.assistantBasics().name; _view.update { it.copy(name = name) } }
        refreshPermissionMode()
    }

    /** Reads Full or Ask again: after a reconnect, or once the "new features" question was answered. */
    fun refreshPermissionMode() = launchQuiet {
        try {
            val mode = api.assistantSettings().settings.permissionMode
            _view.update { it.copy(permissionMode = mode) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _view.update { it.copy(permissionMode = it.permissionMode ?: "unset") }
            throw e
        }
    }

    /** Switches Full or Ask; null when it went, else the server's sentence. */
    suspend fun setPermissionMode(mode: String): String? = try {
        val saved = api.patchAssistantSettings(buildJsonObject { put("permission_mode", mode) }).settings.permissionMode
        _view.update { it.copy(permissionMode = saved) }
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: e.toString()
    }

    /** What Settings just saved (its own mode buttons). */
    fun notePermissionMode(mode: String) = _view.update { it.copy(permissionMode = mode) }

    fun refreshManagers() = launchQuiet { val managers = api.managerChats(); _view.update { it.copy(managers = managers) } }

    /** The persona's name as Settings just saved it (`rememberAssistantName`); empty is none. */
    fun rememberName(name: String?) = _view.update { it.copy(name = name?.takeIf { n -> n.isNotEmpty() }) }

    private fun refreshOpen() {
        val at = openChanges
        launchQuiet {
            val cards = api.assistantOpenCards()
            // A card event arrived while the answer was on its way: it may predate the event.
            if (at != openChanges) {
                refreshOpen()
                return@launchQuiet
            }
            _view.update { it.copy(open = cards) }
        }
    }

    // Both lists keep what they had when they cannot be read, and are read again when a card event
    // arrived while the answer was on its way: that answer may predate the event.
    private fun refreshAwaiting(): Job = launchQuiet {
        val at = openChanges
        val cards = try {
            api.assistantAwaitingCards()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (at != openChanges) {
            refreshAwaiting()
            return@launchQuiet
        }
        if (cards == null) return@launchQuiet
        _view.update { v -> v.copy(awaiting = cards.fold(emptyList(), ::applyAwaitingCard)) }
    }

    private fun refreshSnoozed(): Job = launchQuiet {
        val at = openChanges
        val read = try {
            api.assistantSnoozedCards()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        if (at != openChanges) {
            refreshSnoozed()
            return@launchQuiet
        }
        if (read == null) return@launchQuiet
        _view.update { it.copy(snoozed = snoozedOrder(read.cards), snoozeZone = read.zone) }
    }

    /** The manager's answer is a new card: the awaiting list learns of it only by reading again. */
    private fun rereadAwaiting(card: AssistantCard) {
        val answered = card.answer
        val replied = card.payload.replyTo?.cardId
        val touches = _view.value.awaiting.any { it.id == replied } || isAwaitingCard(card)
        val wordsSent = card.status == "answered" && answered != null && answered.ok != true && answered.choice == null
        if (!touches && !wordsSent) return
        refreshAwaiting()
        // A typed answer is marked on the card before its reply request is recorded.
        if (wordsSent) scope.launch {
            delay(AWAITING_REREAD_MS)
            refreshAwaiting()
        }
    }

    /**
     * The first page again, for the filter as it is now; with [since], every card back to that time
     * (pages of 100, the server's largest), swapped in at once and never older than [since].
     */
    private fun reloadCards(since: Long? = null) {
        cardsJob?.cancel()
        val filter = _view.value.filter
        cardsJob = launchQuiet {
            var page = api.assistantCards(limit = if (since == null) 30 else 100, project = filter)
            val cards = page.cards.toMutableList()
            while (since != null && page.nextBefore != null && (cards.isEmpty() || cards.last().createdAt > since)) {
                page = api.assistantCards(before = page.nextBefore, limit = 100, project = filter)
                cards += page.cards
            }
            val kept = if (since == null) cards else cards.filter { it.createdAt >= since }
            val nextBefore = if (kept.size < cards.size) since else page.nextBefore
            if (_view.value.filter == filter) _view.update { it.copy(cards = kept, nextBefore = nextBefore) }
        }
    }

    fun loadEarlier() {
        val v = _view.value
        val before = v.nextBefore ?: return
        if (v.loadingEarlier) return
        _view.update { it.copy(loadingEarlier = true) }
        launchQuiet {
            try {
                val page = api.assistantCards(before = before, project = v.filter)
                if (_view.value.filter == v.filter) {
                    _view.update { s ->
                        val merged = page.cards.fold(s.cards.orEmpty()) { acc, c -> upsertCard(acc, c) }
                        s.copy(cards = merged, nextBefore = page.nextBefore)
                    }
                }
            } finally {
                _view.update { it.copy(loadingEarlier = false) }
            }
        }
    }

    fun setFilter(project: String?) {
        if (_view.value.filter == project) return
        _view.update { it.copy(filter = project, cards = null, nextBefore = null) }
        onFilterChanged(project)
        reloadCards()
    }

    /** One `assistant:*` frame of `/ws/global`. */
    fun handleEvent(type: String, frame: JsonElement) {
        when (type) {
            "assistant:card" -> AssistantCard.from(frame["card"])?.let { card ->
                // A card shown as waiting that its author just withdrew: said once, with Undo.
                val wasWaiting = _view.value.open.orEmpty().any { it.id == card.id }
                rereadAwaiting(card)
                take(card)
                if (lacksPriority(_view.value.open.orEmpty(), card.id)) refreshOpen()
                if (wasWaiting && card.withdrawal != null && withdrawalsSaid.add(card.id)) onWithdrawn?.invoke(card)
            }
            "assistant:waiting_changed" -> {
                val counts = AssistantWaiting.from(frame)
                _view.update { it.copy(waiting = counts) }
                val open = _view.value.open
                if (open == null || !countsMatch(open, counts)) refreshOpen()
            }
            "assistant:managers_changed" -> _view.update { it.copy(managers = ManagerChatSummary.list(frame["managers"])) }
            "assistant:main_session_changed" -> _view.update { it.copy(mainLoaded = true, main = MainSessionRef.from(frame)) }
            "assistant:telegram_quiet_changed" -> frame["on"].bool?.let { on ->
                _view.update { v -> v.copy(telegram = (v.telegram ?: AssistantTelegram(false, false, false)).copy(quietWhileInPpm = on)) }
            }
            ASSISTANT_PERMISSION_MODE_EVENT -> _view.update { it.copy(permissionMode = assistantPermissionMode(frame["mode"].string)) }
            "assistant:telegram_binding_changed" -> launchQuiet { val telegram = api.assistantTelegram(); _view.update { it.copy(telegram = telegram) } }
        }
    }

    /** A card as it is now, from an event or an answer: the stream and the waiting list take it. */
    fun take(card: AssistantCard) {
        openChanges++
        _view.update { v ->
            val inFilter = v.filter == null || card.projectName == v.filter
            v.copy(
                cards = if (v.cards != null && inFilter) upsertCard(v.cards, card) else v.cards,
                open = v.open?.let { applyOpenCard(it, card) },
                awaiting = applyAwaitingCard(v.awaiting, card),
                snoozed = applySnoozedCard(v.snoozed, card),
                replyTarget = v.replyTarget?.takeIf { it.id != card.id || card.isOpen },
            )
        }
    }

    // Answers. Each returns null when it went, else the server's sentence.

    suspend fun answer(card: AssistantCard, allow: Boolean, remember: Boolean = false): String? = act { api.answerAssistantCard(card.id, allow, remember) }

    /** Brings back a card its author withdrew (Restore, the toast's Undo). */
    suspend fun restore(cardId: String): String? = act { api.restoreAssistantCard(cardId) }

    /** Told once per card when a card shown as waiting is withdrawn by its author (`announceWithdrawal`). */
    var onWithdrawn: ((AssistantCard) -> Unit)? = null
    private val withdrawalsSaid = java.util.Collections.synchronizedSet(HashSet<String>())

    suspend fun answerQuestions(card: AssistantCard, answers: Map<String, List<String>>): String? =
        act { api.answerAssistantQuestions(card.id, answers) }

    suspend fun dismiss(card: AssistantCard): String? = act { api.dismissAssistantCard(card.id, card.payload.rev) }

    /** Moves a tracked reply request on; the answer to the original card is not touched. */
    suspend fun replyRequest(cardId: String, replyId: String, action: ReplyRequestAction): String? =
        act { api.assistantReplyRequest(cardId, replyId, action) }

    suspend fun decideRules(card: AssistantCard, approve: Boolean): String? = decideHeldRules(api, card, approve)

    /** "Show now" on a snoozed request; the error sentence when it could not be brought back. */
    suspend fun unsnooze(cardId: String): String? = act { api.unsnoozeAssistantCard(cardId) }

    /** The times a request can be put off to, as the server works them out. */
    suspend fun snoozeOffer(cardId: String): CardSnoozeOffer = api.assistantSnoozeChoices(cardId)

    /** Puts a request off; the error sentence when the server would not. */
    suspend fun snooze(cardId: String, choice: String?, until: Long?, rev: Long?, confirmPastDeadline: Boolean): String? =
        act { api.snoozeAssistantCard(cardId, choice, until, rev, confirmPastDeadline) }

    /** What "Dismiss all reports" took, batch by batch for Undo, and why it stopped if it did. */
    class ReportsDismissal(val count: Int, val batches: List<String>, val error: String?)

    /** The server takes 500 at a time; what was taken before a failing call can still be undone. */
    suspend fun dismissReports(project: String?): ReportsDismissal {
        var count = 0
        val batches = mutableListOf<String>()
        val error = errorOf {
            do {
                val done = api.dismissAssistantReports(project)
                count += done.count
                done.batch?.let(batches::add)
            } while (done.left > 0 && done.count > 0)
        }
        resyncCards()
        return ReportsDismissal(count, batches, error)
    }

    suspend fun restoreReports(batches: List<String>): String? =
        errorOf { batches.forEach { api.restoreAssistantReports(it) } }.also { resyncCards() }

    private suspend fun errorOf(call: suspend () -> Unit): String? = try {
        call()
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        CardRefusal.of(e).error
    }

    private fun resyncCards() {
        refreshOpen()
        launchQuiet { val counts = api.assistantWaiting(); _view.update { it.copy(waiting = counts) } }
    }

    private suspend fun act(call: suspend () -> AssistantCard?): String? = try {
        call()?.let(::take)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val refusal = CardRefusal.of(e)
        refusal.card?.let(::take)
        refusal.question ?: if (refusal.error == "already_answered") ALREADY_ANSWERED_ELSEWHERE else refusal.error
    }

    /**
     * OK on a decision card, bound to the draft and version it shows. An OK that cannot be undone answers
     * with the server's question; only the yes to it passes [confirmed].
     */
    suspend fun ok(card: AssistantCard, confirmed: Boolean = false): SendOutcome = press(card, DecisionAnswer.Ok(card.payload.draft?.sha256), confirmed)

    /** One of a decision card's choices; [confirmed] as for [ok]. */
    suspend fun choose(card: AssistantCard, optionId: String, confirmed: Boolean = false): SendOutcome =
        press(card, DecisionAnswer.Choose(optionId), confirmed)

    suspend fun chooseMany(card: AssistantCard, optionIds: List<String>, confirmed: Boolean = false): SendOutcome =
        press(card, DecisionAnswer.ChooseMany(optionIds), confirmed)

    private suspend fun press(card: AssistantCard, answer: DecisionAnswer, confirmed: Boolean): SendOutcome =
        sendDecision(card, answer, sendApi, confirmAge = confirmed).also { it.card?.let(::take) }

    /** The routes a decision's send goes through. */
    val sendApi: DecisionSendApi = object : DecisionSendApi {
        override suspend fun ok(cardId: String, draftSha256: String?, rev: Long, confirmed: Boolean) =
            api.okAssistantCard(cardId, draftSha256, rev, confirmed).card
        override suspend fun choose(cardId: String, optionId: String, rev: Long, confirmed: Boolean) =
            api.chooseAssistantCardOption(cardId, optionId, rev, confirmed).card
        override suspend fun chooseMany(cardId: String, optionIds: List<String>, rev: Long, confirmed: Boolean) =
            api.chooseAssistantCardOptions(cardId, optionIds, rev, confirmed).card
        override suspend fun reply(cardId: String, text: String, confirmAge: Boolean, images: List<InlineImage>) =
            api.replyToAssistantCard(cardId, text, images = images, confirmAge = confirmAge).card

        override suspend fun replySpoken(cardId: String, text: String, confirmAge: Boolean, voice: CardVoiceRoute) =
            api.replyToAssistantCard(cardId, text, confirmAge = confirmAge, voice = voice).card
    }

    // The reply bar

    fun replyTo(card: AssistantCard?) = _view.update { it.copy(replyTarget = card) }

    /** The reply bar's send: [force] once the user confirmed the server's question. */
    suspend fun sendReply(text: String, force: Boolean, images: List<InlineImage> = emptyList(), voice: CardVoiceRoute? = null): SendOutcome {
        val card = _view.value.replyTarget ?: return SendOutcome.Failed("No card to reply to.", null)
        return sendReplyTo(card, text, force, images, voice)
    }

    /**
     * A reply to [card] from a bar of its own (a manager chat's, under the card). With [voice] the
     * reply was spoken: [text] is its transcript, and nothing typed goes beside it.
     */
    suspend fun sendReplyTo(card: AssistantCard, text: String, force: Boolean, images: List<InlineImage> = emptyList(), voice: CardVoiceRoute? = null): SendOutcome {
        // A report already answered or read is carried on as a matter of course: no question (`report-actions.tsx`).
        fun carriesOn(c: AssistantCard) = (c.kind == "done" || c.kind == "failed") && !c.isOpen && c.withdrawal == null
        val forced = force || carriesOn(card)
        return try {
            val press = api.replyToAssistantCard(card.id, text, force = forced, images = if (voice != null) emptyList() else images, voice = voice)
            press.card?.let(::take)
            _view.update { if (it.replyTarget?.id == card.id) it.copy(replyTarget = null) else it }
            SendOutcome.Sent(press.card)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val refusal = CardRefusal.of(e)
            // Answered since this screen read it: the same ordinary reply, sent again forced.
            if (!forced && refusal.error == "confirm" && refusal.card?.let(::carriesOn) == true) return sendReplyTo(card, text, true, images, voice)
            if (refusal.error == "confirm" && refusal.question != null) SendOutcome.Confirm(refusal.question!!, refusal.card) else SendOutcome.Failed(refusal.error, refusal.card)
        }
    }

    // Telegram

    suspend fun setQuiet(on: Boolean): String? = try {
        api.setTelegramQuiet(on)
        _view.update { v -> v.copy(telegram = v.telegram?.copy(quietWhileInPpm = on)) }
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: e.toString()
    }

    /** Makes [sessionId] the main Assistant session (a branch taken from it). */
    suspend fun setMain(sessionId: String): String? = try {
        api.setAssistantMainSession(sessionId)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.message ?: e.toString()
    }

    // The waiting jump

    fun jumpTo(cardId: String) = _view.update { it.copy(jumpCardId = cardId, jumpNonce = it.jumpNonce + 1) }

    // The decision set

    /**
     * The waiting decisions, in the set's order: new cards at the end, a card being sent kept where it
     * was. A card that left the waiting list without being sent from here takes what was picked or
     * said about it with it; once nothing waits the set starts clean.
     */
    fun syncDecisionOrder() {
        val v = _view.value
        val waiting = orderWaitingCards(v.open ?: return).filter(::isDecisionCard)
        val d = v.decisions
        val waitingIds = waiting.map { it.id }.toSet()
        val departed = d.order.filter { it !in waitingIds && it !in d.sending }.toSet()
        val outdated = outdatedPicks(waiting, d.picks)
        val notices = d.notices - departed + outdated.associateWith { "This card changed since you picked; look again." }
        val order = nextTabOrder(d.order, waiting.map { it.id }, d.sending.keys)
        val next = if (waiting.isEmpty() && d.sending.isEmpty()) {
            DecisionSetState()
        } else {
            d.copy(picks = d.picks - departed - outdated.toSet(), notices = notices, confirms = d.confirms - departed - outdated.toSet(), order = order)
        }
        if (next != d) _view.update { it.copy(decisions = next) }
    }

    /** A card stopped waiting: what was picked or said about it goes with it. */
    private fun forgetCard(id: String) = updateDecisions { d -> d.copy(picks = d.picks - id, confirms = d.confirms - id, notices = d.notices - id) }

    /** The user moved to another card: the line about the last send is about a card no longer in view. */
    fun clearFlash() {
        if (_view.value.decisions.flash != null) updateDecisions { it.copy(flash = null) }
    }

    fun pick(card: AssistantCard, answer: DecisionAnswer?) = updateDecisions { d ->
        if (answer == null) d.copy(picks = d.picks - card.id, notices = d.notices - card.id, confirms = d.confirms - card.id)
        else d.copy(picks = d.picks + (card.id to DecisionPick(answer, cardVersion(card))), notices = d.notices - card.id, confirms = d.confirms - card.id)
    }

    /** "Cancel" under a card's question: nothing was sent, and the pick stays. */
    fun cancelConfirm(card: AssistantCard) = updateDecisions { it.copy(confirms = it.confirms - card.id) }

    private fun updateDecisions(change: (DecisionSetState) -> DecisionSetState) = _view.update { it.copy(decisions = change(it.decisions)) }

    /**
     * A decision set aside: dismissed is answered, so the card leaves the set and the next one
     * waiting opens. Null when it went, else why not.
     */
    suspend fun dismissDecision(card: AssistantCard): String? = try {
        val now = api.dismissAssistantCard(card.id, card.payload.rev)
        forgetCard(card.id)
        now?.let(::take)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val refusal = CardRefusal.of(e)
        refusal.card?.let(::take)
        refusal.error
    }

    /**
     * "Send this one": the card's pick, alone. When the card leaves the set (sent, or answered
     * elsewhere first) a line says how it went and [onLeft] is told, so the next waiting card opens.
     * One send per card at a time: a second press while the first is out does nothing.
     */
    fun sendOne(card: AssistantCard, confirmAge: Boolean = false, onLeft: (() -> Unit)? = null) {
        val d = _view.value.decisions
        if (card.id in d.sending) return
        val answer = currentPick(card, d.picks)?.answer ?: return
        updateDecisions { it.copy(sending = it.sending + (card.id to card), confirms = it.confirms - card.id, flash = null) }
        scope.launch {
            val said = land(card, answer, sendDecision(card, answer, sendApi, confirmAge = confirmAge))
            if (said != null) {
                updateDecisions { it.copy(flash = said) }
                onLeft?.invoke()
            }
        }
    }

    /** "Send all answered": every ready pick, one after another, then one line for all of them. */
    fun sendAll(cards: List<AssistantCard>) {
        val inFlight = _view.value.decisions.sending
        val plan = sendPlan(cards.filter { it.id !in inFlight }, _view.value.decisions.picks)
        if (plan.isEmpty()) return
        updateDecisions { it.copy(sending = it.sending + plan.associate { p -> p.first.id to p.first }, flash = null) }
        scope.launch {
            val byId = plan.associateBy { it.first.id }
            var sent = 0
            val elsewhere = mutableListOf<String>()
            sendAllDecisions(plan, sendApi) { id, outcome ->
                val (card, answer) = byId[id] ?: return@sendAllDecisions
                val said = land(card, answer, outcome)
                if (said?.sent == true) sent++ else if (said != null) elsewhere += said.text
            }
            val parts = listOfNotNull(if (sent > 0) "Sent $sent answer${if (sent == 1) "" else "s"}." else null) + elsewhere
            if (parts.isNotEmpty()) updateDecisions { it.copy(flash = SetFlash(sent = elsewhere.isEmpty(), text = parts.joinToString(" "))) }
        }
    }

    /** What the server said about one card; the line to show when the card left the set, else null. */
    private fun land(card: AssistantCard, answer: DecisionAnswer, outcome: SendOutcome): SetFlash? {
        updateDecisions { it.copy(sending = it.sending - card.id) }
        return when (outcome) {
            is SendOutcome.Sent -> {
                forgetCard(card.id)
                outcome.card?.let(::take)
                SetFlash(sent = true, text = "Sent “${card.title}”: ${answerLabel(card, answer)}")
            }
            is SendOutcome.Elsewhere -> {
                forgetCard(card.id)
                outcome.card?.let(::take)
                SetFlash(sent = false, text = "“${card.title}”: ${outcome.message}")
            }
            is SendOutcome.Confirm -> {
                updateDecisions { it.copy(confirms = it.confirms + (card.id to outcome.question)) }
                null
            }
            is SendOutcome.Changed -> {
                updateDecisions { it.copy(notices = it.notices + (card.id to outcome.message), picks = it.picks - card.id) }
                outcome.card?.let(::take)
                null
            }
            is SendOutcome.Failed -> {
                updateDecisions { it.copy(notices = it.notices + (card.id to outcome.message)) }
                outcome.card?.let(::take)
                null
            }
        }
    }

    private fun launchQuiet(block: suspend () -> Unit): Job = scope.launch {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // An older server, or none: the window shows what it has.
        }
    }
}
