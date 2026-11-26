package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * The hints PPM's server attaches after a voice message sent as Whisper heard it
 * (`shared/chat-voice-hints.ts`): words this user's speech was misheard as before, and project
 * words that sound close. Only the server writes one; the app only takes it off the message so the
 * bubble never shows it, and so the answer after it may draw "AI hiểu".
 */
data class VoiceHints(val misheard: List<Pair<String, String>>, val close: List<String>)

object ChatVoiceHints {
    private const val INTRO = "PPM attached this to the voice message above; the user did not write it. The transcript is the speech " +
        "recogniser's own text, not corrected. \"misheard\" lists words this user's speech was recognised as before " +
        "(heard) when they meant another (meant); \"close\" lists the project's own words that sound like a word in " +
        "the transcript. Read the transcript with these in mind. Where a word matters for an action (a task code, a " +
        "file, a person, a command) and you are still unsure what was said, ask before acting."

    const val BLOCK_START = "\n\n<ppm-voice-hints-v1>\n" + INTRO +
        " When you read any word " +
        "of the transcript as a different word than written, make the very first line of your answer exactly " +
        "\"Hiểu là: <as written> → <as you read it>\", several pairs separated by \"; \", then answer as usual; " +
        "leave the line out when you read every word as written.\n"

    /** The header the first build wrote, still decoded. */
    const val BLOCK_START_V1_PLAIN = "\n\n<ppm-voice-hints-v1>\n" + INTRO + "\n"

    const val BLOCK_END = "\n</ppm-voice-hints-v1>"
    private const val DATA_PREFIX = "Hints (JSON): "
    private const val MAX_MISHEARD = 12
    private const val MAX_CLOSE = 20
    private const val MAX_CHARS = 60

    private val LINE_BREAKS = Regex("[\\u0000-\\u001f\\u007f\\u2028\\u2029]")

    data class Decoded(val content: String, val voiceHints: VoiceHints?)

    private fun isHintWord(value: JsonElement?): Boolean {
        val word = value.string ?: return false
        return word.jsTrim() == word && word.isNotEmpty() && word.codePointCount(0, word.length) <= MAX_CHARS && !LINE_BREAKS.containsMatchIn(word)
    }

    /** `validateVoiceHints`: every field checked, nothing else allowed. */
    fun validate(value: JsonElement?): VoiceHints? {
        val obj = value as? JsonObject ?: return null
        if (obj.keys.any { it !in setOf("version", "misheard", "close") }) return null
        if (obj["version"].double != 1.0) return null
        val misheard = obj["misheard"].array ?: return null
        val close = obj["close"].array ?: return null
        if (misheard.size > MAX_MISHEARD || close.size > MAX_CLOSE) return null
        val pairs = misheard.map { item ->
            val pair = item as? JsonObject ?: return null
            if (pair.keys.any { it != "heard" && it != "meant" }) return null
            if (!isHintWord(pair["heard"]) || !isHintWord(pair["meant"])) return null
            pair["heard"].string!! to pair["meant"].string!!
        }
        if (!close.all(::isHintWord)) return null
        return VoiceHints(pairs, close.map { it.string!! })
    }

    /** The block as the server writes it, for checking a decoded one byte for byte. */
    private fun block(hints: VoiceHints, start: String): String {
        val json = buildString {
            append("{\"version\":1,\"misheard\":[")
            hints.misheard.forEachIndexed { i, (heard, meant) ->
                if (i > 0) append(',')
                append("{\"heard\":")
                appendJsString(heard)
                append(",\"meant\":")
                appendJsString(meant)
                append('}')
            }
            append("],\"close\":[")
            hints.close.forEachIndexed { i, word ->
                if (i > 0) append(',')
                appendJsString(word)
            }
            append("]}")
        }
        val safe = buildString {
            for (c in json) {
                if (c == '<' || c == '>' || c == '&' || c == ' ' || c == ' ') append("\\u%04x".format(c.code)) else append(c)
            }
        }
        return "$start$DATA_PREFIX$safe$BLOCK_END"
    }

