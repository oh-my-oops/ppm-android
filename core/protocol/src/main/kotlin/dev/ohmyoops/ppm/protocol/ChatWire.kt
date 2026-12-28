package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The server owns the phase; [IDLE] is the only one in which no turn runs. */
enum class SessionPhase(val wire: String) {
    INITIALIZING("initializing"),
    CONNECTING("connecting"),
    THINKING("thinking"),
    STREAMING("streaming"),
    IDLE("idle");

    val isRunning: Boolean get() = this != IDLE

    companion object {
        /** A phase this app does not know yet still means a turn is running. */
        fun fromWire(wire: String?): SessionPhase = entries.firstOrNull { it.wire == wire } ?: THINKING
    }
}

/**
 * How the last turn ended, when an error ended it. No transcript records it, so it is kept
 * apart from the messages and survives a history reload.
 */
data class TurnStop(
    val message: String,
    val subtype: String? = null,
    /** When the turn ended (epoch ms): a note put away is put away for this stop only. */
    val at: Long? = null,
) {
    companion object {
        fun from(json: JsonElement?): TurnStop? {
            val message = json["message"].string ?: return null
            return TurnStop(message, json["subtype"].string, json["at"].long)
        }
    }
}

/** A field some frames carry and others leave out: leaving it out must not clear it. */
sealed interface Reported<out T> {
    data object NotReported : Reported<Nothing>
    data class Value<T>(val value: T?) : Reported<T>
}

/**
 * What the server knows about a session's prompt cache (`PromptCacheState`). Times are the
 * server's epoch milliseconds.
 */
data class PromptCacheState(
    /** An hour on a subscription, five minutes on an API key. */
    val ttlMs: Double,
    /** When the last turn completed: when the cache was last written. */
    val lastTurnEndedAt: Double? = null,
    /** A running session total, only a floor for "has this cached anything"; never shown. */
    val billedPrefixTokens: Double? = null,
    /** What the last turn held; the figure that may be shown. */
    val contextTokens: Double? = null,
    /** Set while a compaction nothing has followed yet makes the cache useless. */
    val compactedAt: Double? = null,
) {
    companion object {
        fun from(json: JsonElement?): PromptCacheState? {
            val ttl = json["ttlMs"].double ?: return null
            return PromptCacheState(
                ttlMs = ttl,
                lastTurnEndedAt = json["lastTurnEndedAt"].double,
                billedPrefixTokens = json["billedPrefixTokens"].double,
                contextTokens = json["contextTokens"].double,
                compactedAt = json["compactedAt"].double,
            )
        }
    }
}

/**
 * A message sent while the AI was working, waiting to reach it (`src/shared/chat-queue.ts`). The
 * server holds the list per session and sends it whole, so every device shows the same stack.
 */
data class QueuedMessage(
    /** The server's id for it, which Edit and Remove name. */
    val id: String,
    /** As the server stores it: a reply or turn references ride in it as blocks. */
    val content: String,
    val imageCount: Int = 0,
    /** The sending device's id for it, which the echo carries when the AI starts on it. */
    val clientMessageId: String? = null,
    val queuedAt: String? = null,
    /** Kept through a Stop: it goes out only when the person sends it (Send now) or edits it. */
    val paused: Boolean = false,
    /** Who queued it: nothing or `user` for a person; another name for the AI or PPM itself. */
    val from: String? = null,
    /** Held by the server while a device edits it. */
    val editing: Boolean = false,
) {
    /** What the AI or PPM queued is not the person's to rewrite (`canEditQueued`). */
    val canEdit: Boolean get() = from == null || from == "user"

    companion object {
        fun from(json: JsonElement?): QueuedMessage? {
            val id = json["id"].string ?: return null
            return QueuedMessage(
                id = id,
                content = json["content"].string ?: "",
                imageCount = json["imageCount"].int ?: 0,
                clientMessageId = json["clientMessageId"].string,
                queuedAt = json["queuedAt"].string,
                paused = json["paused"].bool == true,
                from = json["from"].string,
                editing = json["editing"].bool == true,
            )
        }

        /** Null for anything but an array: a frame that leaves the queue out leaves it as it was. */
        fun list(json: JsonElement?): List<QueuedMessage>? = (json as? JsonArray)?.mapNotNull(::from)
    }
}

