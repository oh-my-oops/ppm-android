package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.protocol.CardFollowUp
import java.text.Normalizer

/*
 * What a folded answered card shows of the conversation under it (`answered-card-preview.ts`), and the
 * Markdown-to-one-line preview it is built with (`src/shared/plain-text-preview.ts`). Pure.
 */

/** Characters of the manager's answer a folded card previews (two lines at most are drawn). */
const val CARD_ANSWER_PREVIEW_CHARS = 280

/** How far back from the cut a word boundary is looked for before cutting mid-word. */
private const val WORD_BOUNDARY_SLACK = 24

/** How much of the Markdown a preview of `max` characters reads: a bound on the work whatever the input. */
private const val PREVIEW_INPUT_FACTOR = 16

private val M = setOf(RegexOption.MULTILINE)

// Line rules take spaces and tabs only, never `\s` (which also matches line breaks under MULTILINE).
private val FENCE_LINE = Regex("^[ \\t]{0,3}(?:```|~~~).*$", M)
private val HEADING = Regex("^[ \\t]{0,3}#{1,6}[ \\t]+", M)
private val TABLE_CELL_RULE = Regex(":?-{2,}:?")
private val LIST_MARK = Regex("^[ \\t]*(?:[-*+]|[0-9]{1,9}[.)])[ \\t]+(?:\\[[ xX]\\][ \\t]+)?", M)
private val IMAGE = Regex("!\\[([^\\]]*)\\]\\([^)]*\\)")
private val LINK = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
private val REF_LINK = Regex("\\[([^\\]]+)\\]\\[[^\\]]*\\]")
private val AUTOLINK = Regex("<((?:https?|mailto):[^>\\s]+)>")
private val HTML_TAG = Regex("</?[a-zA-Z][^>]*>")
private val INLINE_CODE = Regex("`+([^`\\n]+)`+")
private val STRONG = Regex("(\\*\\*|__)(?=\\S)([\\s\\S]*?\\S)\\1")
private val STRIKE = Regex("~~(?=\\S)([\\s\\S]*?\\S)~~")

/** `*x*` only where a star cannot be arithmetic: `2*3*4` keeps its stars. */
private val EM_STAR = Regex("(^|[^\\p{L}\\p{N}*])\\*(?=\\S)([^*]*?\\S)\\*(?![\\p{L}\\p{N}])")

/** `_x_` only between non-word characters, so `snake_case_name` keeps its underscores. */
private val EM_UNDERSCORE = Regex("(^|[^\\p{L}\\p{N}_])_(?=\\S)([^_]*?\\S)_(?![\\p{L}\\p{N}_])")
private val ESCAPED = Regex("\\\\([\\\\`*_{}\\[\\]()#+\\-.!>|~])")
private val PIPE = Regex("[ \\t]*\\|[ \\t]*")
private val EDGE_PIPE = Regex("^ · | · $", M)

/** Stands in for text no later rule may touch (an escaped character, inline code) until the end. */
private val HELD = Regex("\u0000([0-9]+)\u0001")

/** JavaScript's `\s`: Java's leaves out the no-break and the wide spaces. */
private const val JS_SPACE = "\\s\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF"
private val SPACES = Regex("[$JS_SPACE]+")
private val COMBINING = Regex("^\\p{M}$")
private val BOUNDARY = Regex("^[$JS_SPACE\\p{P}]$")
private val TRAILING_CUT = Regex("[$JS_SPACE.,;:!?…·-]+$")
private val TRAILING_PUNCT = Regex("[$JS_SPACE.,;:!?·-]+$")

