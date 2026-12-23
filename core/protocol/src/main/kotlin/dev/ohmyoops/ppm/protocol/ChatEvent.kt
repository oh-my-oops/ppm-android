package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What a tool answered. [exitCode]: a shell tool's, as Codex reports it. */
data class ToolOutcome(val output: String, val isError: Boolean, val exitCode: Int? = null) {
    companion object {
        fun from(json: JsonElement): ToolOutcome =
            ToolOutcome(output = text(json["output"]), isError = json["isError"].bool ?: false, exitCode = json["exitCode"].int)

        /** The output is a string today; a list of content blocks is read as their text. */
        fun text(value: JsonElement?): String = when {
            value == null || value is JsonNull -> ""
            value is JsonPrimitive && value.isString -> value.content
            value is JsonArray -> value.mapNotNull { it["text"].string ?: it.string }.joinToString("\n")
            else -> value.toString()
        }
    }
}

/**
 * A tool waiting for the user (`approval_request`, or `session_state.pendingApproval`). [approved]
 * is stamped by the server on a request it replays after it was answered. [summary]: a PPM
 * Assistant endpoint card's own account of what will happen (`EndpointApprovalRequest`).
 */
data class ApprovalRequest(
    val requestId: String,
    val tool: String,
    val input: JsonElement,
    val approved: Boolean? = null,
    val summary: ApprovalSummary? = null,
    /** A Claude tool card: what "Allow for this chat / Always in this project" would allow. */
    val rule: ApprovalRule? = null,
    /** What "Allow & remember" would remember, worked out by the server; null when it offers nothing. */
    val remember: ApprovalRemember? = null,
    /** The Smart hard limits the call hits, worked out by the server: why it asks whatever the chat's mode. */
    val hardLimits: List<HardLimitHit> = emptyList(),
) {
    /** The questions of an `AskUserQuestion` request. */
    val questions: List<Question>
        get() = input["questions"].array.orEmpty().mapNotNull(Question::from)

    companion object {
        fun from(json: JsonElement): ApprovalRequest? {
            val requestId = json["requestId"].string ?: return null
            return ApprovalRequest(
                requestId, json["tool"].string ?: "unknown", json["input"] ?: JsonNull, json["approved"].bool,
                ApprovalSummary.from(json["summary"]), ApprovalRule.from(json["rule"]),
                ApprovalRemember.from(json["remember"]),
                HardLimitHit.list(json["hardLimits"]),
            )
        }
    }
}

/**
 * What a Claude tool card's "Allow <label> for this chat" covers (`approval-rules.ts`), and whether
 * the chat has a project folder, which "Always in this project" needs. A server older than these
 * cards sends none, and the card keeps plain Allow and Deny.
 */
data class ApprovalRule(val label: String, val project: Boolean) {
    companion object {
        fun from(json: JsonElement?): ApprovalRule? {
            val label = json["label"].string ?: return null
            return ApprovalRule(label, json["project"].bool == true)
        }
    }
}

/** What "Allow & remember" on a card would remember (`CardRememberOffer`), and whether the card suggests it. */
data class ApprovalRemember(val label: String, val suggest: Boolean) {
    companion object {
        fun from(json: JsonElement?): ApprovalRemember? {
            val label = json["label"].string?.takeIf { it.isNotEmpty() } ?: return null
            return ApprovalRemember(label, json["suggest"].bool == true)
        }
    }
}

data class Question(
    val question: String,
    val header: String?,
    val options: List<Option>,
    val multiSelect: Boolean,
    /** Codex's own id for it; its answer is keyed by this, and by the text when there is none. */
    val id: String? = null,
) {
    data class Option(val label: String, val description: String?)

    /** What its answer is keyed by (`q.id ?? q.question`). */
    val key: String
        get() = id ?: question

    companion object {
        fun from(json: JsonElement): Question? {
            val question = json["question"].string ?: return null
            return Question(
                question = question,
                header = json["header"].string,
                options = json["options"].array.orEmpty().mapNotNull { option ->
                    option["label"].string?.let { Option(it, option["description"].string) }
                },
                multiSelect = json["multiSelect"].bool ?: false,
                id = json["id"].string,
            )
        }
    }
}

/**
 * One event of a turn, as both the chat socket streams it and the history route returns it
 * inside an assistant message.
 */