/** A setting that decides a Claude session's effort, and where it is written (`EffortSetting`). */
data class EffortSettingReport(val value: String, val source: String, val file: String? = null) {
    companion object {
        fun from(json: JsonElement?): EffortSettingReport? {
            val value = json["value"].string ?: return null
            return EffortSettingReport(value, json["source"].string ?: "", json["file"].string)
        }
    }
}

/** The running CLI's own answer: the effort it was started with and the one it sends. */
data class ObservedEffort(val requested: String?, val applied: String?, val model: String? = null)

/**
 * What decides the effort a Claude session actually runs at (`src/shared/effort-status.ts`): the
 * `CLAUDE_CODE_EFFORT_LEVEL` variable, a settings file's `maxEffortLevel`, and the CLI's own answer.
 */
data class EffortStatusReport(
    val env: EffortSettingReport? = null,
    val cap: EffortSettingReport? = null,
    val observed: ObservedEffort? = null,
    /** Levels the model runs as themselves, empty when it takes none; null when the CLI did not say. */
    val supported: List<String>? = null,
) {
    companion object {
        /** Null for anything but an object: the server's `null`, which means nothing is known. */
        fun from(json: JsonElement?): EffortStatusReport? {
            if (json !is JsonObject) return null
            val observed = json["observed"] as? JsonObject
            return EffortStatusReport(
                env = EffortSettingReport.from(json["env"]),
                cap = EffortSettingReport.from(json["cap"]),
                observed = observed?.let { ObservedEffort(it["requested"].string, it["applied"].string, it["model"].string) },
                supported = (json["supported"] as? JsonArray)?.mapNotNull { it.string },
            )
        }
    }
}

data class SessionStateFrame(
    val sessionId: String? = null,
    val phase: SessionPhase = SessionPhase.IDLE,
    val title: String? = null,
    val pendingApproval: Reported<ApprovalRequest> = Reported.NotReported,
    val turnStop: Reported<TurnStop> = Reported.NotReported,
    /** How the last turn was graded (ppm/154), sent while idle; a greeting without it says nothing. */
    val runOutcome: Reported<RunOutcome> = Reported.NotReported,
    val compacting: Boolean = false,
    /** The session's model and effort, its own or else its provider's default. */
    val model: String? = null,
    val effort: String? = null,
    /** Whether thinking is on for it. */
    val thinking: Boolean? = null,
    /**
     * Left out of the answers to a model, effort or thinking change, which the web reads as
     * "nothing known" — and a cache written for another model is no use anyway.
     */
    val promptCache: PromptCacheState? = null,
    /**
     * The MCP servers the session's Claude cannot use until someone signs in. Every greeting says
     * it; one that leaves it out (a session no chat has opened yet) means none, as on the web.
     */
    val mcpNeedsAuth: List<String> = emptyList(),
    /** What decides the effort the session runs at; a frame without the key leaves it as it was. */
    val effortStatus: Reported<EffortStatusReport> = Reported.NotReported,
    /** The session's queue; null when this greeting does not carry it, which leaves it as it was. */
    val queue: List<QueuedMessage>? = null,
    /** Which turn each recent message opened (`turnBindings`), for a socket that joined after its `turn_started`. */
    val turnBindings: List<TurnBinding> = emptyList(),
    /**
     * The last event number the session broadcast: a chat holding the same number has missed
     * nothing (`idleGreetingNeedsHistory`). Null from a server older than the field.
     */
    val streamSeq: Int? = null,
    /** The server's clock (epoch ms) when it sent this (`noteServerTime`); null from an older server. */
    val serverTime: Long? = null,
    /** The calls Smart's judge let run, read back from the session trace; null when this greeting does not carry them. */
    val aiApproved: List<AiApprovedMark>? = null,
    /** The next-message suggestion on offer (ppm-rs, idle only); not reported leaves the one shown alone. */
    val suggestion: Reported<ChatSuggestion> = Reported.NotReported,
    /** The next-step box under the last answer (ppm/155); not reported leaves it as it was. */
    val nextStep: Reported<NextStepBox> = Reported.NotReported,
)

