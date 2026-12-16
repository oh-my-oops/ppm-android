package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.VoiceReplyConfig
import dev.ohmyoops.ppm.protocol.VoiceUnderstood
import kotlinx.coroutines.flow.StateFlow

/*
 * Reading an answer aloud (ppm/156): what of it can be read (`spoken-text-strip.ts`), in which
 * pieces and which language (`browser-voice.ts`), which of the phone's voices reads it, and who
 * reads it (`listenMode`, `voice-reply-client.ts`).
 */
object SpokenText {
    /** As much of an answer as is read: the PPM voice takes the same. */
    const val MAX_READ_CHARS = 12_000

    /** Longest piece spoken as one utterance. */
    const val MAX_SENTENCE_CHARS = 220

    private val PPM_BLOCK = Regex("<(ppm-[a-z0-9-]+)[^>]*>[\\s\\S]*?</\\1>", RegexOption.IGNORE_CASE)
    private val FENCE = Regex("```[\\s\\S]*?(```|$)")
    private val TILDES = Regex("~~~[\\s\\S]*?(~~~|$)")
    private val TABLE_ROW = Regex("^\\|.*\\|$")
    private val TABLE_RULE = Regex("^[|:\\-\\s]+$")
    private val RULE = Regex("^(-{3,}|\\*{3,}|_{3,})$")
    private val HEADING = Regex("^#{1,6}\\s+")
    private val QUOTE = Regex("^>\\s?")
    private val BULLET = Regex("^([-*+]|\\d+[.)])\\s+")
    private val IMAGE = Regex("!\\[[^\\]]*]\\([^)]*\\)")
    private val LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")
    private val URL = Regex("<?https?://[^\\s>)]+>?")
    private val CODE = Regex("`([^`]*)`")
    private val PATH = Regex("(^|\\s)(?:[A-Za-z]:\\\\|~/|\\.{0,2}/)\\S*")
    private val EMPHASIS = Regex("\\*\\*|__|(?<!\\w)[*_](?!\\s)|(?<!\\s)[*_](?!\\w)|~~")
    private val TAG = Regex("</?[a-z][^>]*>", RegexOption.IGNORE_CASE)
    private val CODE_FILE = Regex("\\.(ts|tsx|js|json|md|sh|ps1|py|yml|yaml)$", RegexOption.IGNORE_CASE)
    private val VIETNAMESE = Regex("(?iu)[ăđơưạảấầẩẫậắằẳẵặẹẻẽếềểễệỉịọỏốồổỗộớờởỡợụủứừửữựỳỵỷỹ]")
    private val SENTENCE_END = Regex("(?U)(?<=[.!?…。])\\s+")
    private val SPOKEN = Regex("[\\p{L}\\p{N}]")

    /**
     * The part of an answer that can be read aloud (`stripForSpeech`): no code blocks, tables,
     * links' targets, file paths, tool lines, `<ppm-…>` blocks or the "Hiểu là: …" line, and no
     * Markdown marks.
     */
    fun strip(markdown: String): String {
        var text = markdown.replace(Regex("\r\n?"), "\n")
        VoiceUnderstood.split(text, complete = true)?.let { text = it.rest }
        text = text.replace(PPM_BLOCK, " ").replace(FENCE, " ").replace(TILDES, " ")
        val lines = ArrayList<String>()
        for (raw in text.split("\n")) {
            val line = raw.trim()
            if (line.isEmpty()) {
                lines += ""
                continue
            }
            if (TABLE_ROW.matches(line) || TABLE_RULE.matches(line) && line.contains("-")) continue
            if (line.startsWith("🔧")) continue
            if (RULE.matches(line)) continue
            lines += line.replaceFirst(HEADING, "").replaceFirst(QUOTE, "").replaceFirst(BULLET, "")
        }
        return lines.joinToString("\n")
            .replace(IMAGE, " ")
            .replace(LINK, "$1")
            .replace(URL, " ")
            .replace(CODE) { m -> if (looksLikePath(m.groupValues[1])) " " else m.groupValues[1] }
            .replace(PATH, " ")
            .replace(EMPHASIS, "")
            .replace(TAG, " ")
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" *\\n *"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    private fun looksLikePath(code: String): Boolean =
        (code.contains('/') || code.contains('\\')) && !code.any { it.isWhitespace() } || CODE_FILE.containsMatchIn(code)

    /** Vietnamese letters with marks no other Latin-script language uses. */
    fun looksVietnamese(text: String): Boolean = VIETNAMESE.containsMatchIn(text)

    /** `vi` when the answer has Vietnamese letters, else `en` (`answerLanguage`). */
    fun language(text: String): String = if (looksVietnamese(text)) "vi" else "en"

    /** The tag an utterance gets when the device has no voice for [lang]. */
    fun languageTag(lang: String): String = if (lang == "vi") "vi-VN" else "en-US"

    /** What an answer reads as, in utterances (`spokenSentences`): the stripped answer cut at sentence ends. */
    fun sentences(answer: String, max: Int = MAX_SENTENCE_CHARS): List<String> {
        val text = strip(answer.take(MAX_READ_CHARS))
        val out = ArrayList<String>()
        for (line in text.split(Regex("\\n+"))) {
            for (sentence in line.split(SENTENCE_END)) {
                val s = sentence.trim()
                if (s.isNotEmpty() && SPOKEN.containsMatchIn(s)) out += cutLong(s, max)
            }
        }
        return out
    }

    /** One piece longer than [max], cut at a comma or a space. */
    private fun cutLong(piece: String, max: Int): List<String> {
        val out = ArrayList<String>()
        var rest = piece
        while (rest.length > max) {
            val window = rest.substring(0, max)
            var at = maxOf(window.lastIndexOf(", "), window.lastIndexOf("; "), window.lastIndexOf(": "))
            if (at < max * 0.4) at = window.lastIndexOf(" ")
            if (at <= 0) at = max - 1
            out += rest.substring(0, at + 1).trim()
            rest = rest.substring(at + 1).trim()
        }
        if (rest.isNotEmpty()) out += rest
        return out
    }
}

/** The parts of a device voice a choice is made on (`VoiceLike`). [id] is what a pick keeps. */
data class DeviceVoice(val id: String, val name: String, val lang: String, val isDefault: Boolean = false)

/** Which of the device's voices reads a language (`pickVoice`, `voicesFor`, `voiceScore`). */
object DeviceVoices {
    private fun norm(tag: String) = tag.lowercase().replace('_', '-')