    /** A trailing hints block split off [content] (`decodeVoiceHints`); one that does not rebuild exactly stays text. */
    fun decode(content: String): Decoded {
        if (!content.endsWith(BLOCK_END)) return Decoded(content, null)
        var at = -1
        var start = BLOCK_START
        for (candidate in listOf(BLOCK_START, BLOCK_START_V1_PLAIN)) {
            val found = content.lastIndexOf(candidate)
            if (found > at) {
                at = found
                start = candidate
            }
        }
        if (at < 0) return Decoded(content, null)
        val inner = content.substring(at + start.length, content.length - BLOCK_END.length)
        if (!inner.startsWith(DATA_PREFIX)) return Decoded(content, null)
        val hints = validate(WireJson.parseOrNull(inner.substring(DATA_PREFIX.length))) ?: return Decoded(content, null)
        if (block(hints, start) != content.substring(at)) return Decoded(content, null)
        return Decoded(content.substring(0, at), hints)
    }
}

/**
 * "Hiểu là: BPM → PPM; scale → Slack" (`shared/voice-understood.ts`): the line an AI opens its
 * answer with when it read a word of a voice transcript differently. The chat draws it as
 * "AI hiểu: …" above the answer.
 */
data class UnderstoodPair(val heard: String, val meant: String)

object VoiceUnderstood {
    private const val MAX_PAIRS = 6
    private const val MAX_CHARS = 60
    private const val MAX_WORDS = 4
    private val PREFIXES = listOf("Hiểu là", "Understood as")

    private val ARROW = Regex("""(?U)\s*(?:→|->|=>)\s*""")
    private val QUOTES = Regex("""(?U)^[\s"'`“”‘’*_]+|[\s"'`“”‘’*_.]+$""")
    private val INNER_QUOTE = Regex("""["'`“”‘’]""")
    private val LINE = Regex(
        "(?U)^[\\s>*_]*(?:" + PREFIXES.joinToString("|") { it.replace(" ", "\\s+") } + ")\\s*[*_]*\\s*:\\s*[*_]*\\s*(.+)$",
        setOf(RegexOption.IGNORE_CASE),
    )

    private fun clean(side: String) = side.replace(QUOTES, "").replace(Regex("(?U)\\s+"), " ").jsTrim()

    /** The pairs on one line in the understood form, or null (`parseUnderstoodPairs`). */
    fun parse(line: String): List<UnderstoodPair>? {
        val m = LINE.find(java.text.Normalizer.normalize(line, java.text.Normalizer.Form.NFC)) ?: return null
        val pieces = m.groupValues[1].split(";").filter { it.jsTrim().isNotEmpty() }
        if (pieces.isEmpty() || pieces.size > MAX_PAIRS) return null
        val pairs = mutableListOf<UnderstoodPair>()
        for (piece in pieces) {
            val sides = piece.split(ARROW)
            if (sides.size != 2) return null
            val heard = clean(sides[0])
            val meant = clean(sides[1])
            if (heard.isEmpty() || meant.isEmpty() || heard.lowercase() == meant.lowercase()) return null
            val fits = listOf(heard, meant).all { side ->
                side.codePointCount(0, side.length) <= MAX_CHARS && side.split(" ").size <= MAX_WORDS && !INNER_QUOTE.containsMatchIn(side)
            }
            if (!fits) return null
            if (pairs.any { it.heard.lowercase() == heard.lowercase() }) return null
            pairs += UnderstoodPair(heard, meant)
        }
        return pairs
    }

    data class Split(val pairs: List<UnderstoodPair>, val rest: String)

    /**
     * The understood line split off the start of an answer, or null (`splitUnderstoodLine`). While
     * the answer still streams (`complete` false) only a line that has ended counts.
     */
    fun split(text: String, complete: Boolean = true): Split? {
        val start = text.indexOfFirst { !isJsSpace(it) }
        if (start < 0) return null
        val end = text.indexOf('\n', start)
        if (end < 0 && !complete) return null
        val line = if (end < 0) text.substring(start) else text.substring(start, end)
        val pairs = parse(line) ?: return null
        val rest = if (end < 0) "" else text.substring(end + 1).replaceFirst(Regex("(?U)^\\s*\\n"), "")
        return Split(pairs, rest)
    }

    /** "BPM → PPM; scale → Slack". */
    fun format(pairs: List<UnderstoodPair>): String = pairs.joinToString("; ") { "${it.heard} → ${it.meant}" }
}
