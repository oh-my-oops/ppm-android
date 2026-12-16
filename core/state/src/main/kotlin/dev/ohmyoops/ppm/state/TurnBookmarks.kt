package dev.ohmyoops.ppm.state

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Where a turn's Bookmark goes on the answer side and what it is called (`turnBookmarkPlan` in
 * message-rows.tsx): one button per turn, on its last answer, labelled with the prompt that
 * opened the turn — never the answer's text, and never another turn's prompt.
 */
object TurnBookmarks {
    /** The turn's opening prompt message when it is in the list, and its label. */
    data class Target(val owner: ChatItem?, val prompt: String)

    data class Plan(
        /** By the index of each turn's last answer. A turn with no known prompt has none. */
        val assistantTargets: Map<Int, Target>,
        /** By the index of a steered prompt (a Codex message that joined a running turn): the turn's opening prompt. */
        val steeredUserPrompt: Map<Int, String>,
    )

    /** `CONTINUE_NUDGE`: what PPM sends to resume a cut turn. It opens no turn. */
    private const val CONTINUE_NUDGE = "Continue from where you left off."
    private val INTERRUPT_MARKER = Regex("""^\[Request interrupted by user[^\]]*]$""")

    /** What the person prompted, or null for a user message that opens no turn (`promptTextOf`). */
    fun promptOf(item: ChatItem): String? {
        if (item.role != ChatItem.Role.USER || item.synthetic || item.notPrompt) return null
        val trimmed = item.text.trim()
        if (trimmed == CONTINUE_NUDGE || INTERRUPT_MARKER.matches(trimmed)) return null
        return SessionTurns.promptOf(item)
    }

    /** Each loaded turn's opening prompt by its id, the first prompt of a turn winning. */
    fun knownPrompts(items: List<ChatItem>, promptOf: (ChatItem) -> String? = TurnBookmarks::promptOf): Map<String, String> = buildMap {
        for (item in items) {
            val turnId = item.turnId ?: continue
            val prompt = promptOf(item)?.takeIf { it.isNotBlank() } ?: continue
            if (turnId !in this) put(turnId, prompt)
        }
    }

    /** [turnIdOf] is what is known of a message's turn without asking anyone. */
    fun plan(
        items: List<ChatItem>,
        turnIdOf: (ChatItem) -> String?,
        knownPrompts: Map<String, String> = emptyMap(),
        promptOf: (ChatItem) -> String? = TurnBookmarks::promptOf,
    ): Plan {
        class Slot(val owner: ChatItem?, var turnId: String?, var prompt: String?, var lastAssistant: Int)
        val slots = ArrayList<Slot>()
        val steered = LinkedHashMap<Int, String>()
        var current: Slot? = null
        items.forEachIndexed { i, item ->
            val turnId = turnIdOf(item)
            val prompt = promptOf(item)
            if (prompt != null) {
                val open = current
                // A steered Codex message reads as a prompt but carries the turn it joined.
                if (open != null && turnId != null && open.turnId == turnId) {
                    open.prompt?.let { steered[i] = it }
                    return@forEachIndexed
                }
                // A list opening mid-turn on a steered message: the turn's own opening prompt, when known.
                val canonical = turnId?.let { knownPrompts[it] }?.takeIf { it.isNotEmpty() } ?: prompt
                if (canonical != prompt) steered[i] = canonical
                current = Slot(item, turnId, canonical, -1).also { slots += it }
                return@forEachIndexed
            }
            if (item.role != ChatItem.Role.ASSISTANT || item.synthetic) return@forEachIndexed
            val open = current
            // An answer naming another turn than the open one never borrows that one's prompt.
            if (turnId != null && (open == null || (open.turnId != null && turnId != open.turnId))) {
                current = Slot(null, turnId, knownPrompts[turnId], i).also { slots += it }
                return@forEachIndexed
            }
            if (open != null) {
                if (open.turnId == null && turnId != null) {
                    open.turnId = turnId
                    if (open.prompt == null) open.prompt = knownPrompts[turnId]
                }
                open.lastAssistant = i
            }
        }
        val targets = LinkedHashMap<Int, Target>()
        for (slot in slots) {
            val prompt = slot.prompt
            if (slot.lastAssistant >= 0 && !prompt.isNullOrEmpty()) targets[slot.lastAssistant] = Target(slot.owner, prompt)
        }
        return Plan(targets, steered)
    }

    /**
     * The message an answer's Bookmark names its turn by (`turnBookmarkMessage`): the opening
     * prompt's id (what this device sent it under) and, where the prompt has none, the answer's
     * own turn and record uuid.
     */
    fun bookmarkItem(owner: ChatItem?, answer: ChatItem): ChatItem = if (owner == null) {
        answer
    } else {
        owner.copy(
            turnId = owner.turnId ?: answer.turnId,
            turnN = owner.turnN ?: answer.turnN,
            sdkUuid = owner.sdkUuid ?: answer.sdkUuid,
        )
    }
}

/**
 * [TurnBookmarks.promptOf] for a list asked again whenever a message arrives: each message read
 * once while it stays the same object, as a user message is parsed to tell.
 */
class TurnPromptMemo {
    private val seen = HashMap<String, Pair<ChatItem, String?>>()

    fun of(item: ChatItem): String? {
        if (item.role != ChatItem.Role.USER) return null
        val hit = seen[item.id]
        if (hit != null && hit.first === item) return hit.second
        return TurnBookmarks.promptOf(item).also { seen[item.id] = item to it }
    }
}

/**
 * Turn ids this device worked out itself (`turn-binding-store.ts`), per session: by the id a
 * message was sent under, and by its record uuid once the server's index answered it. Shared by a
 * turn's two Bookmark buttons, so either one resolving marks both.
 */
class LocalTurnBindings {
    private val _map = MutableStateFlow<Map<String, String>>(emptyMap())
    val map: StateFlow<Map<String, String>> = _map.asStateFlow()

    fun bind(sessionId: String, messageId: String, turnId: String) = put(idKey(sessionId, messageId), turnId)

    fun bindUuid(sessionId: String, sdkUuid: String, turnId: String) = put(uuidKey(sessionId, sdkUuid), turnId)

    private fun put(key: String, turnId: String) = _map.update { map ->
        if (map[key] == turnId) return@update map
        val kept = if (map.size >= MAX_BINDINGS) map.entries.drop(map.size - MAX_BINDINGS + 1).associate { it.key to it.value } else map
        LinkedHashMap(kept).apply { put(key, turnId) }
    }

    companion object {
        /** Kept per app run; old ones are only ever asked about by a Bookmark. */
        const val MAX_BINDINGS = 500

        private fun idKey(sessionId: String, messageId: String) = sessionId + "\nid:" + messageId

        private fun uuidKey(sessionId: String, sdkUuid: String) = sessionId + "\nuuid:" + sdkUuid

        /** A message's turn as [map] knows it in [sessionId]: by its own id, else by its record uuid. */
        fun known(map: Map<String, String>, item: ChatItem, sessionId: String): String? =
            map[idKey(sessionId, item.id)] ?: item.sdkUuid?.let { map[uuidKey(sessionId, it)] }
    }
}
