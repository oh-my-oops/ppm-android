package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.CapBlock
import dev.ohmyoops.ppm.protocol.CapState
import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.protocol.DailyGuard
import dev.ohmyoops.ppm.protocol.UsageCaps
import dev.ohmyoops.ppm.protocol.UsageInfo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The words an account card says about usage caps and the Daily guard, as the web's
 * `shared/account-usage-caps.ts` and `daily-guard-row.tsx` (ppm-rs) say them. The card never works
 * a cap out: everything here draws what the server answered in `capState` and `dailyGuard`.
 */

/** The cap windows of a Claude account: 5-hour and weekly, Fable once it reports a Fable bar or already has a Fable cap, then the two daily ones. */
fun claudeCapWindows(usage: AccountUsage, caps: UsageCaps?): List<CapWindow> {
    val fable = usage.weeklyScoped.any { it.label.orEmpty().trim().equals("fable", ignoreCase = true) } || caps?.isSet(CapWindow.Fable) == true
    return buildList {
        add(CapWindow.Session)
        add(CapWindow.Weekly)
        if (fable) add(CapWindow.Fable)
        add(CapWindow.DailyWeek)
        add(CapWindow.Daily5h)
    }
}

/** A Codex account's: a plan with only a weekly quota has no 5-hour cap. */
fun codexCapWindows(usage: UsageInfo): List<CapWindow> =
    if (usage.session == null && usage.weekly != null) {
        listOf(CapWindow.Weekly, CapWindow.DailyWeek, CapWindow.Daily5h)
    } else {
        listOf(CapWindow.Session, CapWindow.Weekly, CapWindow.DailyWeek, CapWindow.Daily5h)
    }

/** An Antigravity model group's. */
val AGY_CAP_WINDOWS = listOf(CapWindow.Session, CapWindow.Weekly, CapWindow.DailyWeek, CapWindow.Daily5h)

/** "5-hour 95% · Weekly 95%", or null when nothing is capped (`capSummary`). */
fun capSummary(caps: UsageCaps?, windows: List<CapWindow>): String? {
    val set = windows.filter { caps?.isSet(it) == true }
    if (set.isEmpty()) return null
    return set.joinToString(" · ") { "${it.label} ${caps!!.limits.getValue(it)}%" }
}

/** The chip on a held-back card: "Cap reached · 95%" (`capChipText`). */
fun capChipText(block: CapBlock): String = if (block.early) "Near cap · ${block.cap}%" else "Cap reached · ${block.cap}%"

/** What the chip beside the name says, or null for none: the block (Fable-only ones named), else "Cap not checked" (`CapReachedChip`). */
fun capChipLabel(state: CapState?): String? {
    val block = state?.blocked ?: state?.fableBlocked
    if (block == null) return if (capUncheckedLines(state).isNotEmpty()) "Cap not checked" else null
    return if (state?.blocked == null) "Fable ${capChipText(block)}" else capChipText(block)
}

/** The line under the bars of a held-back card (`capHeldBackText`). */
fun capHeldBackText(block: CapBlock, fableOnly: Boolean = false, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val what = if (fableOnly) "Held back from Fable turns." else "Held back from new turns."
    val back = block.resetsAt?.let { " ${block.window.label} resets ${formatBack(it, now, zone)}." }.orEmpty()
    if (!block.early) return "$what$back"
    val why = if (block.rate != null) {
        " ${block.used.roundToInt()}% read ${block.ageMinutes.roundToInt()} min ago, rising about ${"%.1f".format(Locale.ROOT, block.rate)}%/min."
    } else {
        " ${block.used.roundToInt()}% read ${block.ageMinutes.roundToInt()} min ago."
    }
    return "${what.replace(".", " early.")}$why$back"
}

private fun formatBack(iso: String, now: Long, zone: ZoneId): String {
    val at = isoMillis(iso) ?: return "soon"
    val moment = Instant.ofEpochMilli(at).atZone(zone)
    val time = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()).format(moment)
    return if (at - now < 20 * 3_600_000L) time else "${DateTimeFormatter.ofPattern("EEE", Locale.getDefault()).format(moment)} $time"
}

/** "Weekly cap 95% not checked: no usage has been read yet. PPM may spend past it." for each cap the server cannot check. */
fun capUncheckedLines(state: CapState?): List<String> =
    state?.unchecked.orEmpty().map { "${it.window.label} cap ${it.cap}% not checked: ${it.reason}. PPM may spend past it." }

/** "Today: 12% of weekly · 140% of 5-hour", from the server's `dailyUsed`; null when no daily cap has a figure (`capTodayText`). */
fun capTodayText(state: CapState?): String? {
    val parts = listOfNotNull(
        state?.dailyWeekUsed?.let { "${jsNumber(it)}% of weekly" },
        state?.daily5hUsed?.let { "${jsNumber(it)}% of 5-hour" },
    )
    return if (parts.isEmpty()) null else "Today: ${parts.joinToString(" · ")}"
}

/** A number as JavaScript prints it: no trailing ".0". */
private fun jsNumber(v: Double): String = if (v == Math.floor(v)) v.toLong().toString() else v.toString()

/** One line of the Daily guard block, red when it is holding turns back. */
data class GuardLine(val text: String, val held: Boolean)

/**
 * The block's lines (`daily-guard-row.tsx`): one per model group for Antigravity, else one. Held means the guard is on for it
 * and it is at its cap; the whole block is red when [DailyGuard.held].
 */
fun dailyGuardLines(guard: DailyGuard): List<GuardLine> {
    fun pct(n: Double) = (n * 100).roundToInt()
    if (guard.groups.isNotEmpty()) {
        return guard.groups.map { (name, g) ->
            val held = g.enabled && g.blocked
            GuardLine(
                if (held) "$name: ${pct(g.used)}% used / ${pct(g.cap)}% daily cap. Paused." else "$name: weekday ${g.day}/5, ${pct(g.cap)}% daily cap, ${pct(g.used)}% used",
                held,
            )
        }
    }
    val held = guard.enabled && guard.blocked
    return listOf(
        GuardLine(
            if (held) "${pct(guard.used)}% used / ${pct(guard.cap)}% daily cap. New turns paused." else "Weekday ${guard.day}/5, ${pct(guard.cap)}% daily cap",
            held,
        ),
    )
}

/** The one tooltip, the same for every provider (`DAILY_GUARD_HELP`). */
const val DAILY_GUARD_HELP =
    "Spreads the weekly quota across the five weekdays, 20% more each Monday to Friday from 00:00 by the server's calendar. Weekends keep the previous cap; what you do not use carries forward. Turn it off any time to use the remaining quota freely."