/** Markdown as one line of plain text: no markup, no line breaks, whitespace collapsed (`markdownToPlainText`). */
fun markdownToPlainText(markdown: String): String {
    val held = mutableListOf<String>()
    fun hold(s: String): String {
        held += s
        return "\u0000${held.size - 1}\u0001"
    }
    var t = Normalizer.normalize(markdown, Normalizer.Form.NFC).replace(Regex("\r\n?"), "\n").replace(Regex("[\u0000\u0001]"), "")
    // `\*` is a star and `code` is code: neither may be read as emphasis by the rules below.
    t = ESCAPED.replace(t) { hold(it.groupValues[1]) }
    t = eachLine(eachLine(FENCE_LINE.replace(t, "")) { if (isRuleLine(it)) "" else it }) { if (isTableRuleLine(it)) "" else it }
    t = INLINE_CODE.replace(t) { hold(it.groupValues[1]) }
    t = LIST_MARK.replace(eachLine(HEADING.replace(t, ""), ::dropQuoteMarks), "")
    t = AUTOLINK.replace(REF_LINK.replace(LINK.replace(IMAGE.replace(t, "\$1"), "\$1"), "\$1"), "\$1")
    t = HTML_TAG.replace(t, " ")
    t = STRONG.replace(t, "\$2")
    t = STRIKE.replace(t, "\$1")
    t = EM_STAR.replace(t, "\$1\$2")
    t = EM_UNDERSCORE.replace(t, "\$1\$2")
    // A table row's cells read as a list; a lone pipe in prose reads the same.
    t = EDGE_PIPE.replace(PIPE.replace(t, " · "), "")
    t = HELD.replace(t) { held.getOrNull(it.groupValues[1].toInt()) ?: "" }
    return SPACES.replace(t, " ").trim()
}

/*
 * Three line rules of the web's are written here as code: as Java regexes their repeated groups
 * (`(?:[-*_][ \t]*){3,}`, `(?:>[ \t]?)+`, a table rule's cells) recurse once per repeat and overflow the
 * stack on a long line of `*`, `>` or `|--`, where JavaScript's engine does not.
 */

private fun eachLine(text: String, f: (String) -> String): String = text.split('\n').joinToString("\n", transform = f)

private fun isSpaceOrTab(c: Char) = c == ' ' || c == '\t'

/** `^[ \t]{0,3}(?:[-*_][ \t]*){3,}$`: a thematic break. */
private fun isRuleLine(line: String): Boolean {
    val indent = line.indexOfFirst { !isSpaceOrTab(it) }
    if (indent !in 0..3) return false
    var marks = 0
    for (c in line.substring(indent)) {
        when {
            c == '-' || c == '*' || c == '_' -> marks++
            !isSpaceOrTab(c) -> return false
        }
    }
    return marks >= 3
}

/** `^[ \t]*\|?[ \t]*:?-{2,}:?[ \t]*(?:\|[ \t]*:?-{2,}:?[ \t]*)*\|?[ \t]*$`: a table's header rule. */
private fun isTableRuleLine(line: String): Boolean {
    var body = line.trim { isSpaceOrTab(it) }
    if (body.startsWith("|")) body = body.substring(1)
    if (body.endsWith("|")) body = body.dropLast(1)
    if (body.isEmpty()) return false
    return body.split('|').all { TABLE_CELL_RULE.matches(it.trim { c -> isSpaceOrTab(c) }) }
}

/** `^[ \t]{0,3}(?:>[ \t]?)+` removed: a block quote's marks. */
private fun dropQuoteMarks(line: String): String {
    var i = 0
    while (i < line.length && i < 3 && isSpaceOrTab(line[i])) i++
    if (i >= line.length || line[i] != '>') return line
    while (i < line.length && line[i] == '>') {
        i++
        if (i < line.length && isSpaceOrTab(line[i])) i++
    }
    return line.substring(i)
}

private fun codePoints(text: String): List<String> {
    val out = ArrayList<String>(text.length)
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        out += String(Character.toChars(cp))
        i += Character.charCount(cp)
    }
    return out
}

/**
 * The first [max] characters of [text], cut where a word ends when one is near, with "…" added
 * (`cutPreview`). Counts code points, so neither a surrogate pair nor a letter and its accent is split.
 */
