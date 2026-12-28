package dev.ohmyoops.ppm.state.assistant

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
private val DAY = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.UK)

/**
 * When a snooze ends, as a phrase (the web's `assistant-card-snooze-text.ts`): "16:30 today",
 * "tomorrow at 09:00", "Mon 28 Dec 09:00", in the user's zone, or the device's when it is unknown.
 */
fun snoozeUntilPhrase(until: Long, now: Long, zone: String?): String {
    val id = zone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
    val then = Instant.ofEpochMilli(until).atZone(id)
    val today = Instant.ofEpochMilli(now).atZone(id).toLocalDate()
    return when (then.toLocalDate()) {
        today -> "${CLOCK.format(then)} today"
        today.plusDays(1) -> "tomorrow at ${CLOCK.format(then)}"
        else -> DAY.format(then)
    }
}

/** The toast after a snooze: "Snoozed until tomorrow 09:00", as web says it. */
fun snoozedToastText(until: Long, now: Long, zone: String?): String =
    "Snoozed until " + snoozeUntilPhrase(until, now, zone).replaceFirst(Regex("^tomorrow at "), "tomorrow ")

/** The line under a snoozed card's title: "back at 16:30 today". */
fun snoozeBackText(until: Long, now: Long, zone: String?): String {
    val phrase = snoozeUntilPhrase(until, now, zone)
    return if (phrase.endsWith(" today")) "back at $phrase" else "back $phrase"
}
