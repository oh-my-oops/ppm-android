package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AccountInfo
import dev.ohmyoops.ppm.protocol.AccountUsageEntry
import dev.ohmyoops.ppm.protocol.ContributingRange
import dev.ohmyoops.ppm.protocol.LimitBucket
import dev.ohmyoops.ppm.protocol.UsageContributing
import dev.ohmyoops.ppm.protocol.UsageInfo
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.floor

/**
 * Pure presentation model for the "Account and usage" dialog/sheet (`account-usage-view.ts` and
 * `usage-contributing.ts`, ppm/180): the account and its plan, one row per limit with reset line,
 * manage-usage link, and what has been contributing to the account's quota usage on this machine.
 */

data class LimitRow(
    val key: String,
    /** `"5-hour limit"`, `"Weekly limit"`, `"Fable limit"`. */
    val title: String,
    val pct: Int,
    val resetsAt: String?,
)

/** The buckets one account holds, from whichever source has that account's figures (`AccountBuckets`). */
data class AccountBuckets(
    val session: LimitBucket? = null,
    val weekly: LimitBucket? = null,
    val weeklyOpus: LimitBucket? = null,
    val weeklySonnet: LimitBucket? = null,
    val weeklyScoped: List<LimitBucket> = emptyList(),
    /** Plain 0..1 figures, for a source that carries no bucket (Codex's older answer). */
    val fiveHour: Double? = null,
    val sevenDay: Double? = null,
)

/** One row per window the provider reported, in Claude Code's order; missing windows are left out (`limitRows`). */
fun limitRows(buckets: AccountBuckets, now: Long = System.currentTimeMillis()): List<LimitRow> {
    val rows = mutableListOf<LimitRow>()
    fun add(key: String, title: String, bucket: LimitBucket?, plain: Double? = null) {
        val pct = usagePercentOrNull(bucket?.utilization ?: plain) ?: return
        rows += LimitRow(key = key, title = title, pct = pct, resetsAt = bucketResetsAt(bucket, now))
    }
    add("five_hour", "5-hour limit", buckets.session, buckets.fiveHour)
    add("week", "Weekly limit", buckets.weekly, buckets.sevenDay)
    if (buckets.weeklyOpus != null) add("weekly_opus", "Opus limit", buckets.weeklyOpus)
    if (buckets.weeklySonnet != null) add("weekly_sonnet", "Sonnet limit", buckets.weeklySonnet)
    for (s in buckets.weeklyScoped) {
        val label = s.label?.trim()?.takeIf { it.isNotEmpty() } ?: continue
        add("scoped:$label", "$label limit", s)
    }
    return rows
}

/**
 * Resolves the buckets shown in Account and usage (`chat-footer-tools.tsx` lines 200-207): prefers
 * live `usageInfo` when it belongs to this chat's account, filling missing fields from `claudeEntry`;
 * otherwise reads `claudeEntry` or falls back to `listed` (never borrowing another account's numbers).
 */
fun resolveAccountUsageBuckets(
    usageInfo: UsageInfo?,
    usageMatches: Boolean,
    claudeEntry: AccountUsageEntry? = null,
    listed: SwitchAccount? = null,
): AccountBuckets {
    if (usageMatches && usageInfo != null) {
        val entryUsage = claudeEntry?.usage
        return AccountBuckets(
            session = usageInfo.session ?: entryUsage?.session,
            weekly = usageInfo.weekly ?: entryUsage?.weekly,
            weeklyOpus = usageInfo.weeklyOpus ?: entryUsage?.weeklyOpus,
            weeklySonnet = usageInfo.weeklySonnet ?: entryUsage?.weeklySonnet,
            weeklyScoped = usageInfo.weeklyScoped.ifEmpty { entryUsage?.weeklyScoped.orEmpty() },
            fiveHour = usageInfo.fiveHour,
            sevenDay = usageInfo.sevenDay,
        )
    }
    val entryUsage = claudeEntry?.usage
    if (entryUsage != null) {
        return AccountBuckets(
            session = entryUsage.session,
            weekly = entryUsage.weekly,
            weeklyOpus = entryUsage.weeklyOpus,
            weeklySonnet = entryUsage.weeklySonnet,
            weeklyScoped = entryUsage.weeklyScoped,
        )
    }
    fun asBucket(pct: Int?, resetsAt: String?, windowHours: Double): LimitBucket? =
        pct?.let { LimitBucket(it / 100.0, resetsAt.orEmpty(), null, null, windowHours) }
    return AccountBuckets(
        session = asBucket(listed?.fiveHourPct, listed?.fiveHourResetsAt, 5.0),
        weekly = asBucket(listed?.weekPct, listed?.weekResetsAt, 168.0),
        weeklyScoped = listed?.scoped.orEmpty().map { s ->
            LimitBucket(s.pct / 100.0, s.resetsAt.orEmpty(), null, null, 168.0, label = s.label)
        },
    )
}

private val AccountUsageTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val AccountUsageDateFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US)

/**
 * `"Resets at 5:59 AM · in 1h 53m"` the same day, `"Resets Wed, Dec 16 at 11:59 AM · in 7h 53m"` on
 * another day, `"Resets now"` once passed, or null when no valid reset time was given (`resetLine`).
 */
fun accountUsageResetLine(
    resetsAt: String?,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
): String? {
    val atMs = isoMillis(resetsAt) ?: return null
    val countdown = formatResetCountdown(resetsAt, now)
    if (countdown == "now") return "Resets now"
    val atZoned = Instant.ofEpochMilli(atMs).atZone(zone)
    val nowZoned = Instant.ofEpochMilli(now).atZone(zone)
    val time = atZoned.format(AccountUsageTimeFormatter)
    val sameDay = atZoned.toLocalDate() == nowZoned.toLocalDate()
    val whenPart = if (sameDay) "at $time" else "${atZoned.format(AccountUsageDateFormatter)} at $time"
    return "Resets $whenPart${if (countdown != null) " · $countdown" else ""}"
}