/** A sent message's turn (`turn_started`): the client id it was sent under, and the turn it opened or joined. */
data class TurnBinding(val clientMessageId: String, val turnId: String) {
    companion object {
        fun from(json: JsonElement?): TurnBinding? {
            val turnId = json["turnId"].string?.takeIf { FromSessionReference.TURN_ID_RE.matches(it) } ?: return null
            val clientId = json["clientMessageId"].string?.takeIf { it.isNotEmpty() } ?: return null
            return TurnBinding(clientId, turnId)
        }

        fun list(json: JsonElement?): List<TurnBinding> = json.array.orEmpty().mapNotNull(::from)
    }
}

/** `turn_events`: every buffered event of the running turn — a full snapshot, not a delta. */
data class TurnSnapshot(
    val events: List<ChatEvent>,
    val userMessage: String?,
    val streamSeq: Int?,
    /** The buffer is bounded; frames past it come back only with the idle history reload. */
    val truncated: Boolean,
)

/** A frame from `/ws/project/:p/chat/:id`. */
sealed interface ChatFrame {
    data class Event(val event: ChatEvent, val streamSeq: Int?) : ChatFrame
    data class SessionState(val state: SessionStateFrame) : ChatFrame
    data class TurnEvents(val snapshot: TurnSnapshot) : ChatFrame
    /** [elapsed]: seconds the server has waited for a first answer, sent every 5 s while `connecting`. */
    data class PhaseChanged(val phase: SessionPhase, val elapsed: Int? = null) : ChatFrame
    data class Ping(val streamSeq: Int?) : ChatFrame
    data class TurnStopped(val stop: TurnStop?) : ChatFrame
    /** `run_outcome`: the scorecard graded the turn that just ended (ppm/154). */
    data class RunGraded(val outcome: RunOutcome?) : ChatFrame
    /** The server refused a message; [content] and [replyTo] are the message as it arrived. */
    data class MessageRejected(
        val clientMessageId: String?,
        val message: String,
        val content: String? = null,
        val replyTo: ReplyReference? = null,
        /** The turn chips the message carried. */
        val turnRefs: List<dev.ohmyoops.ppm.protocol.generated.TurnReference>? = null,
    ) : ChatFrame

    /**
     * A message opened or joined a turn (`turn_started`). [clientMessageId] is the id the sending
     * device gave it, so a queued message is never bound to the turn that ran when it was sent.
     */
    data class TurnStarted(val turnId: String, val clientMessageId: String?) : ChatFrame
    /**
     * A message entering the conversation that this device did not draw: one sent from another
     * device, or a queued one (this device's too) the AI has just started on. [clientMessageId] is
     * the sending device's id for it.
     */
    data class UserMessage(val content: String, val clientMessageId: String? = null) : ChatFrame

    /** What decides the session's effort, again (`effort_status`): at every turn's start, from the CLI itself. */
    data class EffortStatusChanged(val status: EffortStatusReport?) : ChatFrame

    /** The session's queue, whole (`queue_state`), whenever it changes. */
    data class QueueState(val queue: List<QueuedMessage>) : ChatFrame

    /**
     * The answer to this device's `queue_take_back`: the message's [content] for the composer, or
     * [error] when the AI had already started on it.
     */
    data class QueueTakenBack(val id: String, val content: String?, val error: String?) : ChatFrame
    data class TitleUpdated(val title: String) : ChatFrame

    /** The answer to this device's `queue_edit_start`; [error] when the message could not be held. */
    data class QueueEditStarted(val id: String, val error: String?) : ChatFrame

    /** [answers] when a question was answered, from this device or another. */
    data class ApprovalResolved(val requestId: String?, val answers: JsonElement?) : ChatFrame
    data class CompactStatus(val compacting: Boolean) : ChatFrame

    /** The AI asked this device to open a tab ([TabOpenRequest]); its tool waits for the answer. */
    data class TabOpen(val request: TabOpenRequest) : ChatFrame

