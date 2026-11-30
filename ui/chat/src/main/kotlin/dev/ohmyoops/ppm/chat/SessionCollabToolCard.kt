package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ProviderLogo
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.cssScrollY
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.webTitle
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/*
 * The `ppm-sessions` tools as a card (`session-collab-tool-card.tsx`, `session-collab-tool-call.ts`):
 * which session was created or messaged, whether the AI is still waiting on it, its answer once it
 * came (or why none did), and a way to open that session. Everything is from an AI or the tool's
 * own output, so every field is checked; anything malformed leaves the raw text to show instead.
 */

/** A call of `create_session`, `send_to_session` or `session_status` (`SessionCollabToolCall`). */
internal sealed interface SessionCollabToolCall {
    data class Create(
        val title: String,
        val task: String,
        val provider: String?,
        val model: String?,
        val wait: Boolean,
        /** The role asked for: the new chat becomes an agent of the project's team. */
        val role: CollabCreateRole? = null,
    ) : SessionCollabToolCall

    data class Send(val sessionId: String, val message: String, val wait: Boolean) : SessionCollabToolCall

    data class Status(val sessionIds: List<String>) : SessionCollabToolCall

    val waits: Boolean
        get() = when (this) {
            is Create -> wait
            is Send -> wait
            is Status -> false
        }
}

/** The role a create asked for (`CreateRole`). */
internal data class CollabCreateRole(val title: String, val department: String? = null, val rules: String? = null)

/** One session as `session_status` reports it (`SessionStatus`), the fields the card shows. */
internal data class CollabSessionStatus(
    val sessionId: String,
    val title: String,
    val providerId: String,
    val phase: String,
    val waitingFor: String?,
    val unreadReplies: Int,
)

/** Why a wait ended: the other session's reply, or the reason there was none (`SessionWaitOutcome`). */
internal sealed interface CollabReply {
    data class Replied(val text: String, val turnId: String?) : CollabReply

    data class None(val reason: String) : CollabReply

    /** The other session is waiting for the user to answer a card (`waiting_for_user`). */
    data class WaitingForUser(val cardKind: String, val cardTitle: String) : CollabReply

    /** The wait ended early: a message reached this chat, or the user pressed Stop waiting (`interrupted`). */
    data class Interrupted(val by: WaitInterruption, val note: String) : CollabReply
}

/** Who ended a wait (`WaitInterruption`): `user`, `session`, `assistant` or `ppm`. */
internal data class WaitInterruption(
    val kind: String,
    val sessionId: String? = null,
    val title: String? = null,
    val queued: Boolean = false,
    val stopped: Boolean = false,
)

/** What the tool answered, when its output is the server's JSON (`SessionCollabToolResult`). */
internal data class SessionCollabToolResult(
    val sessionId: String? = null,
    val title: String? = null,
    val providerId: String? = null,
    val delivered: String? = null,
    val status: CollabSessionStatus? = null,
    val reply: CollabReply? = null,
    val sessions: List<CollabSessionStatus>? = null,
    /** The session's project, when it is not the caller's (the PPM Assistant's calls). */
    val project: String? = null,
    /** A create with a role: the agent's title. Null when the role did not go through. */
    val agentTitle: String? = null,
    /** What did not go through (the role, its rules), as the server told the AI. */
    val note: String? = null,
)

/** Where a card stands (`SessionCollabCardState`). */
internal enum class CollabCardState { RUNNING, WAITING, ANSWERED, ERROR, STOPPED }

/** Claude's `mcp__ppm-sessions__create_session`, Codex's `ppm_sessions:create_session`, Antigravity's `mcp_ppm-sessions_create_session`. */
private val COLLAB_TOOL_NAME = Regex("""^(?:mcp__ppm-sessions__|ppm_sessions:|mcp_ppm-sessions_)(create_session|send_to_session|session_status)$""")
private val WAIT_REASONS = setOf("turn_ended_without_reply", "timeout", "cancelled")
private val DELIVERIES = setOf("inserted", "queued", "started")
private val INTERRUPTERS = setOf("user", "session", "assistant", "ppm")

private fun JsonElement?.nonBlank(): String? = string?.takeIf { it.isNotBlank() }

