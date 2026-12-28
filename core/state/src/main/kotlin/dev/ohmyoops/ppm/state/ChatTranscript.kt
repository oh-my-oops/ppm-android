package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.protocol.AiApprovedMark
import dev.ohmyoops.ppm.protocol.ApprovalRequest
import dev.ohmyoops.ppm.protocol.BackgroundShell
import dev.ohmyoops.ppm.protocol.ChatClientMessage
import dev.ohmyoops.ppm.protocol.ChatEvent
import dev.ohmyoops.ppm.protocol.ChatFrame
import dev.ohmyoops.ppm.protocol.ChatReply
import dev.ohmyoops.ppm.protocol.ChatSuggestion
import dev.ohmyoops.ppm.protocol.ChatTurnRefs
import dev.ohmyoops.ppm.protocol.EffortStatusReport
import dev.ohmyoops.ppm.protocol.HistoryMessage
import dev.ohmyoops.ppm.protocol.HistoryPage
import dev.ohmyoops.ppm.protocol.InlineImage
import dev.ohmyoops.ppm.protocol.LiveBackgroundTask
import dev.ohmyoops.ppm.protocol.NextStepBox
import dev.ohmyoops.ppm.protocol.ReplyReference
import dev.ohmyoops.ppm.protocol.Reported
import dev.ohmyoops.ppm.protocol.SessionPhase
import dev.ohmyoops.ppm.protocol.SessionStateFrame
import dev.ohmyoops.ppm.protocol.SessionWorktree
import dev.ohmyoops.ppm.protocol.TabOpenRequest
import dev.ohmyoops.ppm.protocol.TeamMessage
import dev.ohmyoops.ppm.protocol.TurnOptions
import dev.ohmyoops.ppm.protocol.TurnSnapshot
import dev.ohmyoops.ppm.protocol.TurnStop
import dev.ohmyoops.ppm.protocol.TurnStops
import dev.ohmyoops.ppm.protocol.TurnUsage
import dev.ohmyoops.ppm.protocol.VersionGroup
import dev.ohmyoops.ppm.protocol.generated.TurnReference
import kotlinx.serialization.json.JsonElement
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Something the transcript needs done outside itself. */
sealed interface ChatEffect {
    data class Send(val message: ChatClientMessage) : ChatEffect
    data object ReloadHistory : ChatEffect
    data class AdoptSessionId(val id: String) : ChatEffect

    /** The session has the agent team [name]: worth following, and its inbox history worth reading (`team_detected`). */
    data class TeamDetected(val name: String) : ChatEffect

    /** Messages a team's inbox just received (`team_inbox`). */
    data class TeamMessages(val messages: List<TeamMessage>) : ChatEffect

    /** The AI's tab tool asked this device for a tab; it waits for the answer, which must always come. */
    data class OpenTab(val request: TabOpenRequest) : ChatEffect

    /** A PPM Assistant screen tool asked this device; it waits for the answer, which must always come. */
    data class AssistantUi(val request: dev.ohmyoops.ppm.protocol.AssistantUiRequest) : ChatEffect

    /** `list_tabs` / `close_tabs` asked this device; it waits for the answer, which must always come. */
    data class Tabs(val request: dev.ohmyoops.ppm.protocol.TabsRequest) : ChatEffect

    /** Worth a sound, and for an approval a toast, when the chat is not in front of the user. */
    data class Attention(val attention: ChatAttention) : ChatEffect

    /** The chat's mode was changed from outside this tab (`permission_mode_changed`): the tab takes [mode] over. */
    data class PermissionModeChanged(val mode: String) : ChatEffect

    /** The CLI would not move a shell call to the background: the tab that asked says so. */
    data class BackgroundRefused(val error: String?) : ChatEffect
}

/** A message the server refused: what was typed, what it quoted, and why ([message]). */
data class RejectedSend(
    val content: String,
    val replyTo: ReplyReference?,
    val message: String,
    /** The turn chips it carried, which go back to the composer with it. */
    val turnRefs: List<TurnReference>? = null,
)

/**
 * What one chat shows, rebuilt from history pages and chat-socket frames. No I/O: frames go in,
 * effects come out, so every rule here runs in a plain unit test. It follows
 * `src/web/hooks/use-chat.ts`. Not thread-safe: one thread (the main one) drives it.
 */
class ChatTranscript(var providerId: String? = null) {
    var items: List<ChatItem> = emptyList()
        private set

    /** The assistant message being streamed; it joins [items] at `done`. */
    var live: TurnBuilder? = null
        private set

    /** When [live] got its first event. */
    var liveStartedAt = 0L
        private set
    var phase: SessionPhase = SessionPhase.IDLE
        private set
    var pendingApproval: ApprovalRequest? = null
        private set

    /**
     * What each shell call of the live turn has printed while it runs, by call (`bash_output`),
     * until its result comes, the turn ends or it is stopped.
     */
    var bashOutput: Map<String, BashPartial> = emptyMap()
        private set