    /** A PPM Assistant screen tool asked this device ([AssistantUiRequest]); it waits for the answer. */
    data class AssistantUi(val request: AssistantUiRequest) : ChatFrame

    /** `list_tabs` / `close_tabs` asked every device showing the chat ([TabsRequest]); each answers for its own tabs. */
    data class Tabs(val request: TabsRequest) : ChatFrame

    /**
     * Every background command the session has, whole (`background_registry`): sent when one
     * starts, is asked to stop or stops, and to a client that connects while any are known.
     */
    data class BackgroundRegistry(val shells: List<BackgroundShell>) : ChatFrame

    /**
     * The MCP servers the session's Claude cannot use until someone signs in (`mcp_status`), the
     * whole list each time: from its `init`, and again after a sign-in anywhere.
     */
    data class McpStatus(val needsAuth: List<String>) : ChatFrame

    /** The CLI's background tasks right now, the whole list each time (`background_tasks`). */
    data class BackgroundTasks(val tasks: List<LiveBackgroundTask>) : ChatFrame

    /**
     * The server took a message this socket sent (`message_accepted`), at [serverTime] on its own
     * clock, which dates the sent bubble as cards and history are dated.
     */
    data class MessageAccepted(val clientMessageId: String, val serverTime: Long?) : ChatFrame
    /** Claude's guess at the person's next prompt, sent after a turn (`prompt_suggestion`). */
    data class PromptSuggestion(val suggestion: String) : ChatFrame
    /** The git worktree the chat's CLI works in (`session_worktree`): once it made one, and to every client that connects after. */
    data class WorktreeChanged(val worktree: SessionWorktree) : ChatFrame

    /**
     * The chat's mode was changed from outside this tab (`permission_mode_changed`: the PPM Assistant,
     * a manager chat, `ppm chat mode`): the tab takes it over, so its next message does not undo it.
     */
    data class PermissionModeChanged(val mode: String) : ChatFrame

    /** The answer to this device's `background_tool` (ppm/152); a move that worked shows as the call's own result. */
    data class BackgroundToolResult(val backgrounded: Boolean, val error: String?) : ChatFrame

    /** PPM's guess at the person's next message (`next_message_suggestion`, ppm-rs), any provider. */
    data class NextMessageSuggestion(val suggestion: ChatSuggestion) : ChatFrame
    /** A suggestion withdrawn (`next_message_suggestion_cleared`): only the one with [id] goes. */
    data class NextMessageSuggestionCleared(val id: String?) : ChatFrame
    /** The next-step box under the last answer (`next_step`, ppm/155). */
    data class NextStep(val box: NextStepBox) : ChatFrame
    /** The box withdrawn (`next_step_cleared`): only the one with [id] goes. */
    data class NextStepCleared(val id: String?) : ChatFrame