/** The call an event is, under either provider's name, or null (`sessionCollabToolCall`). */
internal fun sessionCollabToolCall(name: String, input: JsonElement?): SessionCollabToolCall? {
    val tool = COLLAB_TOOL_NAME.matchEntire(name)?.groupValues?.get(1) ?: return null
    if (input !is JsonObject) return null
    val args = (input["arguments"] as? JsonObject) ?: input
    val wait = args["wait"].bool == true
    return when (tool) {
        "create_session" -> SessionCollabToolCall.Create(
            title = args["title"].nonBlank() ?: "New session",
            task = args["task"].string ?: "",
            provider = args["provider"].nonBlank(),
            model = args["model"].nonBlank(),
            wait = wait,
            role = readRole(args["role"]),
        )
        "send_to_session" -> args["session_id"].nonBlank()?.let { SessionCollabToolCall.Send(it, args["message"].string ?: "", wait) }
        else -> SessionCollabToolCall.Status((args["session_ids"] as? JsonArray).orEmpty().mapNotNull { it.nonBlank() })
    }
}

private fun readRole(value: JsonElement?): CollabCreateRole? {
    if (value !is JsonObject) return null
    val title = value["title"].nonBlank() ?: return null
    return CollabCreateRole(title, value["department"].nonBlank(), value["rules"].nonBlank())
}

private fun readStatus(value: JsonElement?): CollabSessionStatus? {
    if (value !is JsonObject) return null
    val sessionId = value["sessionId"].string ?: return null
    val phase = value["phase"].string ?: return null
    return CollabSessionStatus(
        sessionId = sessionId,
        title = value["title"].string ?: "Untitled session",
        providerId = value["providerId"].string ?: "",
        phase = phase,
        waitingFor = value["waitingFor"].string?.takeIf { it == "approval" || it == "question" },
        unreadReplies = value["unreadReplies"].double?.toInt() ?: 0,
    )
}

/** Who ended a wait, as the server wrote it; null when malformed (`readInterruption`). */
private fun readInterruption(value: JsonElement?): WaitInterruption? {
    if (value !is JsonObject) return null
    val kind = value["kind"].string?.takeIf { it in INTERRUPTERS } ?: return null
    return WaitInterruption(kind, value["sessionId"].nonBlank(), value["title"].nonBlank(), value["queued"].bool == true, value["stopped"].bool == true)
}

private fun readReply(value: JsonElement?): CollabReply? {
    if (value !is JsonObject) return null
    val replied = value["replied"].bool
    if (replied == true) return value["text"].string?.let { CollabReply.Replied(it, value["turnId"].string) }
    if (replied != false) return null
    return when (val reason = value["reason"].string) {
        "interrupted" -> readInterruption(value["by"])?.let { CollabReply.Interrupted(it, value["note"].string ?: "") }
        "waiting_for_user" -> (value["card"] as? JsonObject)?.let { card ->
            val kind = card["kind"].string?.takeIf { it == "approval" || it == "question" }
            val cardTitle = card["title"].string
            if (kind != null && cardTitle != null) CollabReply.WaitingForUser(kind, cardTitle) else null
        }
        else -> reason?.takeIf { it in WAIT_REASONS }?.let(CollabReply::None)
    }
}

/** The tool's answer as the server wrote it, or null when the output is not that JSON (`sessionCollabToolResult`). */
internal fun sessionCollabToolResult(output: String): SessionCollabToolResult? {
    val raw = tabToolResultText(output).trim()
    if (!raw.startsWith("{")) return null
    val parsed = WireJson.parseOrNull(raw) as? JsonObject ?: return null
    val status = readStatus(parsed["status"])
    val sessions = (parsed["sessions"] as? JsonArray)?.mapNotNull(::readStatus)
    val result = SessionCollabToolResult(
        sessionId = (parsed["sessionId"].string ?: status?.sessionId)?.takeIf { it.isNotEmpty() },
        title = parsed["title"].string ?: status?.title,
        providerId = (parsed["providerId"].string ?: status?.providerId?.takeIf { it.isNotEmpty() })?.takeIf { it.isNotEmpty() },
        delivered = parsed["delivered"].string?.takeIf { it in DELIVERIES },
        status = status,
        reply = readReply(parsed["reply"]),
        sessions = sessions,
        project = parsed["project"].nonBlank(),
        agentTitle = (parsed["agent"] as? JsonObject)?.get("title").nonBlank(),
        note = parsed["note"].nonBlank(),
    )
    return result.takeIf { it != SessionCollabToolResult() }
}

/** A stopped turn never streams the MCP answer, so a finished turn with no result was cut short (`sessionCollabCardState`). */
internal fun collabCardState(call: SessionCollabToolCall, done: Boolean, isError: Boolean, hasOutput: Boolean): CollabCardState = when {
    isError -> CollabCardState.ERROR
    hasOutput -> CollabCardState.ANSWERED
    done -> CollabCardState.STOPPED
    call.waits -> CollabCardState.WAITING
    else -> CollabCardState.RUNNING
}

