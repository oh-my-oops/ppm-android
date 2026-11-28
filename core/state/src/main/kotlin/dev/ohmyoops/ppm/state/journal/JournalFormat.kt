package dev.ohmyoops.ppm.state.journal

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

/*
 * How the Journal names days and months (`journal-format.ts`). A day is a calendar date
 * ("YYYY-MM-DD") on the server's clock, never an instant, so it is read as a [LocalDate]: no zone
 * can move it to the day before.
 */

/** What `?project=` names the All-projects journal by. */
const val JOURNAL_ALL = "all"

/** One page per day is "today" until the server says otherwise: a day string, or null when it is not one. */
fun journalDate(day: String): LocalDate? = try {
    LocalDate.parse(day)
} catch (_: DateTimeParseException) {
    null
}

/** "Thursday, 27 November 2026". */
fun journalDayTitle(day: String, locale: Locale = Locale.getDefault()): String =
    journalDate(day)?.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", locale)) ?: day

/** "Today", "Yesterday", or "Thu 27". */
fun journalDayLabel(day: String, today: String?, locale: Locale = Locale.getDefault()): String {
    if (today != null && day == today) return "Today"
    if (today != null && day == shiftJournalDay(today, -1)) return "Yesterday"
    return journalDate(day)?.format(DateTimeFormatter.ofPattern("EEE d", locale)) ?: day
}

/** [day] moved by [by] days. */
fun shiftJournalDay(day: String, by: Int): String = journalDate(day)?.plusDays(by.toLong())?.toString() ?: day

/** "2026-11". */
fun journalMonthOf(day: String): String = day.take(7)

/** "November 2026". */
fun journalMonthTitle(month: String, locale: Locale = Locale.getDefault()): String =
    journalDate("$month-15")?.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale)) ?: month

/** The items grouped by the month of their day, newest month first, in the order given. */
fun <T> groupJournalByMonth(items: List<T>, dayOf: (T) -> String): List<Pair<String, List<T>>> {
    val out = mutableListOf<Pair<String, MutableList<T>>>()
    for (item in items) {
        val month = journalMonthOf(dayOf(item))
        val last = out.lastOrNull()
        if (last?.first == month) last.second += item else out += month to mutableListOf(item)
    }
    return out
}

/** "14:05", or "27 Nov, 14:05" for a change not made today. */
fun journalChangeTime(ms: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
    val at = Instant.ofEpochMilli(ms).atZone(zone)
    val sameDay = at.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return if (sameDay) at.format(DateTimeFormatter.ofPattern("HH:mm", locale)) else at.format(DateTimeFormatter.ofPattern("d MMM, HH:mm", locale))
}

/** A chat link PPM writes into a page: `/project/<name>/chat/<provider>/<id>`. */
data class JournalChatLink(val project: String, val providerId: String, val sessionId: String)

private val CHAT_LINK = Regex("""^/project/([^/?#]+)/chat/(?:([^/?#]+)/)?([^/?#]+)$""")

fun parseJournalChatLink(href: String?): JournalChatLink? {
    val m = href?.let { CHAT_LINK.matchEntire(it) } ?: return null
    return try {
        JournalChatLink(
            project = decode(m.groupValues[1]),
            providerId = m.groups[2]?.value?.let(::decode) ?: "claude",
            sessionId = decode(m.groupValues[3]),
        )
    } catch (_: IllegalArgumentException) {
        null
    }
}

/** `decodeURIComponent`: `%XX` sequences only, a `+` kept as itself. */
private fun decode(text: String): String = java.net.URLDecoder.decode(text.replace("+", "%2B"), "UTF-8")

/** Whether a change of [changedProject]'s page touches a view of [journal] (a project name or `all`). */
fun journalChangeConcerns(journal: String, changedProject: String): Boolean = journal == JOURNAL_ALL || journal == changedProject

/** The tab title of a journal (`journalTabTitle`). */
fun journalTabTitle(project: String): String = if (project == JOURNAL_ALL) "Journal · All projects" else "Journal · $project"

/** A history row's verb (`KIND_LABEL` in journal-history.tsx). */
fun journalChangeKindLabel(kind: String): String = when (kind) {
    "edit" -> "Edited the page"
    "append" -> "Added a line"
    "summary" -> "Wrote the summary"
    "section" -> "Wrote a section"
    "undo" -> "Undid a change"
    else -> "Changed the page"
}

/** A daily summary time the server takes (`JOURNAL_TIME_RE`). */
fun isJournalTime(text: String): Boolean = Regex("""^([01]\d|2[0-3]):[0-5]\d$""").matches(text)

/** "just now", "5m ago", "3h ago", "2d ago", or "Nov 21" (`formatRelativeDate`): when the daily summary last ran. */
fun journalRelativeDate(ms: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
    val minutes = Math.floorDiv(now - ms, 60_000L)
    if (minutes < 1) return "just now"
    if (minutes < 60) return "${minutes}m ago"
    val hours = minutes / 60
    if (hours < 24) return "${hours}h ago"
    val days = hours / 24
    if (days < 7) return "${days}d ago"
    return Instant.ofEpochMilli(ms).atZone(zone).format(DateTimeFormatter.ofPattern("MMM d", locale))
}