    companion object {
        /** A list of server names; anything but an array is none (`Array.isArray(list) ? list : []`). */
        private fun names(json: JsonElement?): List<String> = json.array.orEmpty().mapNotNull { it.string }

        fun from(json: JsonElement): ChatFrame {
            val seq = json["streamSeq"].int
            return when (json["type"].string ?: "") {
                "session_state" -> SessionState(
                    SessionStateFrame(
                        sessionId = json["sessionId"].string,
                        phase = SessionPhase.fromWire(json["phase"].string),
                        title = json["sessionTitle"].string,
                        pendingApproval = json["pendingApproval"]
                            ?.let { Reported.Value(ApprovalRequest.from(it)) } ?: Reported.NotReported,
                        turnStop = json["turnStop"]?.let { Reported.Value(TurnStop.from(it)) } ?: Reported.NotReported,
                        runOutcome = json["runOutcome"]?.let { Reported.Value(RunOutcome.from(it)) } ?: Reported.NotReported,
                        compacting = json["compactStatus"].string == "compacting",
                        model = json["model"].string?.ifEmpty { null },
                        effort = json["effort"].string?.ifEmpty { null },
                        thinking = json["thinking"].bool,
                        promptCache = PromptCacheState.from(json["promptCache"]),
                        mcpNeedsAuth = names(json["mcpNeedsAuth"]),
                        queue = QueuedMessage.list(json["queue"]),
                        turnBindings = TurnBinding.list(json["turnBindings"]),
                        streamSeq = seq,
                        serverTime = json["serverTime"].long?.takeIf { it > 0 },
                        aiApproved = if ((json as? JsonObject)?.containsKey("aiApproved") == true) AiApprovedMark.list(json["aiApproved"]) else null,
                        effortStatus = if ((json as? JsonObject)?.containsKey("effortStatus") == true) {
                            Reported.Value(EffortStatusReport.from(json["effortStatus"]))
                        } else {
                            Reported.NotReported
                        },
                        suggestion = if ((json as? JsonObject)?.containsKey("suggestion") == true) {
                            Reported.Value(ChatSuggestion.from(json["suggestion"]))
                        } else {
                            Reported.NotReported
                        },
                        nextStep = if ((json as? JsonObject)?.containsKey("nextStep") == true) {
                            Reported.Value(NextStepBox.from(json["nextStep"]))
                        } else {
                            Reported.NotReported
                        },
                    ),
                )
                "turn_events" -> TurnEvents(
                    TurnSnapshot(
                        events = json["events"].array.orEmpty().map(ChatEvent::from),
                        userMessage = json["userMessage"].string,
                        streamSeq = seq,
                        truncated = json["truncated"].bool ?: false,
                    ),
                )
                "phase_changed" -> PhaseChanged(SessionPhase.fromWire(json["phase"].string), json["elapsed"].int)
                "ping" -> Ping(seq)
                "turn_stop" -> TurnStopped(TurnStop.from(json["stop"]))
                "run_outcome" -> RunGraded(RunOutcome.from(json["outcome"]))
                "message_rejected" -> MessageRejected(
                    clientMessageId = json["clientMessageId"].string,
                    message = json["message"].string ?: "Message could not be sent",
                    content = json["content"].string,
                    replyTo = ReplyReference.from(json["replyTo"]),
                    turnRefs = ChatTurnRefs.validateAll(json["turnRefs"]),
                )
                "turn_started" -> json["turnId"].string?.takeIf { FromSessionReference.TURN_ID_RE.matches(it) }
                    ?.let { TurnStarted(it, json["clientMessageId"].string?.takeIf(String::isNotEmpty)) }
                    ?: Event(ChatEvent.from(json), seq)
                "message_accepted" -> json["clientMessageId"].string?.takeIf(String::isNotEmpty)
                    ?.let { MessageAccepted(it, json["serverTime"].long?.takeIf { t -> t > 0 }) }
                    ?: Event(ChatEvent.from(json), seq)
                "user_message" -> UserMessage(json["content"].string ?: "", json["clientMessageId"].string)
                "queue_state" -> QueuedMessage.list(json["queue"])?.let(::QueueState) ?: Event(ChatEvent.from(json), seq)
                "effort_status" -> EffortStatusChanged(EffortStatusReport.from(json["status"]))
                "queue_edit_started" -> QueueEditStarted(json["id"].string ?: "", json["error"].string)
                "queue_taken_back" -> QueueTakenBack(json["id"].string ?: "", json["content"].string, json["error"].string)
                "title_updated" -> TitleUpdated(json["title"].string ?: "")
                "approval_resolved" -> {
                    val answers = if (json["approved"].bool == true) json["answers"] else null
                    ApprovalResolved(json["requestId"].string, answers?.takeIf { it !is JsonNull })
                }
                "compact_status" -> CompactStatus(json["status"].string == "compacting")
                "tab_open" -> TabOpenRequest.from(json)?.let(::TabOpen) ?: Event(ChatEvent.from(json), seq)
                "assistant_ui" -> AssistantUiRequest.from(json)?.let(::AssistantUi) ?: Event(ChatEvent.from(json), seq)
                "tabs_request" -> TabsRequest.from(json)?.let(::Tabs) ?: Event(ChatEvent.from(json), seq)
                "background_registry" -> BackgroundRegistry(json["shells"].array.orEmpty().mapNotNull(BackgroundShell::from))
                "mcp_status" -> McpStatus(names(json["needsAuth"]))
                "background_tasks" -> BackgroundTasks(LiveBackgroundTask.list(json["tasks"]))
                "prompt_suggestion" -> json["suggestion"].string?.let(::PromptSuggestion) ?: Event(ChatEvent.from(json), seq)
                "session_worktree" -> SessionWorktree.from(json["worktree"])?.let(::WorktreeChanged) ?: Event(ChatEvent.from(json), seq)
                "next_message_suggestion" -> ChatSuggestion.from(json)?.let(::NextMessageSuggestion) ?: Event(ChatEvent.from(json), seq)
                "next_message_suggestion_cleared" -> NextMessageSuggestionCleared(json["id"].string)
                "next_step" -> NextStepBox.from(json)?.let(::NextStep) ?: Event(ChatEvent.from(json), seq)
                "next_step_cleared" -> NextStepCleared(json["id"].string)
                "background_tool_result" -> BackgroundToolResult(json["backgrounded"].bool != false, json["error"].string)
                "permission_mode_changed" -> json["mode"].string?.takeIf { it.isNotEmpty() }?.let(::PermissionModeChanged) ?: Event(ChatEvent.from(json), seq)
                else -> Event(ChatEvent.from(json), seq)
            }
        }
    }
}