sealed interface ChatEvent {
    data class Text(val text: String, val parent: String? = null) : ChatEvent
    data class Thinking(val text: String, val parent: String? = null) : ChatEvent

    data class ToolUse(
        val name: String,
        val input: JsonElement,
        val toolUseId: String?,
        /** Set when a subagent made the call: the id of the tool call that started it. */
        val parent: String? = null,
        /** The server copies a result onto its call in the replay buffer. */
        val result: ToolOutcome? = null,
        /** A backgrounded Agent/Task's end in history: `completed`, `failed` or `stopped`. */
        val bgStatus: String? = null,
        /** An Agent/Task's own events in history, the subagent's calls among them. */
        val children: List<ChatEvent>? = null,
        /** History: the transcript hub can stream this Agent/Task's session from disk, so its [children] may be slimmed. */
        val transcriptAvailable: Boolean = false,
        /** Codex: the spawned agent was interrupted before it reported. An older server never says. */
        val interrupted: Boolean = false,
    ) : ChatEvent

    data class ToolResult(val outcome: ToolOutcome, val toolUseId: String?, val parent: String? = null) : ChatEvent
    data class Approval(val request: ApprovalRequest) : ChatEvent
    /** [parent]: a subagent's error, which belongs to its card rather than the turn. */
    data class Error(val message: String, val parent: String? = null) : ChatEvent
    /**
     * The turn ended; [lastMessageUuid] is the SDK's id for its last message, [usage] its token
     * split. A subagent's own end names the call that started it in [parent].
     */
    data class Done(
        val lastMessageUuid: String? = null,
        val usage: TurnUsage? = null,
        val parent: String? = null,
        /** How full the context window was at the turn's last API call (Claude), 0–100; the footer's context meter. */
        val contextWindowPct: Int? = null,
        /** The provider's result kind; anything but `success` (`error_max_turns`…) is a turn that did not end as it should. */
        val resultSubtype: String? = null,
    ) : ChatEvent

    /** The provider moved the turn to another account: a rate limit, a usage cap or a failed sign-in. */
    data class AccountRetry(val reason: String?, val accountLabel: String?, val accountId: String? = null) : ChatEvent

    /** What PPM does before the provider answers: picking an account, refreshing its token, retrying. */
    data class StatusUpdate(val message: String, val accountLabel: String?) : ChatEvent

    /** The account the turn runs on. */
    data class AccountInfo(val accountId: String?, val accountLabel: String?) : ChatEvent

    /** A backgrounded Agent/Task ended ([status]: `completed`, `failed` or `stopped`), maybe turns after its call. */
    data class SubagentStatus(val toolUseId: String, val status: String) : ChatEvent

    /**
     * What a running Bash / PowerShell call printed since the last of these ([content]), and how
     * many lines it has printed in all. Live only: never buffered for a replay.
     */
    data class BashOutput(val toolUseId: String, val content: String, val lineCount: Int) : ChatEvent

    data class SessionMigrated(val newSessionId: String) : ChatEvent

    /** The session has an agent team, whose inboxes the server now watches. */
    data class TeamDetected(val teamName: String) : ChatEvent

    /** Messages that just landed in the inbox of [agent], a member of [teamName]. Live only. */
    data class TeamInbox(val teamName: String, val agent: String, val messages: List<TeamMessage>) : ChatEvent

    /**
     * Claude Code no longer had this conversation, so PPM started a new Claude session under the
     * same id and sent along the history it kept (`session_recovered`, `resume-handoff.ts`):
     * [turns] earlier turns, each as [entries] lists it behind "What was sent", oldest first.
     */
    data class SessionRecovered(val turns: Int, val omittedTurns: Int, val entries: List<ResumeHandoffEntry>) : ChatEvent

    /**
     * A rule the user made approved a request in place of a card (`remembered-approvals/`), or Smart's
     * judge let a call run ([source] `judge`, its reason in [reason], the call it was for in [toolUseId]
     * when PPM could tell): the chat marks that call "AI-approved" rather than writing a line.
     */
    data class AutoApproved(
        val requestId: String,
        val tool: String,
        val ruleId: String,
        val label: String,
        val source: String? = null,
        val reason: String? = null,
        val toolUseId: String? = null,
    ) : ChatEvent {
        /** Smart's judge, not a rule: the only one the chat marks as "AI-approved". */
        val byJudge: Boolean get() = source == "judge"
    }

