package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.ChatEvent
import dev.ohmyoops.ppm.protocol.ParsedUserMessage
import dev.ohmyoops.ppm.protocol.jsTrim
import java.time.Instant

/**
 * One turn of a chat session — a prompt the user sent and everything the agent did for it — with
 * the ids of the calls it made (`session-turns.ts`). A change block names the calls that wrote
 * it; this turns them into "Turn 3 · 14:02", and is what reverting a turn names.
 */
data class SessionTurn(
    /** 1-based from the session's last compaction on; 0 for a turn from before it. */
    val n: Int,
    /** The user message that asked for it. */
    val messageId: String,
    val at: Instant?,
    /** What the user typed. */
    val prompt: String,
    /** Every call the turn made, its sub-agents' included, in the order they appear. */
    val calls: List<String>,
)

object SessionTurns {
    /**
     * The chat's turns. Numbered from the last compaction on, the way the conversation reads
     * after it: a turn from before it is "earlier", not given a number that would move each time
     * an older segment is loaded back in.
     */
    fun of(items: List<ChatItem>): List<SessionTurn> = of(items, ::promptOf, ::callsOf)

    internal fun of(items: List<ChatItem>, promptOf: (ChatItem) -> String?, callsOf: (ChatItem) -> List<String>): List<SessionTurn> {
        val boundary = items.indexOfLast { it.compaction != null }
        val turns = mutableListOf<SessionTurn>()
        var n = 0
        var prompt: Pair<SessionTurn, LinkedHashSet<String>>? = null
        fun close() {
            prompt?.let { (turn, calls) -> turns += turn.copy(calls = calls.toList()) }
        }
        items.forEachIndexed { index, item ->
            val text = promptOf(item)
            if (text != null) {
                close()
                prompt = SessionTurn(if (index > boundary) ++n else 0, item.id, item.timestamp, text, emptyList()) to LinkedHashSet()
            } else if (item.role == ChatItem.Role.ASSISTANT) {
                prompt?.second?.addAll(callsOf(item))
            }
        }
        close()
        return turns
    }

    /** Each call's turn. */
    fun byCall(turns: List<SessionTurn>): Map<String, SessionTurn> = buildMap { for (turn in turns) for (call in turn.calls) put(call, turn) }

    /**
     * What "Rewind code" puts back (`rewindFrom`): every call of the turn [messageId] asked for and
     * of each turn after it, with how many of those turns made a call; null when no loaded turn
     * was asked by that message.
     */
    fun rewindFrom(turns: List<SessionTurn>, messageId: String): Rewind? {
        val at = turns.indexOfFirst { it.messageId == messageId }
        if (at < 0) return null
        val from = turns.subList(at, turns.size)
        return Rewind(from.flatMap { it.calls }, from.count { it.calls.isNotEmpty() })
    }

    /** The calls a rewind reverts, and how many turns made them. */
    data class Rewind(val calls: List<String>, val turns: Int)

    /** What the user typed, or null for a user message that is not a prompt. */
    internal fun promptOf(item: ChatItem): String? {
        if (item.role != ChatItem.Role.USER || item.compaction != null || item.text.jsTrim().isEmpty()) return null
        val parsed = ParsedUserMessage.parse(item.text)
        if (parsed.text.isEmpty() && parsed.command == null && parsed.files.isEmpty() && parsed.terminalBlocks.isEmpty()) return null
        return ParsedUserMessage.composerDraft(item.text).second.ifEmpty { null }
            ?: parsed.terminalBlocks.joinToString("\n\n").ifEmpty { null }
            ?: "${parsed.files.size} attached file${if (parsed.files.size == 1) "" else "s"}"
    }

    /**
     * Every call in an answer. A sub-agent's card keeps only some of its steps' events, but every
     * step's id in its progress, so both are read.
     */
    internal fun callsOf(item: ChatItem): List<String> {
        val out = LinkedHashSet<String>()
        fun steps(progress: AgentProgress?) {
            progress ?: return
            for (id in progress.stepIds) if (!id.startsWith("idx:")) out += id
        }
        fun visit(events: List<ChatEvent>) {
            for (event in events) {
                if (event !is ChatEvent.ToolUse) continue
                event.toolUseId?.let { out += it }
                visit(event.children.orEmpty())
            }
        }
        fun nested(progress: AgentProgress?) {
            progress ?: return
            steps(progress)
            progress.nested.forEach { nested(it.second) }
        }
        for (block in item.blocks) {
            val tool = (block as? ChatBlock.Tool)?.tool ?: continue
            tool.toolUseId?.let { out += it }
            nested(tool.progress)
            visit(tool.children?.kept?.map { it.event }.orEmpty())
        }
        return out.toList()
    }

    /** "Turn 3", or "Earlier turn" for one from before the last compaction. */
    fun label(turn: SessionTurn): String = if (turn.n > 0) "Turn ${turn.n}" else "Earlier turn"
}

/**
 * [SessionTurns.of] for a chat that asks again whenever a message arrives: each message's prompt
 * and calls are read once while it stays the same object, as `session-turns.ts` caches them.
 */
class SessionTurnsMemo {
    private val prompts = HashMap<String, Pair<ChatItem, String?>>()
    private val calls = HashMap<String, Pair<ChatItem, List<String>>>()

    fun of(items: List<ChatItem>): List<SessionTurn> {
        if (prompts.size + calls.size > 4 * items.size + 64) {
            val ids = items.mapTo(HashSet()) { it.id }
            prompts.keys.retainAll(ids)
            calls.keys.retainAll(ids)
        }
        // A message that is no prompt is remembered as such: null is an answer too.
        return SessionTurns.of(
            items,
            promptOf = { item ->
                val seen = prompts[item.id]
                if (seen != null && seen.first === item) seen.second else SessionTurns.promptOf(item).also { prompts[item.id] = item to it }
            },
            callsOf = { item ->
                val seen = calls[item.id]
                if (seen != null && seen.first === item) seen.second else SessionTurns.callsOf(item).also { calls[item.id] = item to it }
            },
        )
    }
}