/**
 * The choices a message carries (`TurnSettings` plus the composer's mode); a value left null is
 * left out of the frame. A message carries no priority: Queue and Send now are the only two ways
 * a message sent during a turn goes ([ChatClientMessage.Message.queued], `sendNow`).
 */
data class TurnOptions(
    /** `default`, `acceptEdits`, `plan` or `bypassPermissions`; without one the server uses the session's last, then its config. */
    val permissionMode: String? = null,
    val model: String? = null,
    val effort: String? = null,
    val thinking: Boolean? = null,
)

/** A frame this app sends on the chat socket. */
sealed interface ChatClientMessage {
    val json: JsonObject

    data object Ready : ChatClientMessage {
        override val json get() = buildJsonObject { put("type", "ready") }
    }

    data object Resync : ChatClientMessage {
        override val json get() = buildJsonObject { put("type", "resync") }
    }

    data object Cancel : ChatClientMessage {
        override val json get() = buildJsonObject { put("type", "cancel") }
    }

    /** "Run in background" on a running shell call (ppm/152): a Claude chat's live CLI moves it. */
    data class BackgroundTool(val toolUseId: String) : ChatClientMessage {
        override val json get() = buildJsonObject {
            put("type", "background_tool")
            put("toolUseId", toolUseId)
        }
    }

    /** What became of a next-message suggestion (`suggestion_feedback`): `used` or `dismissed`. */
    data class SuggestionFeedback(val id: String, val action: String) : ChatClientMessage {
        override val json get() = buildJsonObject {
            put("type", "suggestion_feedback")
            put("id", id)
            put("action", action)
        }
    }