/** Why a wait ended without a reply (`waitEndedText`). */
internal fun waitEndedText(reason: String): String = when (reason) {
    "turn_ended_without_reply" -> "It finished its turn without replying."
    "timeout" -> "No reply before the wait timed out."
    else -> "The wait was cancelled."
}

/** Why a wait ended without a reply, in words (`waitEndedText`); null for a reply. */
internal fun waitEndedText(reply: CollabReply): String? = when (reply) {
    is CollabReply.Replied -> null
    is CollabReply.None -> waitEndedText(reply.reason)
    is CollabReply.WaitingForUser ->
        "It is waiting for the user to answer ${if (reply.cardKind == "question") "a question" else "an approval"}: “${reply.cardTitle}”. It goes on with the message once they have."
    is CollabReply.Interrupted -> "${interruptedText(reply.by)} It keeps working: a reply comes in as a message, or open it to read its answer."
}

/** Why the waiting chat stopped waiting: the message that reached it, or the user's Stop waiting. */
private fun interruptedText(by: WaitInterruption): String = when {
    by.stopped -> "You stopped waiting, so this chat went on."
    by.kind == "user" -> "Stopped waiting: you wrote to this chat."
    by.kind == "session" -> "Stopped waiting: “${by.title ?: "another chat"}” wrote to this chat."
    by.kind == "assistant" -> "Stopped waiting: the PPM Assistant wrote to this chat."
    by.queued -> "Stopped waiting so a message from PPM (a schedule or news) can go in once this turn ends."
    else -> "Stopped waiting: PPM sent this chat a message."
}

/**
 * A message or a new session handed off without waiting (`sentAwaitingReply`): it went in, and the
 * other session's reply will come back to this chat as a message of its own.
 */
internal fun sentAwaitingReply(call: SessionCollabToolCall, result: SessionCollabToolResult?): Boolean {
    if (call is SessionCollabToolCall.Status || call.waits || result == null || result.reply != null) return false
    return if (call is SessionCollabToolCall.Create) result.sessionId != null else result.delivered != null
}

/** What a stopped card says (`stoppedCallText`). */
internal fun stoppedCallText(call: SessionCollabToolCall): String =
    if (call.waits) "Wait cancelled: the turn was stopped before a reply came." else "The turn ended before this tool answered."

/** A session's phase and what it waits on, in words (`sessionStatusText`). */
internal fun sessionStatusText(status: CollabSessionStatus): String = when {
    status.waitingFor == "approval" -> "Needs approval"
    status.waitingFor == "question" -> "Has a question"
    status.phase == "idle" -> "Idle"
    else -> "Running"
}

private val xs = ppmText(12f, lineHeight = 16f)
private val tiny = ppmText(10f, lineHeight = 40f / 3)

