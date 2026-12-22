package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.CapState
import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.protocol.LimitBucket
import dev.ohmyoops.ppm.protocol.UsageCaps
import dev.ohmyoops.ppm.protocol.UsageInfo

/**
 * One usage bar of an account card, the same for Claude, Codex and Antigravity (`UsageRow` of the
 * web's `account-card.tsx`): the window's name, its figure, and when it resets. [pct] null is drawn
 * "—": a window not read, or one that is over in a reading nothing has renewed (ppm/125).
 *
 * A row exists only for a window the account reports: a plan with no 5-hour window has no 5-hour
 * row, and a window at 0 % is a row of its own, never an absent one.
 */
data class CardUsageRow(val label: String, val pct: Int?, val reset: String?)

private fun row(label: String, bucket: LimitBucket, now: Long, unknown: Boolean = false) =
    CardUsageRow(label, if (unknown) null else usagePercent(bucket.utilization), formatResetTime(bucket, now))

/** A Claude account's windows (`AccountCard`'s own rows): 5-hour, weekly, per-model weeklies, then the scoped ones, Fable included. */
fun claudeUsageRows(raw: AccountUsage, now: Long): List<CardUsageRow> {
    // `usage` has its over windows already reset to 0; the raw reading still knows which were over.
    val usage = currentClaudeUsage(raw, now)
    val readLongAgo = isClaudeUsageStale(usage.lastFetchedAt, now)
    fun unknown(bucket: LimitBucket?) = readLongAgo && bucket != null && isWindowOver(bucket, now)
    return buildList {
        usage.session?.let { add(row("5-Hour Session", it, now, unknown(raw.session))) }
        usage.weekly?.let { add(row("Weekly", it, now, unknown(raw.weekly))) }
        usage.weeklyOpus?.let { add(row("Weekly (Opus)", it, now, unknown(raw.weeklyOpus))) }
        usage.weeklySonnet?.let { add(row("Weekly (Sonnet)", it, now, unknown(raw.weeklySonnet))) }
        usage.weeklyScoped.forEachIndexed { i, scoped ->
            add(row(scopedBucketLabel(scoped.label), scoped, now, unknown(raw.weeklyScoped.getOrNull(i))))
        }
    }
}

/**
 * A Codex account's windows (`codex-usage-rows.tsx`): the ones the plan reports. A read that
 * returned nothing at all still shows both, with dashes, so the card does not lose its height.
 */
fun codexUsageRows(usage: UsageInfo, now: Long): List<CardUsageRow> {
    if (usage.session == null && usage.weekly == null) {
        return listOf(CardUsageRow("5-Hour Session", null, null), CardUsageRow("Weekly", null, null))
    }
    return buildList {
        usage.session?.let { add(row("5-Hour Session", it, now)) }
        usage.weekly?.let { add(row("Weekly", it, now)) }
    }
}

/** An Antigravity account's windows, in the order the Antigravity app lays them out (`antigravity-bucket-rows.tsx`). */
fun antigravityUsageRows(usage: UsageInfo, now: Long): List<CardUsageRow> =
    antigravityBucketRows(usage, showUnread = true).map { (label, bucket) ->
        if (bucket == null) CardUsageRow(label, null, null) else row(label, bucket, now)
    }

/**
 * What a card says about the caps of one account (or of one Antigravity model group, [name]):
 * the chip beside the name, why it is held back, caps the server cannot check, what today spent,
 * and the caps themselves. Read only; the server's `capState` is the only judge.
 */
data class CapsView(
    val name: String?,
    val chip: String?,
    /** The chip is the amber "Cap not checked", not the red "Cap reached". */
    val chipWarning: Boolean,
    val heldBack: String?,
    val unchecked: List<String>,
    val today: String?,
    /** "5-hour 95% · Weekly 95%", null when nothing is capped. */
    val summary: String?,
    /** What the Edit caps form needs (ppm/236): the windows this account has, its caps as the record carries them, and its Antigravity model group (`gemini`, `claudeGpt`; null for Claude and Codex). */
    val windows: List<CapWindow> = emptyList(),
    val caps: UsageCaps? = null,
    val group: String? = null,
) {
    /** Nothing to say: the row is left out unless it carries the Edit button. */
    val isEmpty: Boolean
        get() = chip == null && heldBack == null && unchecked.isEmpty() && today == null && summary == null
}

fun capsView(
    name: String?,
    caps: UsageCaps?,
    state: CapState?,
    windows: List<CapWindow>,
    now: Long = System.currentTimeMillis(),
    group: String? = null,
): CapsView {
    val block = state?.blocked ?: state?.fableBlocked
    return CapsView(
        name = name,
        chip = capChipLabel(state),
        chipWarning = block == null,
        heldBack = block?.let { capHeldBackText(it, fableOnly = state?.blocked == null, now = now) },
        unchecked = capUncheckedLines(state),
        today = capTodayText(state),
        summary = capSummary(caps, windows),
        windows = windows,
        caps = caps,
        group = group,
    )
}