    /** Anything else (`team_updated`, …): nothing the chat shows. */
    data class Other(val type: String) : ChatEvent

    companion object {
        fun from(json: JsonElement): ChatEvent {
            val parent = json["parentToolUseId"].string
            return when (val type = json["type"].string ?: "") {
                "text" -> Text(json["content"].string ?: "", parent)
                "thinking" -> Thinking(json["content"].string ?: "", parent)
                "tool_use" -> ToolUse(
                    name = json["tool"].string ?: "unknown",
                    input = json["input"] ?: JsonObject(emptyMap()),
                    toolUseId = json["toolUseId"].string,
                    parent = parent,
                    result = json["result"]?.takeIf { it is JsonObject }?.let(ToolOutcome::from),
                    bgStatus = json["bgStatus"].string,
                    interrupted = json["interrupted"].bool == true,
                    children = json["children"].array?.map(::from),
                    transcriptAvailable = json["transcriptAvailable"].bool == true,
                )
                "tool_result" -> ToolResult(ToolOutcome.from(json), json["toolUseId"].string, parent)
                "approval_request" -> ApprovalRequest.from(json)?.let(::Approval) ?: Other(type)
                "error" -> Error(json["message"].string ?: "Unknown error", parent)
                "done" -> Done(json["lastMessageUuid"].string, TurnUsage.from(json["usage"]), parent, json["contextWindowPct"].double?.let { Math.round(it).toInt() }, json["resultSubtype"].string)
                "auto_approved" -> json["label"].string?.takeIf { it.isNotEmpty() }
                    ?.let {
                        AutoApproved(
                            json["requestId"].string.orEmpty(), json["tool"].string.orEmpty(), json["ruleId"].string.orEmpty(), it,
                            source = json["source"].string, reason = json["reason"].string, toolUseId = json["toolUseId"].string?.takeIf(String::isNotEmpty),
                        )
                    }
                    ?: Other(type)
                "account_retry" -> AccountRetry(json["reason"].string, json["accountLabel"].string, json["accountId"].string)
                "status_update" -> StatusUpdate(json["message"].string ?: "", json["accountLabel"].string)
                "account_info" -> AccountInfo(json["accountId"].string, json["accountLabel"].string)
                "subagent_status" -> {
                    val id = json["toolUseId"].string
                    val status = json["status"].string
                    if (id.isNullOrEmpty() || status.isNullOrEmpty()) Other(type) else SubagentStatus(id, status)
                }
                "bash_output" -> json["toolUseId"].string?.takeIf { it.isNotEmpty() }
                    ?.let { BashOutput(it, json["content"].string ?: "", json["lineCount"].int ?: 0) }
                    ?: Other(type)
                "session_migrated" -> json["newSessionId"].string?.let(::SessionMigrated) ?: Other(type)
                "team_detected" -> json["teamName"].string?.takeIf { it.isNotEmpty() }?.let(::TeamDetected) ?: Other(type)
                "team_inbox" -> json["messages"].array
                    ?.let { TeamInbox(json["teamName"].string.orEmpty(), json["agent"].string.orEmpty(), it.mapNotNull(TeamMessage::from)) }
                    ?: Other(type)
                "session_recovered" -> SessionRecovered(
                    turns = json["turns"].int?.coerceAtLeast(0) ?: 0,
                    omittedTurns = json["omittedTurns"].int?.coerceAtLeast(0) ?: 0,
                    entries = json["entries"].array.orEmpty().mapNotNull(ResumeHandoffEntry::from),
                )
                else -> Other(type)
            }
        }
    }
}

/** One earlier turn a recovered chat sent to its new Claude session, as "What was sent" lists it (`ResumeHandoffEntry`). */
data class ResumeHandoffEntry(
    /** The turn's place in the conversation, 1 for the first. */
    val n: Int,
    val user: String,
    val answer: String,
    /** "Edit ×3, Bash", when tools ran. */
    val tools: String? = null,
) {
    companion object {
        fun from(json: JsonElement?): ResumeHandoffEntry? {
            if (json !is JsonObject) return null
            return ResumeHandoffEntry(
                n = json["n"].int ?: return null,
                user = json["user"].string ?: "",
                answer = json["answer"].string ?: "",
                tools = json["tools"].string?.takeIf { it.isNotEmpty() },
            )
        }
    }
}