/** Keys (`"five_hour@<resetsAt>"`) of rows whose reset time has passed (`passedResets`). */
fun passedResets(rows: List<LimitRow>, now: Long = System.currentTimeMillis()): List<String> =
    rows.mapNotNull { r ->
        val atMs = isoMillis(r.resetsAt) ?: return@mapNotNull null
        if (atMs <= now) "${r.key}@${r.resetsAt}" else null
    }

/** Milliseconds until the nearest reset still ahead, or null when none is (`msUntilNextReset`). */
fun msUntilNextReset(rows: List<LimitRow>, now: Long = System.currentTimeMillis()): Long? =
    rows.mapNotNull { r -> isoMillis(r.resetsAt)?.let { it - now }?.takeIf { it > 0L } }.minOrNull()

private val CLAUDE_ORG_PLANS: Map<String, String> = mapOf(
    "claude_team" to "Claude Team",
    "claude_enterprise" to "Claude Enterprise",
    "claude_max" to "Claude Max",
    "claude_pro" to "Claude Pro",
)

/**
 * `"Claude Team · Nxsys"`: the plan, and the organization's name where the plan is an organization's
 * (`claudePlanLine` in `account-usage-view.ts`).
 */
fun claudePlanLine(info: AccountInfo?, fallbackPlan: String? = null): String? {
    val type = info?.organizationType.orEmpty()
    val plan = CLAUDE_ORG_PLANS[type]
        ?: when {
            info?.hasClaudeMax == true -> "Claude Max"
            info?.hasClaudePro == true -> "Claude Pro"
            !fallbackPlan.isNullOrBlank() -> "Claude $fallbackPlan"
            else -> null
        }
    val org = info?.organizationName?.trim().orEmpty()
    val isOrgPlan = type == "claude_team" || type == "claude_enterprise"
    if (plan != null && isOrgPlan && org.isNotEmpty()) return "$plan · $org"
    return plan
}

/** Plan line for Claude or Codex in Account and usage. */
fun accountUsagePlanLine(providerId: String?, info: AccountInfo?, fallbackPlan: String?): String? =
    if (providerId == "codex") {
        fallbackPlan?.takeIf { it.isNotBlank() }?.let { "ChatGPT $it" }
    } else {
        claudePlanLine(info, fallbackPlan)
    }

/** Account header line: email when known, else the account label (`accountName` in `chat-footer-tools.tsx`). */
fun accountUsageDisplayName(info: AccountInfo?, fallbackLabel: String?): String =
    info?.email?.takeIf { it.isNotBlank() }
        ?: info?.profileEmail?.takeIf { it.isNotBlank() }
        ?: fallbackLabel?.takeIf { it.isNotBlank() }
        ?: "Default account"

data class ManageUsageLink(val href: String, val label: String)

/** Where each provider lets the person see and manage their usage (`manageUsageLink`). */
fun manageUsageLink(providerId: String?): ManageUsageLink? = when {
    providerId.isNullOrEmpty() || providerId == "claude" ->
        ManageUsageLink("https://claude.ai/settings/usage", "Manage usage on claude.ai")
    providerId == "codex" ->
        ManageUsageLink("https://chatgpt.com/codex/settings/usage", "Manage usage on chatgpt.com")
    else -> null
}

/** Share 0..1 rounded to whole percent (`sharePct` in `usage-contributing.ts`). */
fun sharePct(share: Double): Int = floor(share.coerceIn(0.0, 1.0) * 100.0 + 0.5).toInt()

private fun formatThresholdThousands(tokens: Long): String =
    if (tokens >= 1_000L) "${floor(tokens / 1_000.0 + 0.5).toLong()}k" else tokens.toString()

data class ContributingCauseRow(
    val key: String,
    val pct: Int,
    val title: String,
    val hint: String,
    val detail: String,
)

data class ContributingMcpRow(
    val server: String,
    val pct: Int,
)

/** Causes worth showing (>= 1%), largest share first (`causeRows` in `usage-contributing.ts`). */
fun contributingCauseRows(data: UsageContributing): List<ContributingCauseRow> =
    data.causes.mapNotNull { c ->
        val pct = sharePct(c.share)
        if (pct < 1) return@mapNotNull null
        when (c.key) {
            "context" -> ContributingCauseRow(
                key = c.key,
                pct = pct,
                title = "See what fills your context",
                hint = "run /context",
                detail = "Turns run with ${formatThresholdThousands(data.contextThresholdTokens)}+ tokens in context",
            )
            "idle" -> ContributingCauseRow(
                key = c.key,
                pct = pct,
                title = "Compact before you step away",
                hint = "run /compact",
                detail = "Turns that wrote the whole context again after the chat sat idle past its cache window",
            )
            else -> null
        }
    }.sortedByDescending { it.pct }

/** MCP servers worth a row (>= 1%), preserving server's descending order (`mcpRows` in `usage-contributing.ts`). */
fun contributingMcpRows(data: UsageContributing): List<ContributingMcpRow> =
    data.mcp.mapNotNull { m ->
        val pct = sharePct(m.share)
        if (pct < 1) null else ContributingMcpRow(server = m.server, pct = pct)
    }

/** Subtitle beside the Day/Week switcher (`rangeNote` in `usage-contributing.ts`). */
fun contributingRangeNote(range: ContributingRange): String =
    if (range == ContributingRange.DAY) "Last 24h · shares overlap" else "Last 7 days · shares overlap"