    /** Kept out of [items] so that a history reload cannot erase it. */
    var turnStop: TurnStop? = null
        private set

    /** The last turn's grade when it was rough or failed (ppm/154): one quiet line under the chat while idle. */
    var runOutcome: dev.ohmyoops.ppm.protocol.RunOutcome? = null
        private set

    /**
     * The calls Smart's judge let run, by tool call id (`aiApprovedMarks`): from the greeting, which
     * reads them back from the session trace, and from live `auto_approved` events. Kept out of
     * [items] too, since the transcript has no record of how a call was approved.
     */
    var aiApproved: Map<String, AiApprovedMark> = emptyMap()
        private set
    var title: String? = null
        private set
    var compacting = false
        private set

    /** Seconds the server has waited for a first answer; 0 outside `connecting` (`connectingElapsed`). */
    var connectingElapsed = 0
        private set

    /** What PPM is doing ahead of the provider (`status_update`), shown in place of the phase until the turn's account is known. */
    var statusMessage: String? = null
        private set

    /** A send the server refused, as it was typed and quoted, until the composer takes it back ([takeRejected]). */
    var rejected: RejectedSend? = null
        private set

    /** The commands the AI left running in the background, stopped ones included, as the server's last `background_registry` listed them. */
    var backgroundShells: List<BackgroundShell> = emptyList()
        private set

    /** The CLI's background tasks right now (`background_tasks`), each with its own Stop in the activity chip. */
    var liveTasks: List<LiveBackgroundTask> = emptyList()
        private set

    /** How full the context window was at the last turn's end (`done.contextWindowPct`); null before one ran. */
    var contextWindowPct: Int? = null
        private set

    /** Claude's guess at the next prompt (`prompt_suggestion`), until a turn starts or a message is sent. */
    var promptSuggestion: String? = null
        private set

    /**
     * PPM's next-message suggestion (`next_message_suggestion`, ppm-rs), until a turn starts, a message
     * is sent or the server withdraws it.
     */
    var suggestion: ChatSuggestion? = null
        private set

    /** The next-step box under the last answer (ppm/155), cleared like [suggestion]. */
    var nextStep: NextStepBox? = null
        private set

    /** Turn ids this socket saw start, newest last: a suggestion or box for an older one is out of date. */
    private var seenTurnIds: List<String> = emptyList()

    private fun clearOffers() {
        promptSuggestion = null
        suggestion = null
        nextStep = null
    }

    /** The MCP servers the session's Claude cannot use until someone signs in, as the server last listed them. */
    var mcpNeedsAuth: List<String> = emptyList()
        private set

    /** What decides the effort the session runs at, as the server last said; null while nothing is known. */
    var effortStatus: EffortStatusReport? = null
        private set

    /** The git worktree this chat runs in, once its CLI reported one (`session_worktree`). */
    var worktree: SessionWorktree? = null
        private set

    /**
     * A new Claude chat's choice to run in a worktree of its own (`worktreeWanted`): every message
     * carries a fresh name until the worktree is reported; the server honours only the first turn's.
     */
    var worktreeWanted = false

    /**
     * Which turn each message sent in this chat opened or joined, by the id it was sent under
     * (`turn-binding-store.ts`): from `turn_started`, or replayed in `session_state` to a socket
     * that joined late. Covers the stretch between a send and the history reload that stamps the
     * message with its turn. Newest last, at most [MAX_TURN_BINDINGS].
     */
    var turnBindings: Map<String, String> = emptyMap()
        private set

    private fun bindTurn(clientMessageId: String, turnId: String) {
        if (turnBindings[clientMessageId] == turnId) return
        val next = LinkedHashMap(turnBindings)
        next.remove(clientMessageId)
        next[clientMessageId] = turnId
        while (next.size > MAX_TURN_BINDINGS) next.remove(next.keys.first())
        turnBindings = next
    }

    /** Messages sent while a turn ran, not yet read by the AI: the server's list. */
    val queue = MessageQueue()

    /** Sends the server may still refuse, by id: what a refusal hands back. Kept a minute, 20 at most. */
    private val unanswered = LinkedHashMap<String, Unanswered>()

    /** Index of the first loaded message in the whole transcript; above 0, older ones exist. */
    var historyStart = 0
        private set
    var hasLoadedHistory = false
        private set

    /** The user messages above [historyStart] (`userOrdinalOffset`), so that a window numbers its own as the whole transcript would. */
    var userOrdinalOffset = 0
        private set

    /** What a fork or edit of the first loaded message continues from, when that is not loaded (`historyPredecessorId`). */
    var historyPredecessorId: String? = null
        private set

    /** The edited versions in this session's tree, by user-message ordinal (`versionMap`). */
    var versionMap: Map<Int, VersionGroup> = emptyMap()
        private set

