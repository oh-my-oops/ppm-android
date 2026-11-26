package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.LearnedWord
import dev.ohmyoops.ppm.protocol.LearningPair
import dev.ohmyoops.ppm.protocol.PromptWord
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What Settings → Voice writes about word lists and learned words (`voice-words-editor.tsx`, `voice-learned-words-list.tsx`). */
object VoiceSettingsText {
    private val SPACES = Regex("\\s+")

    /** [words] plus [word], unless it is empty or already there, compared without case (`addVoiceWord`). */
    fun addWord(words: List<String>, word: String): List<String>? {
        val clean = word.replace(SPACES, " ").trim()
        if (clean.isEmpty() || words.any { it.equals(clean, ignoreCase = true) }) return null
        return words + clean
    }

    /** The prompt's length as Whisper sees it: the words joined by ", " (`promptChars`). */
    fun promptChars(words: List<PromptWord>): Int = words.withIndex().sumOf { (i, w) -> w.word.length + if (i > 0) 2 else 0 }

    /** How much of [max] the words from [source] take, 0…1 and more (`share`). */
    fun promptShare(words: List<PromptWord>, source: String, max: Int): Double =
        words.filter { it.source == source }.sumOf { it.word.length + 2 }.toDouble() / maxOf(max, 1)

    private fun parse(at: String): Instant? = runCatching { Instant.parse(at) }.getOrNull()

    /** "today 02:14", "yesterday", "Tue", "12 Nov": how long ago, as briefly as reads clearly (`learnedWhen`). */
    fun learnedWhen(at: String, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val whenAt = parse(at) ?: return ""
        val day = whenAt.atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(day, now.atZone(zone).toLocalDate())
        return when {
            days <= 0 -> "today " + DateTimeFormatter.ofPattern("HH:mm", locale).format(whenAt.atZone(zone))
            days == 1L -> "yesterday"
            days < 7 -> DateTimeFormatter.ofPattern("EEE", locale).format(day)
            // `{ day: "numeric", month: "short" }`: the month first where the locale writes it so.
            else -> DateTimeFormatter.ofPattern(if (locale.country == "US") "MMM d" else "d MMM", locale).format(day)
        }
    }

    /** "used today 03:09" once said since it was learned, else "learned Tue"; the other date is the title (`learnedDates`). */
    fun learnedDates(word: LearnedWord, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): Pair<String, String> {
        val learned = "learned ${learnedWhen(word.at, now, zone, locale)}"
        val usedAt = word.lastUsedAt
        if (usedAt == null || usedAt == word.at) return learned to learned
        val used = "used ${learnedWhen(usedAt, now, zone, locale)}"
        return used to "$learned, last $used"
    }

    /** "clean-up · 3×", "chat · 3×", "your edit" (`learnedSourceLabel`). */
    fun sourceLabel(word: LearnedWord): String = when (word.source) {
        "cleanup" -> "clean-up · ${word.hits ?: 1}×"
        "chat" -> "chat · ${word.hits ?: 1}×"
        else -> "your edit"
    }

    /** How far a pair still being learned has got (`learningLabel`). */
    fun learningLabel(pair: LearningPair): String =
        if (pair.source == "chat") "chat · ${pair.chats} of 3 chats or days" else "clean-up · seen ${pair.hits}×"

    /** The words learned today, local day, for "Undo everything learned today" (`learnedToday`). */
    fun learnedToday(learned: List<LearnedWord>, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): List<String> {
        val start = now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()
        return learned.filter { parse(it.at)?.let { at -> !at.isBefore(start) } == true }.map { it.word }
    }

    /** Learned within the last seven days (`WEEK_MS`). */
    fun learnedThisWeek(word: LearnedWord, now: Instant = Instant.now()): Boolean {
        val at = parse(word.at) ?: return false
        return now.toEpochMilli() - at.toEpochMilli() < 7L * 24 * 60 * 60 * 1000
    }
}
