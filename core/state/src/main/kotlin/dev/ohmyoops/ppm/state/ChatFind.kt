package dev.ohmyoops.ppm.state

import java.text.NumberFormat
import java.util.Locale

/**
 * Find in chat (ppm/152, `chat-find.ts`): every match of a query in the messages a chat has loaded.
 * The web marks matches in the drawn text; here each match names the message holding it, which the
 * bar scrolls to. Only what is loaded is searched: older pages not fetched yet are not.
 */
object ChatFind {
    /** At most this many matches are counted: a one-letter query in a long chat would find thousands. */
    const val MAX_MATCHES = 2000

    /** The text of [item] a person reads: its words and errors, not its tool calls' input. */
    fun searchableText(item: ChatItem): String = item.blocks.joinToString("\n") { b ->
        when (b) {
            is ChatBlock.Text -> b.text
            is ChatBlock.Error -> b.message
            else -> ""
        }
    }

    /** One entry per match, the id of the message holding it, in order; case-insensitive. */
    fun matches(items: List<ChatItem>, query: String, max: Int = MAX_MATCHES): List<String> {
        val needle = query.lowercase(Locale.ROOT)
        if (needle.isBlank()) return emptyList()
        val out = ArrayList<String>()
        for (item in items) {
            val hay = searchableText(item).lowercase(Locale.ROOT)
            var at = hay.indexOf(needle)
            while (at >= 0 && out.size < max) {
                out += item.id
                at = hay.indexOf(needle, at + needle.length)
            }
            if (out.size >= max) break
        }
        return out
    }

    /** The next index after a step, wrapping at both ends. */
    fun stepIndex(index: Int, count: Int, delta: Int): Int {
        if (count == 0) return -1
        if (index < 0) return if (delta > 0) 0 else count - 1
        return ((index + delta) % count + count) % count
    }

    /** "3 of 12", "No results", or "2,000+ matches" when the cap was hit. */
    fun countLabel(index: Int, count: Int, capped: Boolean): String {
        if (count == 0) return "No results"
        val f = NumberFormat.getIntegerInstance(Locale.US)
        val total = f.format(count) + if (capped) "+" else ""
        return if (index < 0) "$total ${if (count == 1) "match" else "matches"}" else "${f.format(index + 1)} of $total"
    }
}