fun cutPreview(text: String, max: Int): String {
    val chars = codePoints(text)
    if (chars.size <= max) return text
    var end = maxOf(1, max - 1)
    while (end > 1 && COMBINING.matches(chars.getOrElse(end) { "" })) end--
    // A word that ends exactly at the cut is kept; otherwise the cut moves back to the last space.
    if (!BOUNDARY.matches(chars.getOrElse(end) { "" })) {
        val space = chars.subList(0, minOf(end + 1, chars.size)).lastIndexOf(" ")
        if (space > 0 && end - space <= WORD_BOUNDARY_SLACK) end = space
    }
    return TRAILING_CUT.replace(chars.subList(0, end).joinToString("").trimEnd(), "") + "…"
}

/** Markdown as a preview line of at most [max] characters; empty when there is no text in it (`markdownPreview`). */
fun markdownPreview(markdown: String?, max: Int): String {
    if (markdown.isNullOrEmpty()) return ""
    var head = markdown.take(max * PREVIEW_INPUT_FACTOR)
    // A cut between the halves of a surrogate pair leaves the first half alone at the end.
    if (head.isNotEmpty() && Character.isHighSurrogate(head.last())) head = head.dropLast(1)
    return cutPreview(markdownToPlainText(head), max)
}

/** Characters of the user's latest reply a folded card previews (one line is drawn). */
const val CARD_REPLY_PREVIEW_CHARS = 160

/**
 * One line of the user's reply and the first lines of the manager's answer, as plain text; [waiting]
 * when the latest reply has no answer yet, so the row says the manager is still to answer.
 */
data class AnsweredCardPreview(val reply: String, val answer: String, val waiting: Boolean = false)

/** The folded row's second line while the latest reply has no answer yet (`FOLLOWUP_WAITING_LINE`). */
const val FOLLOWUP_WAITING_LINE = "Waiting for the manager's answer"

/**
 * The preview of a card's latest round of reply and answer; null when there is none, or it has nothing
 * to show. A reply still waiting is previewed at once, marked as waiting (`answeredCardPreview`).
 * [followUps] are the card's rounds; an older server keeps only [followUp].
 */
fun answeredCardPreview(followUp: CardFollowUp?, followUps: List<CardFollowUp> = emptyList()): AnsweredCardPreview? {
    val f = followUps.lastOrNull() ?: followUp ?: return null
    // The card keeps the reply whole (or nearly): the fold shows its first line.
    val reply = markdownPreview(f.reply, CARD_REPLY_PREVIEW_CHARS)
    if (f.state == "waiting") return if (reply.isNotEmpty()) AnsweredCardPreview(reply, "", waiting = true) else null
    var answer: String
    if (f.state != null) {
        // Stopped, or no answer came back: the card, opened, says which; folded, only the reply shows.
        answer = ""
    } else if (f.newCards.isNotEmpty()) {
        // The new card is the answer: its title says what the manager asked or decided.
        val rest = f.newCards.size - 1
        answer = "New card: “" + f.newCards.first().second + "”" + (if (rest > 0) " and $rest more" else "")
    } else {
        answer = markdownPreview(f.text, CARD_ANSWER_PREVIEW_CHARS)
        // The kept answer was cut already (the rest is in the manager chat): say so when this did not.
        if (answer.isNotEmpty() && f.truncated && !answer.endsWith("…")) answer = TRAILING_PUNCT.replace(answer, "") + "…"
    }
    return if (reply.isNotEmpty() || answer.isNotEmpty()) AnsweredCardPreview(reply, answer) else null
}

/** Whether the latest round has its answer: the fold says "manager answered" only then (a newer reply may wait). */
fun latestRoundAnswered(rounds: List<CardFollowUp>): Boolean = rounds.lastOrNull()?.let { it.state == null } ?: false
