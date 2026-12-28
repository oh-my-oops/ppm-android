package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AccountInfo
import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.AntigravityAccount
import dev.ohmyoops.ppm.protocol.CodexAccount
import dev.ohmyoops.ppm.protocol.LimitBucket
import dev.ohmyoops.ppm.protocol.UsageInfo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Why chats skip an account for now, and until when. */
data class AccountHold(val untilMillis: Long, val reason: String)

private const val LIMIT_REACHED = "usage limit reached"

/** A usage window as the web's accounts view judges it (`isWindowFull`): a 5-hour one stops a turn at 95 %. */
private class Window(utilization: Double?, resetsAt: String?, private val level: Int = 100) {
    private val percent = utilization?.let(::usagePercent)
    val resetsAt = isoMillis(resetsAt)

    fun full(now: Long): Boolean = (percent ?: 0) >= level && (resetsAt == null || resetsAt > now)
}

private fun window(bucket: LimitBucket?, level: Int = 100) = Window(bucket?.utilization, bucket?.resetsAt, level)

/** The latest reset among the full windows: the account is free only once all of them refilled. */
private fun List<Window>.fullUntil(now: Long): Long? = filter { it.full(now) }.mapNotNull { it.resetsAt }.maxOrNull()

private fun millis(seconds: Long?): Long? = seconds?.takeIf { it > 0 }?.times(1000)

/** The web's `claudeAccountRow`: null when nothing holds it, or its cap box already says why. */
fun claudeAccountHold(info: AccountInfo?, usage: AccountUsage, now: Long): AccountHold? {
    if (info != null && (info.status == "disabled" || claudeTokenNote(info, now)?.needsSignIn == true)) return null
    val blocked = info?.caps?.state?.blocked
    val limitUntil = millis(info?.limitUntil)
    if (blocked != null && limitUntil == null) return null
    val windows = listOf(window(usage.session, 95), window(usage.weekly))
    val parked = millis(info?.cooldownUntil)?.takeIf { info?.status == "cooldown" && it > now }
    val until = limitUntil ?: isoMillis(blocked?.resetsAt) ?: parked ?: windows.fullUntil(now) ?: return null
    val held = until > now || blocked != null || windows.any { it.full(now) }
    if (!held) return null
    return AccountHold(until, info?.limitReason ?: blocked?.message ?: LIMIT_REACHED)
}

/** The web's `codexAccountRow`: a cap or a credit hold speaks for itself, so only a full window is a line here. */
fun codexAccountHold(account: CodexAccount, usage: UsageInfo, now: Long): AccountHold? {
    if (account.status == "disabled" || account.signedOut || account.caps.state?.blocked != null) return null
    val credit = account.creditHold
    if (credit != null && !credit.cleared && (millis(credit.until)?.let { it > now } != false)) return null
    val until = listOf(
        Window(usage.fiveHour ?: usage.session?.utilization, usage.session?.resetsAt, 95),
        Window(usage.sevenDay ?: usage.weekly?.utilization, usage.weekly?.resetsAt),
    ).fullUntil(now) ?: return null
    return AccountHold(until, LIMIT_REACHED)
}

/** The web's `antigravityAccountRow`: held only when both model groups are, and no cap says so already. */
fun antigravityAccountHold(account: AntigravityAccount, usage: UsageInfo, now: Long): AccountHold? {
    if (account.status == "disabled" || account.authFailed) return null
    if (account.groupCaps.values.any { it.state?.blocked != null }) return null
    val gemini = mutableListOf(window(usage.session, 95), window(usage.weekly))
    val others = mutableListOf<Window>()
    usage.weeklyScoped.forEach {
        val group = it.group ?: it.label.orEmpty().substringBefore(" · ")
        (if (group.contains("gemini", ignoreCase = true)) gemini else others) += window(it)
    }
    if (gemini.none { it.full(now) } || others.none { it.full(now) }) return null
    val until = (gemini + others).fullUntil(now) ?: return null
    return AccountHold(until, "every model group is at its limit")
}

private val HOLD_TIME = DateTimeFormatter.ofPattern("EEE d MMM HH:mm", Locale.UK)

fun accountHoldText(hold: AccountHold, zone: ZoneId = ZoneId.systemDefault()): String {
    val until = HOLD_TIME.format(Instant.ofEpochMilli(hold.untilMillis).atZone(zone))
    return "On hold until $until: ${hold.reason}. Chats skip this account until then."
}

fun accountPrioritySummary(priority: Int): String = when {
    priority == 0 -> "Priority 0 (default order)"
    else -> "Priority $priority \u00b7 used ${if (priority > 0) "first" else "last"}"
}

/** "" when [raw] is a priority the server takes. */
fun accountPriorityInputError(raw: String): String {
    val valid = Regex("-?\\d+").matches(raw) && raw.toIntOrNull() in -100..100
    return if (valid) "" else "Enter a whole number from -100 to 100"
}