    // Live frames must arrive contiguous. A gap, or a ping counting past what arrived, asks the
    // server once for a snapshot of the running turn.
    var streamSeq = 0
        private set
    private var cursorKnown = false
    private var resyncInFlight = false
    private var resyncTarget = 0
    private var replayTruncated = false
    private var turnFinalized = true

    /** Bumped by anything that makes a history page requested before it out of date. */
    var activity = 0
        private set
    private var historyLoadedAt: Long? = null
    private var localCounter = 0

    val isRunning: Boolean get() = phase.isRunning

    /** The server's `session_state` greeting has come on this socket: what it says of the session is known. */
    var greeted = false
        private set

    // Socket

    /**
     * A new connection: the server greets it with the session state and, when a turn runs, a
     * snapshot. The cursor is learned again from those.
     */
    fun socketOpened() {
        greeted = false
        cursorKnown = false
        resyncInFlight = false
        replayTruncated = false
    }

    fun handle(frame: ChatFrame, now: Long = System.currentTimeMillis()): List<ChatEffect> {
        val effects = mutableListOf<ChatEffect>()
        when (frame) {
            is ChatFrame.Ping -> {
                val seq = frame.streamSeq
                if (seq != null && !replayTruncated) {
                    if (!cursorKnown && !phase.isRunning) {
                        // Nothing is in flight to recover; this is where counting starts.
                        streamSeq = seq
                        cursorKnown = true
                    } else if ((!cursorKnown || seq > streamSeq) && !resyncInFlight) {
                        requestResync(seq, effects)
                    }
                }
            }
            is ChatFrame.Event -> {
                frame.streamSeq?.let { advance(it, effects) }
                apply(frame.event, replaying = false, effects, now)
            }
            is ChatFrame.SessionState -> applySessionState(frame.state, now, effects)
            is ChatFrame.TurnEvents -> applySnapshot(frame.snapshot, now, effects)
            is ChatFrame.PhaseChanged -> {
                connectingElapsed = if (frame.phase == SessionPhase.CONNECTING) frame.elapsed ?: 0 else 0
                applyPhase(frame.phase, effects)
            }
            is ChatFrame.TurnStopped -> turnStop = frame.stop
            // Graded after the turn's `done`, so a new turn may already run: it is about the turn before.
            is ChatFrame.RunGraded -> if (!phase.isRunning) runOutcome = frame.outcome?.takeIf(::showsRunLine)
            is ChatFrame.MessageRejected -> {
                // Without an id, the latest send of the same text and reply (`message_rejected` in use-chat.ts).
                val id = frame.clientMessageId
                    ?: unanswered.entries.lastOrNull { it.value.content == frame.content && it.value.replyTo == frame.replyTo }?.key
                val sent = id?.let(unanswered::remove)
                val index = if (id == null) -1 else items.indexOfLast { it.id == id }
                if (index >= 0) {
                    items = items.toMutableList().also { it.removeAt(index) }
                    if (index == items.size && live == null && phase == SessionPhase.INITIALIZING) phase = SessionPhase.IDLE
                }
                if (sent != null) rejected = RejectedSend(sent.content, sent.replyTo, frame.message, sent.turnRefs ?: frame.turnRefs)
            }
            is ChatFrame.UserMessage -> {
                // One sent from another device, or a queued message (this device's too) that the AI
                // has just started on. The sender's own bubble, when it drew one, carries the same id.
                activity++
                val clientId = frame.clientMessageId
                val drawn = clientId != null && items.any { it.id == clientId }
                // Mid-turn it splits the turn: what streamed so far is its own reply, and the stream
                // after it starts a new one.
                if (phase.isRunning && !drawn) finalizeLive()?.let { splitParts = splitParts + it }
                val last = items.lastOrNull()
                val repeated = clientId == null && last?.role == ChatItem.Role.USER && last.text == frame.content
                if (!drawn && !repeated) appendUser(frame.content, clientId, now)
            }
            is ChatFrame.EffortStatusChanged -> effortStatus = frame.status
            is ChatFrame.QueueState -> queue.replace(frame.queue)
            is ChatFrame.QueueTakenBack -> queue.answered(frame)
            is ChatFrame.QueueEditStarted -> queue.editStarted(frame)
            is ChatFrame.TitleUpdated -> if (frame.title.isNotEmpty()) title = frame.title
            is ChatFrame.ApprovalResolved -> {
                val id = frame.requestId
                val answers = frame.answers
                if (id == null || pendingApproval?.requestId == id) pendingApproval = null
                if (id != null && answers != null) live?.addAnswers(answers, id)
                effects += ChatEffect.Attention(ChatAttention.Answered)
            }
            is ChatFrame.CompactStatus -> compacting = frame.compacting
            is ChatFrame.TabOpen -> effects += ChatEffect.OpenTab(frame.request)
            is ChatFrame.AssistantUi -> effects += ChatEffect.AssistantUi(frame.request)
            is ChatFrame.Tabs -> effects += ChatEffect.Tabs(frame.request)
            is ChatFrame.BackgroundRegistry -> backgroundShells = frame.shells
            is ChatFrame.McpStatus -> mcpNeedsAuth = frame.needsAuth
            is ChatFrame.BackgroundTasks -> liveTasks = frame.tasks
            // It arrives after the turn's `done`: shown only while nothing runs, never a turn.
            is ChatFrame.PromptSuggestion -> if (!phase.isRunning) promptSuggestion = frame.suggestion
            is ChatFrame.WorktreeChanged -> {
                worktree = frame.worktree
                // Made: later messages of this chat carry no request.
                worktreeWanted = false
            }
            is ChatFrame.TurnStarted -> {
                seenTurnIds = NextOffers.rememberTurnId(seenTurnIds, frame.turnId)
                frame.clientMessageId?.let { bindTurn(it, frame.turnId) }
                // A new turn: whatever was suggested after the last one no longer applies.
                suggestion = null
                nextStep = null
            }
            is ChatFrame.NextMessageSuggestion ->
                if (!NextOffers.isStale(frame.suggestion.turnId, seenTurnIds)) suggestion = frame.suggestion
            is ChatFrame.NextMessageSuggestionCleared -> if (suggestion?.id == frame.id) suggestion = null
            is ChatFrame.NextStep -> if (!NextOffers.isStale(frame.box.turnId, seenTurnIds)) nextStep = frame.box
            is ChatFrame.NextStepCleared -> if (nextStep?.id == frame.id) nextStep = null
            is ChatFrame.PermissionModeChanged -> effects += ChatEffect.PermissionModeChanged(frame.mode)
            is ChatFrame.BackgroundToolResult -> if (!frame.backgrounded) effects += ChatEffect.BackgroundRefused(frame.error)
            // Dated when the server took it, on the server's clock: the time cards and history are dated by.
            is ChatFrame.MessageAccepted -> frame.serverTime?.let { at ->
                val index = items.indexOfLast { it.id == frame.clientMessageId }
                if (index >= 0) {
                    val stamp = Instant.ofEpochMilli(at)
                    if (items[index].timestamp != stamp) items = items.toMutableList().also { it[index] = it[index].copy(timestamp = stamp) }
                }
            }
        }
        return effects
    }