@Composable
internal fun SessionCollabToolCard(
    call: SessionCollabToolCall,
    output: String?,
    isError: Boolean,
    done: Boolean,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val opener = LocalChatSessionOpener.current
    val chat = LocalAgentSessionOpener.current?.identity
    val project = chat?.projectName.orEmpty()
    var expanded by remember { mutableStateOf(false) }
    val result = remember(output, isError) { if (output == null || isError) null else sessionCollabToolResult(output) }
    val rawText = remember(output) { output?.let(::tabToolResultText).orEmpty() }
    val targetId = when (call) {
        is SessionCollabToolCall.Create -> result?.sessionId
        is SessionCollabToolCall.Send -> call.sessionId
        is SessionCollabToolCall.Status -> null
    }
    val title = result?.title ?: (call as? SessionCollabToolCall.Create)?.title
    val providerId = result?.providerId ?: (call as? SessionCollabToolCall.Create)?.provider ?: chat?.providerId
    val state = collabCardState(call, done, isError, output != null)
    val stopped = state == CollabCardState.STOPPED
    val reply = result?.reply
    val sent = sentAwaitingReply(call, result)
    val interrupted = reply is CollabReply.Interrupted
    val stopper = LocalCollabWaitStopper.current
    val (verb, icon) = when (call) {
        is SessionCollabToolCall.Create -> (if (call.role != null) "Created agent" else "Created") to ProductIcon.UserPlus
        is SessionCollabToolCall.Send -> "Message to" to ProductIcon.MessageSquare
        is SessionCollabToolCall.Status -> "Session status" to ProductIcon.Search
    }
    // The PPM Assistant's calls reach other projects: the server names the target's project.
    val targetProject = result?.project ?: project
    fun open(sessionId: String, provider: String?, name: String?, turnId: String? = null) {
        opener?.open(ChatSessionTarget(targetProject, provider.orEmpty(), sessionId, name ?: "", turnId))
    }
    val shape = RoundedCornerShape(11.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.panel.color)
            .cssBorder(tokens.info.opacity(0.3).color, shape),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = if (mobile) 44.dp else 0.dp)
                    .ppmClickable(pressedColor = tokens.panel2.opacity(0.4).color, hoverColor = tokens.panel2.opacity(0.4).color) { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ToolChip(ToolChipStyle(icon, tokens.info.opacity(0.15), tokens.info))
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val medium = ppmText(12f, FontWeight.Medium, lineHeight = 16f)
                    BasicText(verb, style = medium.copy(color = tokens.text.color), maxLines = 1)
                    if (call !is SessionCollabToolCall.Status) {
                        if (title != null) {
                            BasicText(title, Modifier.weight(1f, fill = false), medium.copy(color = tokens.text3.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!providerId.isNullOrEmpty()) ProviderLogo(providerId, 16.dp, tokens.text.color)
                    } else {
                        result?.sessions?.let { list ->
                            BasicText("· ${list.size} ${if (list.size == 1) "session" else "sessions"}", style = medium.copy(color = tokens.text3.color))
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // On a phone the header has no room for a label beside the title and badge: each
                    // state says itself in the line under the header there instead.
                    if (!mobile) {
                        when {
                            sent -> BasicText("sent · awaiting reply", Modifier.testTag("collab-sent"), style = tiny.copy(color = tokens.text3.color))
                            reply is CollabReply.Replied -> BasicText("replied", style = tiny.copy(color = tokens.success.color))
                            interrupted -> BasicText("stopped waiting", style = tiny.copy(color = tokens.text3.color))
                            reply != null -> BasicText("no reply", style = tiny.copy(color = tokens.warning.color))
                            stopped -> BasicText(if (call.waits) "wait cancelled" else "stopped", style = tiny.copy(color = tokens.warning.color))
                        }
                    }
                    when {
                        state == CollabCardState.ERROR -> StatusIcon(Status.FAILED)
                        state == CollabCardState.STOPPED -> PpmIcon(ProductIcon.AlertCircle, 14.dp, tokens.warning.color)
                        sent || interrupted -> PpmIcon(ProductIcon.CheckCircle2, 14.dp, tokens.text3.color)
                        state == CollabCardState.ANSWERED -> StatusIcon(Status.DONE)
                        else -> StatusIcon(Status.RUNNING)
                    }
                    PpmIcon(if (expanded) ProductIcon.ChevronDown else ProductIcon.ChevronRight, 12.dp, tokens.text3.color)
                }
            }
            if (targetId != null && opener != null) {
                val label = "Open ${title ?: "the session"}"
                Box(
                    Modifier
                        .padding(end = 4.dp)
                        .height(if (mobile) 44.dp else 28.dp)
                        .widthIn(min = if (mobile) 44.dp else 0.dp)
                        .webTitle(label)
                        .ppmClickable(pressedColor = tokens.accentWash.color, hoverColor = tokens.accentWash.color, shape = RoundedCornerShape(6.dp), onClickLabel = label) {
                            open(targetId, providerId, title)
                        }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText("Open session", style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.accent.color))
                }
            }
        }
        val note = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
        if (state == CollabCardState.WAITING) {
            val own = chat?.sessionId?.takeIf { it.isNotEmpty() && project.isNotEmpty() }
            // A create's new session is not known until it answers: Stop waiting then ends every wait of this chat.
            val target = (call as? SessionCollabToolCall.Send)?.sessionId
            CollabWaitingLine(onStop = if (own != null && stopper != null) ({ stopper.stop(project, own, target) }) else null)
        }
        if (sent && mobile) BasicText("Sent · awaiting reply. Its answer comes in as a message.", note.testTag("collab-sent"), xs.copy(color = tokens.text3.color))
        if (isError && rawText.isNotEmpty()) BasicText(rawText, note, xs.copy(color = tokens.error.color))
        if (reply != null) waitEndedText(reply)?.let { BasicText(it, note.testTag("collab-no-reply"), xs.copy(color = tokens.text3.color)) }
        if (stopped) BasicText(stoppedCallText(call), note, xs.copy(color = tokens.text3.color))
        if (reply is CollabReply.Replied) {
            CollabReplyBlock(reply.text, onOpen = if (targetId != null && opener != null) ({ open(targetId, providerId, title, reply.turnId) }) else null)
        }
        if (expanded) {
            Column(note, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val role = (call as? SessionCollabToolCall.Create)?.role
                if (role != null) {
                    val roleLine = "Agent role: " + role.title + (role.department?.let { " · $it" } ?: "") +
                        (if (result != null && result.agentTitle == null) " · not made an agent" else "")
                    BasicText(roleLine, Modifier.testTag("collab-role"), style = xs.copy(color = tokens.text3.color))
                }
                when (call) {
                    is SessionCollabToolCall.Create -> if (call.task.isNotEmpty()) Excerpt("Task", call.task)
                    is SessionCollabToolCall.Send -> if (call.message.isNotEmpty()) Excerpt("Message", call.message)
                    is SessionCollabToolCall.Status -> Unit
                }
                role?.rules?.let { Excerpt("Rules", it) }
                result?.note?.let { BasicText(it, Modifier.testTag("collab-note"), style = xs.copy(color = tokens.warning.color)) }
                if (call !is SessionCollabToolCall.Status) result?.status?.let { StatusLine(it, null) }
                result?.sessions?.forEach { status ->
                    StatusLine(status, if (opener != null) ({ open(status.sessionId, status.providerId, status.title) }) else null)
                }
                if (result == null && !isError && rawText.isNotEmpty()) {
                    Box(Modifier.fillMaxWidth().heightIn(max = 240.dp).cssScrollY()) { Mono(rawText, tokens.text3) }
                }
            }
        }
    }
}