    /**
     * [replyTo] travels beside the text, which is sent without it; the server checks it belongs to
     * this chat. [images] ride in the frame itself; [imagePaths] name the uploaded copies for a
     * provider that takes a file rather than a payload (codex).
     */
    data class Message(
        val clientMessageId: String,
        val content: String,
        val options: TurnOptions = TurnOptions(),
        val replyTo: ReplyReference? = null,
        val images: List<InlineImage> = emptyList(),
        val imagePaths: List<String> = emptyList(),
        /**
         * Sent while a turn runs: the server queues it and echoes it to every device, this one
         * included, when the AI starts on it. Nothing is drawn for it here until then.
         */
        val queued: Boolean = false,
        /** With [queued]: the AI reads the queue at once (Claude Code's Send now). */
        val sendNow: Boolean = false,
        /** Turns of other sessions the message points at; the server checks them and grants their read. */
        val turnRefs: List<dev.ohmyoops.ppm.protocol.generated.TurnReference> = emptyList(),
        /** An Assistant session's picture of this device's screen, sent with every message (`uiSummary`). */
        val uiSummary: JsonObject? = null,
        /** A new Claude chat's first message: run the chat in a git worktree of its own with this name ([SessionWorktree.newName]). */
        val worktree: String? = null,
        /** With [queued]: the queued message this one takes the place of, after Edit. */
        val replacesQueued: String? = null,
    ) : ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "message")
                put("clientMessageId", clientMessageId)
                put("content", content)
                if (queued) put("queued", true)
                if (queued && sendNow) put("sendNow", true)
                replacesQueued?.let { put("replacesQueued", it) }
                options.permissionMode?.let { put("permissionMode", it) }
                if (images.isNotEmpty()) {
                    put(
                        "images",
                        buildJsonArray {
                            for (image in images) {
                                add(buildJsonObject {
                                    put("data", image.data)
                                    put("mediaType", image.mediaType)
                                })
                            }
                        },
                    )
                }
                if (imagePaths.isNotEmpty()) put("imagePaths", buildJsonArray { imagePaths.forEach { add(it) } })
                replyTo?.let { put("replyTo", it.toJson()) }
                if (turnRefs.isNotEmpty()) WireJson.parseOrNull(ChatTurnRefs.toJsonArray(turnRefs))?.let { put("turnRefs", it) }
                options.model?.let { put("model", it) }
                options.effort?.let { put("effort", it) }
                options.thinking?.let { put("thinking", it) }
                uiSummary?.let { put("uiSummary", it) }
                worktree?.let { put("worktree", it) }
            }
    }

    /** Takes a queued message back; the server answers this device with `queue_taken_back`. */
    data class QueueTakeBack(val id: String, val discard: Boolean = false) : ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "queue_take_back")
                put("id", id)
                if (discard) put("discard", true)
            }
    }

    /** Holds a queued message while it is edited here; answered with `queue_edit_started`. */
    data class QueueEditStart(val id: String) : ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "queue_edit_start")
                put("id", id)
            }
    }

    data class QueueEditCancel(val id: String) : ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "queue_edit_cancel")
                put("id", id)
            }
    }

    /** Claude Code's Send now: the AI reads the queue now instead of at its next step. */
    data object QueueSendNow : ChatClientMessage {
        override val json get() = buildJsonObject { put("type", "queue_send_now") }
    }

    /** Stored for the session; the server answers with a `session_state`. */
    data class SetModel(val model: String) : ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "set_model")
                put("model", model)
            }
    }

    data class SetEffort(val effort: String) : ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "set_effort")
                put("effort", effort)
            }
    }

    data class SetThinking(val enabled: Boolean) : ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "set_thinking")
                put("enabled", enabled)
            }
    }

    data class ApprovalResponse(val requestId: String, val approved: Boolean, val data: JsonElement?, val remember: Boolean = false) :
        ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "approval_response")
                put("requestId", requestId)
                put("approved", approved)
                if (data != null) put("data", data)
                // "Allow & remember": the server works out what is remembered from the card itself.
                if (remember && approved) put("remember", true)
            }

        companion object {
            /** What a card passes as its answer's data for "Allow & remember"; never sent as data. */
            val REMEMBER: JsonElement = kotlinx.serialization.json.JsonPrimitive("__ppm_allow_and_remember__")
        }
    }

    /** Asks the AI to stop a background command; the next `background_registry` says `stopping`. */
    data class KillBackgroundShell(val shellId: String) : ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "kill_background_shell")
                put("shellId", shellId)
            }
    }

    /** Stops one of the CLI's background tasks directly, with no model turn; the next `background_tasks` drops it. */
    data class StopBackgroundTask(val taskId: String) : ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "stop_background_task")
                put("taskId", taskId)
            }
    }

    data class TabOpenResult(
        val requestId: String,
        val opened: Boolean,
        val error: String?,
        val report: CanvasCheckReport? = null,
    ) : ChatClientMessage {
        override val json
            get() = buildJsonObject {
                put("type", "tab_open_result")
                put("requestId", requestId)
                put("opened", opened)
                if (error != null) put("error", error)
                if (report != null) put("report", report.json)
            }
    }
}