    // User actions

    /**
     * The frame that sends [content]. While no turn runs it is shown at once, with [replyTo] quoted
     * above it as the server will store it. While one runs it is queued (`sendMessage`): nothing is
     * drawn, the reply streaming goes on untouched, and the message shows in [queue] until the AI
     * starts on it, when the server's `user_message` puts it in the conversation. [sendNow] has
     * the AI read the queue at once.
     */
    fun send(
        content: String,
        options: TurnOptions = TurnOptions(),
        now: Long = System.currentTimeMillis(),
        replyTo: ReplyReference? = null,
        images: List<InlineImage> = emptyList(),
        imagePaths: List<String> = emptyList(),
        sendNow: Boolean = false,
        turnRefs: List<TurnReference> = emptyList(),
        /** The chat's project, which the bubble's references block names as this one's. */
        ownProject: String? = null,
        /** The queued message this one takes the place of; it goes to the queue even between turns. */
        replacesQueued: String? = null,
    ): ChatClientMessage.Message {
        localCounter++
        val id = "local-user-$localCounter-$now"
        activity++
        turnStop = null
        runOutcome = null
        clearOffers()
        unanswered.values.removeAll { now - it.sentAt >= 60_000 }
        unanswered[id] = Unanswered(content, replyTo, now, turnRefs.takeIf { it.isNotEmpty() })
        if (unanswered.size > 20) unanswered.remove(unanswered.keys.first())
        // Asked for once, by the chat's first message; the server ignores it on any later one.
        val worktreeName = if (worktreeWanted) SessionWorktree.newName(LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault())) else null
        if (phase.isRunning || replacesQueued != null) {
            // A refusal still finds it in [unanswered] and gives its text back.
            return ChatClientMessage.Message(id, content, options, replyTo, images, imagePaths, queued = true, sendNow = sendNow, turnRefs = turnRefs, replacesQueued = replacesQueued, worktree = worktreeName)
        }
        // The server skips a pending approval when a message arrives.
        pendingApproval = null
        phase = SessionPhase.INITIALIZING
        startTurn()
        appendUser(ChatReply.encode(ChatTurnRefs.encode(content, turnRefs, ownProject), replyTo), id, now)
        return ChatClientMessage.Message(id, content, options, replyTo, images, imagePaths, turnRefs = turnRefs, worktree = worktreeName)
    }

    fun respond(request: ApprovalRequest, approved: Boolean, data: JsonElement? = null): ChatClientMessage.ApprovalResponse {
        if (pendingApproval?.requestId == request.requestId) pendingApproval = null
        if (data === ChatClientMessage.ApprovalResponse.REMEMBER) return ChatClientMessage.ApprovalResponse(request.requestId, approved, null, remember = true)
        if (approved && data != null) live?.addAnswers(data, request.requestId)
        return ChatClientMessage.ApprovalResponse(request.requestId, approved, data)
    }

    /** The composer has the refused send back, or has offered it. */
    fun takeRejected() {
        rejected = null
    }

    /** The turn was told to stop: no call streams its output any more (`cancelStreaming`). */
    fun cancelled() {
        bashOutput = emptyMap()
    }

    /** `dismissMessage`: one message out of this view, such as an error's bubble. A reload brings back what history keeps. */
    fun dismissMessage(id: String) {
        items = items.filterNot { it.id == id }
    }

    /** `clearErrors`: every system message out of this view. */
    fun clearErrors() {
        items = items.filterNot { it.role == ChatItem.Role.SYSTEM }
    }

    // History

    /**
     * Shows a history page in place of what is shown, unless something happened since
     * [activity] was read for the request; the next idle reloads it then.
     */
    fun applyHistory(page: HistoryPage, requestedAt: Int, now: Long = System.currentTimeMillis()): Boolean {
        if (requestedAt != activity) return false
        lateOutcomes.clear()
        items = ChatItem.fromPage(page.messages, lateOutcomes)
        // Kept when the server sends none, as the web keeps it.
        page.versionMap?.let { versionMap = it }
        applyWindow(page)
        historyLoadedAt = now
        hasLoadedHistory = true
        if (!phase.isRunning) live = null
        return true
    }

    /**
     * What the chat this one took over from showed (`staleSwap`), kept on screen until this
     * session's history is in: versions of a conversation share their start, so only the end
     * visibly changes, where a loading screen would flash over all of it.
     */
    fun showStale(stale: List<ChatItem>) {
        if (!hasLoadedHistory && items.isEmpty()) items = stale
    }

    /** Adds the page of older messages fetched with `before`, less any already shown. */
    fun prependHistory(page: HistoryPage, before: Int) {
        if (before != historyStart) return
        val have = items.mapTo(HashSet()) { it.id }
        items = ChatItem.fromPage(page.messages, lateOutcomes).filterNot { it.id in have } + items
        applyWindow(page)
    }

    /** `applyHistoryWindow`: where [page] starts, and what goes with that. */
    private fun applyWindow(page: HistoryPage) {
        historyStart = page.start
        userOrdinalOffset = page.userOrdinalOffset
        historyPredecessorId = if (page.start > 0) page.predecessorId else null
    }

    // Before compactions

    /** The conversation before each compaction loaded so far, by the id of the summary it ends at. */
    private var expansions: Map<String, List<ChatItem>> = emptyMap()
    private var shownFor: Pair<List<ChatItem>, Map<String, List<ChatItem>>>? = null
    private var shownItems: List<ChatItem> = emptyList()

    /**
     * What the chat shows (`renderedMessages`): [items], with each loaded segment above the
     * summary it ends at, and a segment's own summary expanded the same way.
     */
    val shown: List<ChatItem>
        get() {
            if (expansions.isEmpty()) return items
            shownFor?.let { (from, with) -> if (from === items && with === expansions) return shownItems }
            val out = ArrayList<ChatItem>(items.size)
            val seen = HashSet<String>()
            fun visit(list: List<ChatItem>) {
                for (item in list) {
                    val before = expansions[item.id]
                    // A segment that somehow held its own summary would otherwise never end.
                    if (!before.isNullOrEmpty() && seen.add(item.id)) visit(before)
                    out += item
                }
            }
            visit(items)
            shownFor = items to expansions
            shownItems = out
            return out
        }

    /** The topmost compact summary shown whose earlier conversation is not loaded (`findTopUnexpandedCompact`). */
    val unexpandedCompact: ChatItem?
        get() = shown.firstOrNull { it.transcriptPath != null && it.id !in expansions }

    /** Shows [messages], read from [path], above the compact summary [compactId] (`expandCompact`). */
    fun expand(compactId: String, path: String, messages: List<HistoryMessage>) {
        val prefix = PreCompact.idPrefix(path)
        expansions = expansions + (compactId to ChatItem.fromPage(messages).map { it.copy(id = prefix + it.id) })
    }

    // Frames

    private fun advance(seq: Int, effects: MutableList<ChatEffect>) {
        when {
            !cursorKnown -> {
                streamSeq = seq
                cursorKnown = true
            }
            // The prefix is gone from the server's buffer; the idle reload fills it in.
            replayTruncated -> streamSeq = maxOf(streamSeq, seq)
            seq == streamSeq + 1 -> streamSeq = seq
            seq > streamSeq && !resyncInFlight -> requestResync(seq, effects)
        }
    }

    private fun requestResync(seq: Int, effects: MutableList<ChatEffect>) {
        resyncInFlight = true
        resyncTarget = seq
        effects += ChatEffect.Send(ChatClientMessage.Resync)
    }

    private fun applySessionState(state: SessionStateFrame, now: Long, effects: MutableList<ChatEffect>) {
        greeted = true
        mcpNeedsAuth = state.mcpNeedsAuth
        // Read back from the session trace on every connect; a greeting without them keeps the ones held.
        state.aiApproved?.let { marks -> aiApproved = marks.associateBy { it.toolUseId } }
        for (binding in state.turnBindings) bindTurn(binding.clientMessageId, binding.turnId)
        // Answers that do not carry the queue leave it as it was.
        state.queue?.let(queue::replace)
        (state.effortStatus as? Reported.Value)?.let { effortStatus = it.value }
        val wasRunning = phase.isRunning
        phase = state.phase
        val stop = state.turnStop
        if (state.phase.isRunning) {
            activity++
            if (!wasRunning) startTurn()
            turnStop = null
            runOutcome = null
            clearOffers()
        } else {
            if (stop is Reported.Value) turnStop = stop.value
            (state.runOutcome as? Reported.Value)?.let { runOutcome = it.value?.takeIf(::showsRunLine) }
            // The server sends the current offers only while idle; a greeting without the field leaves them alone.
            (state.suggestion as? Reported.Value)?.let { r ->
                suggestion = r.value?.takeUnless { NextOffers.isStale(it.turnId, seenTurnIds) }
            }
            (state.nextStep as? Reported.Value)?.let { r ->
                nextStep = r.value?.takeUnless { NextOffers.isStale(it.turnId, seenTurnIds) }
            }
        }
        val stateTitle = state.title
        if (
            !stateTitle.isNullOrEmpty() &&
            stateTitle != "Resumed Chat" &&
            stateTitle != "Chat" &&
            !(providerId == "antigravity" && stateTitle == "New Chat")
        ) {
            title = stateTitle
        }
        val approval = state.pendingApproval
        if (approval is Reported.Value) pendingApproval = approval.value
        compacting = state.compacting
        // A running turn is followed by its snapshot, which sets the cursor.
        if (state.phase.isRunning) return

        // The server was idle when it answered: every frame counted before the resync belonged
        // to a finished turn, which the history holds.
        if (resyncInFlight) {
            streamSeq = maxOf(streamSeq, resyncTarget)
            cursorKnown = true
        }
        val replayWasTruncated = replayTruncated
        resyncInFlight = false
        replayTruncated = false
        val historyFresh = historyLoadedAt?.let { now - it < 5_000 } ?: false
        val needsHistory = idleGreetingNeedsHistory(replayWasTruncated, wasIdle = !wasRunning, historyFresh, state.streamSeq, streamSeq)
        // The greeting names the session's last event number: take it, so the next ping does not
        // read a fresh chat's 0 as a gap and ask for a resync.
        state.streamSeq?.let {
            streamSeq = it
            cursorKnown = true
        }
        if (needsHistory) {
            finalizeLive()
            effects += ChatEffect.ReloadHistory
            // The greeting and the answer to `ready` both say idle; one reload covers both.
            historyLoadedAt = now
        }
    }

    private fun applySnapshot(snapshot: TurnSnapshot, now: Long, effects: MutableList<ChatEffect>) {
        activity++
        if (snapshot.events.isEmpty() && snapshot.userMessage == null) return
        val user = snapshot.userMessage
        if (user != null) {
            // Remove this turn's copy (from history, or streamed here) before the snapshot puts
            // it back, or it shows twice.
            val prompt = items.lastOrNull { it.role == ChatItem.Role.USER && it.text == user }
            if (prompt?.turnId != null && prompt.turnId == items.lastOrNull()?.turnId) runningTurn = prompt.turnId
            var start = items.size
            while (start > 0 && items[start - 1].role == ChatItem.Role.ASSISTANT) start--
            if (start > 0 && items[start - 1].role == ChatItem.Role.USER && items[start - 1].text == user) {
                items = items.subList(0, start - 1).toList()
            }
            val last = items.lastOrNull()
            if (!(last?.role == ChatItem.Role.USER && last.text == user)) appendUser(user, now = now)
        }
        live = null
        for (event in snapshot.events) apply(event, replaying = true, effects, now)
        replayTruncated = snapshot.truncated
        val seq = snapshot.streamSeq
        if (!snapshot.truncated && seq != null) {
            streamSeq = seq
            cursorKnown = true
        }
        resyncInFlight = false
    }

    private fun applyPhase(next: SessionPhase, effects: MutableList<ChatEffect>) {
        val wasRunning = phase.isRunning
        phase = next
        if (next.isRunning) {
            activity++
            turnStop = null
            runOutcome = null
            clearOffers()
            if (!wasRunning) startTurn()
            return
        }
        val replayWasTruncated = replayTruncated
        resyncInFlight = false
        replayTruncated = false
        compacting = false
        statusMessage = null
        // A turn can end after frames were lost (no `done` seen): reconcile from history.
        if (replayWasTruncated || (wasRunning && !turnFinalized)) {
            finalizeLive()
            effects += ChatEffect.ReloadHistory
        }
    }

    /** What messages sent mid-turn cut off the running turn and saved ([runningParts]). */
    private var splitParts = emptySet<String>()

    /** The running turn's id, where a snapshot took the history message that named it. */
    private var runningTurn: String? = null

    /** The results history brought back apart from their calls, for older pages read later. */
    private val lateOutcomes = HashMap<String, ToolOutcome>()

    /**
     * The saved answers that are still the running turn's (`liveMessageIds`): the last ones of the
     * chat, and before a message sent mid-turn the parts it cut off, known from when it arrived or,
     * in history, by the turn's id.
     */
    val runningParts: Set<String>
        get() {
            if (!phase.isRunning) return emptySet()
            val parts = HashSet<String>()
            val turns = HashSet<String>()
            runningTurn?.let(turns::add)
            // The answer being streamed is the last message: what is under it is a message before.
            var joined = false
            for (item in items.asReversed()) {
                if (item.role != ChatItem.Role.ASSISTANT) {
                    joined = true
                    continue
                }
                if (joined && item.id !in splitParts && item.turnId?.let { it in turns } != true) break
                parts += item.id
                item.turnId?.let(turns::add)
            }
            return parts
        }

    private fun startTurn() {
        turnFinalized = false
        splitParts = emptySet()
        runningTurn = null
    }

    private fun apply(event: ChatEvent, replaying: Boolean, effects: MutableList<ChatEffect>, now: Long) {
        if (event is ChatEvent.ToolResult) event.toolUseId?.let { if (it in bashOutput) bashOutput = bashOutput - it }
        if (event is ChatEvent.AutoApproved && event.byJudge) {
            event.toolUseId?.let { id -> aiApproved = aiApproved + (id to AiApprovedMark(id, event.tool, event.reason ?: event.label, event.requestId)) }
        }
        when (event) {
            // One line at the head of the answer: the turn goes on in a new Claude session.
            is ChatEvent.SessionRecovered -> addToLive(event, now)
            is ChatEvent.Text, is ChatEvent.Thinking, is ChatEvent.ToolUse, is ChatEvent.ToolResult, is ChatEvent.AccountRetry, is ChatEvent.AutoApproved -> {
                val parent = parentOf(event)
                when {
                    parent != null -> routeChild(parent, event)
                    event !is ChatEvent.ToolResult || !lateResult(event) -> addToLive(event, now)
                }
            }
            // Only while its card still runs: a backgrounded command prints on after its result.
            is ChatEvent.BashOutput -> if (live?.unanswered(event.toolUseId)?.name in SHELL_TOOLS) {
                val id = event.toolUseId
                bashOutput = bashOutput + (id to (bashOutput[id]?.plus(event.content, event.lineCount) ?: BashPartial.of(event.content, event.lineCount)))
            }
            is ChatEvent.SubagentStatus -> if (live?.setBgStatus(event.toolUseId, event.status) != true) {
                updateFinalizedAgent(event.toolUseId) { it.copy(bgStatus = event.status) }
            }
            is ChatEvent.Error -> {
                val parent = event.parent
                when {
                    // Claude Code lost this chat: the turn-stop note at the end of the conversation
                    // says so and offers the way out, so no error line repeats it.
                    parent == null && TurnStops.isSessionMissingMessage(event.message) -> Unit
                    // A subagent's error is its card's, never a line of the turn.
                    parent != null -> routeChild(parent, event)
                    live != null || phase.isRunning -> addToLive(event, now)
                    items.lastOrNull().let { it?.role != ChatItem.Role.SYSTEM || it.text != event.message } -> {
                        // A message of its own, as history keeps one; the same error twice in a row shows once.
                        localCounter++
                        items = items + ChatItem(
                            id = "local-error-$localCounter",
                            role = ChatItem.Role.SYSTEM,
                            blocks = listOf(ChatBlock.Text(event.message)),
                            timestamp = Instant.now(),
                        )
                    }
                }
            }
            is ChatEvent.Approval -> {
                addToLive(event, now)
                // On replay, `session_state.pendingApproval` is the authority.
                if (!replaying) {
                    pendingApproval = event.request
                    effects += ChatEffect.Attention(ChatAttention.Asked(event.request))
                }
            }
            // A subagent's own end finishes nothing of the turn.
            is ChatEvent.Done -> if (event.parent == null) {
                // A second `done` for the same turn (provider, then the stream loop) finds the phase idle.
                if (phase != SessionPhase.IDLE) {
                    effects += ChatEffect.Attention(ChatAttention.Done)
                    event.contextWindowPct?.let { contextWindowPct = it }
                }
                finalizeLive(event.lastMessageUuid, event.usage)
                turnFinalized = true
                statusMessage = null
                bashOutput = emptyMap()
            }
            is ChatEvent.StatusUpdate -> statusMessage = event.message + (event.accountLabel?.takeIf { it.isNotEmpty() }?.let { " ($it)" } ?: "")
            is ChatEvent.AccountInfo -> statusMessage = null
            is ChatEvent.SessionMigrated -> effects += ChatEffect.AdoptSessionId(event.newSessionId)
            is ChatEvent.TeamDetected -> effects += ChatEffect.TeamDetected(event.teamName)
            is ChatEvent.TeamInbox -> effects += ChatEffect.TeamMessages(event.messages)
            is ChatEvent.Other -> Unit
        }
    }

    private fun parentOf(event: ChatEvent): String? = when (event) {
        is ChatEvent.Text -> event.parent
        is ChatEvent.Thinking -> event.parent
        is ChatEvent.ToolUse -> event.parent
        is ChatEvent.ToolResult -> event.parent
        else -> null
    }

    /**
     * A subagent's event, on its card. A backgrounded agent works on after the turn that started it
     * ended: its events then go on that turn's card (`routeToFinalizedParent`).
     */
    private fun routeChild(parent: String, event: ChatEvent) {
        if (live?.hasAgent(parent) != true) childFinalized(parent, event)
        live?.add(event)
    }

    private fun childFinalized(parent: String, event: ChatEvent) {
        // The live turn drops a question's call; so does a finished one.
        if (event is ChatEvent.ToolUse && event.name == "AskUserQuestion") return
        updateFinalizedAgent(parent) { it.withChild(parent, event) ?: it }
    }

    /** The newest message whose own Agent/Task card is the call [toolUseId], with that card changed. */
    private fun updateFinalizedAgent(toolUseId: String, change: (ToolBlock) -> ToolBlock) {
        updateSavedCall({ it.isAgent && it.toolUseId == toolUseId }, change)
    }

    /** A result whose call is in a saved part of the turn goes on that card (`lateResults`). */
    private fun lateResult(result: ChatEvent.ToolResult): Boolean {
        val id = result.toolUseId ?: return false
        if (live?.hasCall(id) == true) return false
        return updateSavedCall({ it.requestId == null && it.toolUseId == id }) { it.copy(result = result.outcome) }
    }

    /** The newest saved answer with a call [isCall] finds, that call changed; false when none has one. */
    private fun updateSavedCall(isCall: (ToolBlock) -> Boolean, change: (ToolBlock) -> ToolBlock): Boolean {
        fun found(block: ChatBlock) = block is ChatBlock.Tool && isCall(block.tool)
        val index = items.indexOfLast { item -> item.role == ChatItem.Role.ASSISTANT && item.blocks.any(::found) }
        if (index < 0) return false
        val item = items[index]
        val blocks = item.blocks.map { if (found(it)) ChatBlock.Tool(change((it as ChatBlock.Tool).tool)) else it }
        if (blocks != item.blocks) items = items.toMutableList().also { it[index] = item.copy(blocks = blocks) }
        return true
    }

    private fun addToLive(event: ChatEvent, now: Long) {
        val turn = live ?: TurnBuilder(live = true).also {
            live = it
            liveStartedAt = now
        }
        turn.add(event)
    }

    /**
     * The streamed answer as a message: stamped when it began streaming, as the web stamps it, and
     * with the SDK's id once `done` names it, which is what finds it again after a reload.
     */
    private fun finalizeLive(sdkUuid: String? = null, usage: TurnUsage? = null): String? {
        val turn = live ?: return null
        live = null
        if (turn.isEmpty) return null
        localCounter++
        items = items + ChatItem(
            "local-assistant-$localCounter", ChatItem.Role.ASSISTANT, turn.blocks, Instant.ofEpochMilli(liveStartedAt),
            sdkUuid = sdkUuid, answerText = turn.answerText, taskCalls = turn.taskCalls, usage = usage,
        )
        return items.last().id
    }

    private fun appendUser(content: String, id: String? = null, now: Long) {
        localCounter++
        items = items + ChatItem(id ?: "local-user-$localCounter", ChatItem.Role.USER, listOf(ChatBlock.Text(content)), Instant.ofEpochMilli(now))
    }

    private class Unanswered(val content: String, val replyTo: ReplyReference?, val sentAt: Long, val turnRefs: List<TurnReference>? = null)

    companion object {
        /** Bindings kept per chat; old ones are only ever asked about by a Copy turn link (`MAX_BINDINGS`). */
        const val MAX_TURN_BINDINGS = 500
    }
}