    fun speaks(v: DeviceVoice, lang: String): Boolean {
        val l = norm(v.lang)
        return l == lang || l.startsWith("$lang-")
    }

    private val GOOD = Regex("natural|neural|online|premium|enhanced|wavenet|siri", RegexOption.IGNORE_CASE)
    private val VENDOR = Regex("google|microsoft", RegexOption.IGNORE_CASE)
    private val POOR = Regex("espeak|compact|eloquence|novelty", RegexOption.IGNORE_CASE)

    /** How good a voice is for [lang], or null when it does not speak it. */
    fun score(v: DeviceVoice, lang: String, locale: String = ""): Int? {
        if (!speaks(v, lang)) return null
        var score = 0
        if (GOOD.containsMatchIn(v.name)) score += 20
        if (VENDOR.containsMatchIn(v.name)) score += 6
        if (POOR.containsMatchIn(v.name)) score -= 15
        val page = norm(locale)
        if (page.isNotEmpty() && norm(v.lang) == page) {
            score += 5
        } else if (norm(v.lang) == norm(SpokenText.languageTag(lang))) {
            score += 3
        }
        if (v.isDefault) score += 2
        return score
    }

    /** This device's pick when it still has it, else the best scored. */
    fun pick(voices: List<DeviceVoice>, lang: String, locale: String = "", picked: String? = null): DeviceVoice? {
        if (picked != null) voices.firstOrNull { it.id == picked && speaks(it, lang) }?.let { return it }
        var best: DeviceVoice? = null
        var bestScore = Int.MIN_VALUE
        for (v in voices) {
            val s = score(v, lang, locale) ?: continue
            if (s > bestScore) {
                best = v
                bestScore = s
            }
        }
        return best
    }

    /** Every voice of [lang], best first: the choices Settings offers. */
    fun forLanguage(voices: List<DeviceVoice>, lang: String, locale: String = ""): List<DeviceVoice> =
        voices.mapNotNull { v -> score(v, lang, locale)?.let { v to it } }
            .sortedWith(compareByDescending<Pair<DeviceVoice, Int>> { it.second }.thenBy { it.first.name })
            .map { it.first }
}

/** Who reads an answer aloud here (`ListenMode`). */
enum class ListenMode { HOST, DEVICE }

/**
 * `listenMode`: the PPM voice when it is the one chosen and installed, else the phone's voice,
 * else the PPM voice if that is all there is, else nothing.
 */
fun listenMode(installed: Boolean, settings: VoiceReplyConfig?, device: Boolean): ListenMode? = when {
    settings?.engine == "host" && installed -> ListenMode.HOST
    device -> ListenMode.DEVICE
    installed -> ListenMode.HOST
    else -> null
}

/**
 * Sessions this device sent a message in, and when (`noteMessageSent`, `takeAutoplaySend`): with
 * Auto-listen on, the reply to that message plays here by itself, once, within 10 minutes.
 */
class VoiceReplyAutoplay(private val clock: () -> Long = System::currentTimeMillis) {
    private data class Sent(val at: Long, val voice: Boolean)

    private val sent = HashMap<String, Sent>()

    /** [voice]: the message was a voice message. */
    @Synchronized
    fun noteSent(sessionId: String, voice: Boolean) {
        sent[sessionId] = Sent(clock(), voice)
    }

    /** The send this answers for, spent: whether it was spoken, or null for none recent. */
    @Synchronized
    fun take(sessionId: String): Boolean? {
        val s = sent.remove(sessionId) ?: return null
        return if (clock() - s.at <= WINDOW_MS) s.voice else null
    }

    /** Forgets every send: the server they went to is no longer the app's. */
    @Synchronized
    fun clear() {
        sent.clear()
    }

    /**
     * `browserAutoListenDue`: this device's own turn ended as it should, with Auto-listen on, read
     * by the phone's voice, after a spoken message (or any, with "after every message").
     */
    fun deviceDue(sessionId: String, settings: VoiceReplyConfig?, mode: ListenMode?): Boolean {
        if (settings?.enabled != true || mode != ListenMode.DEVICE) return false
        val voice = take(sessionId) ?: return false
        return settings.`when` == "always" || voice
    }

    companion object {
        const val WINDOW_MS = 10 * 60_000L
    }
}

/** What reads aloud now, for every Listen button (`usePlayback`). Ids are `<session>|<text key>`. */
data class ListenPlayback(
    val playing: String? = null,
    val making: Set<String> = emptySet(),
    val paused: Boolean = false,
    val pausable: Boolean = false,
)

/** A chat's Listen: what plays, and pressing it for an answer's text. */
interface AnswerListen {
    val playback: StateFlow<ListenPlayback>

    /** The answer's id in [playback]. */
    fun idOf(text: String): String

    fun press(text: String)

    fun pause()

    fun resume()
}
