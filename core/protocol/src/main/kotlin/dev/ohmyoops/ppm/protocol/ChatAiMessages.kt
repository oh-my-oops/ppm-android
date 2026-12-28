package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/** One message a manager chat's AI wrote to the PPM Assistant (`AiMessageRow`, `lib/ai-messages-block.ts`). */
data class AiMessageRow(
    val id: String,
    val fromTitle: String,
    val urgent: Boolean,
    /** Written as the `needs` of a blocked card, not by the tool. */
    val blockedCard: Boolean,
    val text: String,
)

/**
 * The block PPM appends to the PPM Assistant's wake message when other chats' AIs wrote to it:
 * a header line the Assistant reads, then one JSON line, between `<ppm-ai-messages-v1>` tags at the
 * very end. Read only to draw a row per message; anything the server would not have written is
 * left as text.
 */
object ChatAiMessages {
    /** [rows] is null, and [content] unchanged, when there is no block or it cannot be read. */
    data class Decoded(val content: String, val rows: List<AiMessageRow>?)

    private const val START = "\n\n<ppm-ai-messages-v1>\n"
    private const val END = "\n</ppm-ai-messages-v1>"
    private const val MAX = 50

    fun decode(content: String): Decoded {
        val unread = Decoded(content, null)
        val (before, inner) = trailingBlock(content, START, END) ?: return unread
        // The header line first, then the JSON line.
        val at = inner.lastIndexOf("\n{")
        val json = if (at >= 0) inner.substring(at + 1) else inner.takeIf { it.startsWith("{") } ?: return unread
        val value = WireJson.parseOrNull(json)
        if (value["version"].int != 1) return unread
        val rows = value["messages"].array?.take(MAX)?.mapNotNull(::row)
        return if (rows.isNullOrEmpty()) unread else Decoded(before, rows)
    }

    private fun row(entry: JsonElement): AiMessageRow? {
        val text = entry["text"].string ?: return null
        val fromTitle = entry["fromTitle"].string ?: return null
        return AiMessageRow(
            id = entry["id"].string.orEmpty(),
            fromTitle = fromTitle,
            urgent = entry["urgent"].bool == true,
            blockedCard = entry["via"].string == "blocked_card",
            text = text,
        )
    }

    /** The first non-blank line of a message, at most [max] characters. */
    fun firstLine(text: String, max: Int = 100): String {
        val line = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        return if (line.length > max) line.take(max - 1) + "…" else line
    }
}