/** The other session's answer, two lines until opened (`ReplyBlock`). */
@Composable
private fun CollabReplyBlock(text: String, onOpen: (() -> Unit)?) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    var open by remember(text) { mutableStateOf(false) }
    val shape = RoundedCornerShape(6.dp)
    val clamp = with(LocalDensity.current) { 32.dp.roundToPx() }
    Column(
        Modifier
            .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
            .fillMaxWidth()
            .background(tokens.bgSolid.opacity(0.6).color, shape)
            .cssBorder(tokens.border.color, shape)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        val body = if (open) {
            Modifier
        } else {
            Modifier.clipToBounds().layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(maxHeight = Int.MAX_VALUE))
                layout(placeable.width, minOf(placeable.height, clamp)) { placeable.place(0, 0) }
            }
        }
        SelectionContainer(body) { MarkdownContent(text, rawHtml = false) }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val link = xs.copy(color = tokens.accent.opacity(0.8).color)
            val target = Modifier.heightIn(min = if (mobile) 44.dp else 0.dp)
            Box(target.ppmClickable(pressedColor = Color.Transparent) { open = !open }, contentAlignment = Alignment.Center) {
                BasicText(if (open) "Show less" else "Show reply", style = link)
            }
            if (onOpen != null) {
                Box(target.ppmClickable(pressedColor = Color.Transparent, onClick = onOpen), contentAlignment = Alignment.Center) {
                    BasicText("Open the turn that replied", style = link)
                }
            }
        }
    }
}

/** `Excerpt`: its label, then the text, six lines at most. */
@Composable
private fun Excerpt(label: String, text: String) {
    val tokens = LocalPpmTokens.current
    Column {
        BasicText(label, style = xs.copy(color = tokens.text3.color))
        BasicText(text, style = xs.copy(color = tokens.text2.color), maxLines = 6, overflow = TextOverflow.Ellipsis)
    }
}

/** One session's line: its provider, title and phase, opening it when it can (`StatusLine`). */
@Composable
private fun StatusLine(status: CollabSessionStatus, onOpen: (() -> Unit)?) {
    val tokens = LocalPpmTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (onOpen != null && LocalPpmMobile.current) 44.dp else 0.dp)
            .then(if (onOpen != null) Modifier.ppmClickable(pressedColor = tokens.panel2.opacity(0.4).color, onClick = onOpen) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (status.providerId.isNotEmpty()) ProviderLogo(status.providerId, 16.dp, tokens.text.color) else Box(Modifier.size(16.dp))
        BasicText(status.title, Modifier.weight(1f, fill = false), ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
        BasicText("· ${sessionStatusText(status)}", style = xs.copy(color = tokens.text3.color), maxLines = 1)
        if (status.unreadReplies > 0) BasicText("· ${status.unreadReplies} unread", style = xs.copy(color = tokens.info.color), maxLines = 1)
    }
}
