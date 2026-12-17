package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AccountInfo
import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.LimitBucket

/**
 * What an account card must not hide about a Claude account whose token stopped being renewed (ppm/125). The server kept
 * answering "active" with the numbers it read last, so a login Anthropic had turned down looked like a healthy account
 * that happened to be at its limit.
 */

/** PPM reads every account's usage every 5 minutes: a reading six sweeps old means nothing has answered for it. */
const val STALE_CLAUDE_USAGE_MS = 30 * 60_000L

/** An access token lasts an hour and the server renews it ahead of time; one still lapsed after this long is not being renewed. */
const val UNRENEWED_TOKEN_MS = 15 * 60_000L

/** True when the usage was read more than [STALE_CLAUDE_USAGE_MS] ago. No reading time, or one that does not parse, is not stale. */
fun isClaudeUsageStale(lastFetchedAt: String?, now: Long): Boolean {
    val at = isoMillis(lastFetchedAt) ?: return false
    return now - at > STALE_CLAUDE_USAGE_MS
}

/**
 * A window whose reset moment has passed has restarted: 0 %, with no countdown to a moment that is gone. A window with
 * no moment, or one still ahead, is as it was read.
 */
fun currentUsageBucket(bucket: LimitBucket, now: Long): LimitBucket {
    val resetAt = isoMillis(bucket.resetsAt) ?: return bucket
    if (resetAt > now) return bucket
    return bucket.copy(utilization = 0.0, resetsAt = "", resetsInMinutes = null, resetsInHours = null)
}

/** True when the window's reset moment is known and has passed: what was read for it describes a window that is over. */
fun isWindowOver(bucket: LimitBucket, now: Long): Boolean {
    val resetAt = isoMillis(bucket.resetsAt) ?: return false
    return resetAt <= now
}

/**
 * The percent a window shows. A window that is over reads 0 % when the reading is recent (the server just has not read
 * the new window yet) but null, drawn as "—", when the reading is [stale]: after hours without an answer nothing says
 * the new window is empty, and 0 % would read as a fact.
 */
fun claudeBucketPercent(bucket: LimitBucket, now: Long, stale: Boolean): Int? =
    if (stale && isWindowOver(bucket, now)) null else usagePercent(currentUsageBucket(bucket, now).utilization)

/** [usage] with every window brought up to [now] (see [currentUsageBucket]). */
fun currentClaudeUsage(usage: AccountUsage, now: Long): AccountUsage = usage.copy(
    session = usage.session?.let { currentUsageBucket(it, now) },
    weekly = usage.weekly?.let { currentUsageBucket(it, now) },
    weeklyOpus = usage.weeklyOpus?.let { currentUsageBucket(it, now) },
    weeklySonnet = usage.weeklySonnet?.let { currentUsageBucket(it, now) },
    weeklyScoped = usage.weeklyScoped.map { currentUsageBucket(it, now) },
)

/** A line a card shows about the account's login; [needsSignIn] when only signing in again can fix it. */
data class AccountTokenNote(val text: String, val needsSignIn: Boolean)

/**
 * The note for a Claude account's login, or null when it is fine. A rejected refresh token, or a lapsed token with
 * nothing to renew it, needs a new sign-in. A lapsed token that has a refresh token is only a note once it has stayed
 * lapsed past [UNRENEWED_TOKEN_MS]: before that the server is about to renew it.
 */
fun claudeTokenNote(info: AccountInfo?, now: Long): AccountTokenNote? {
    info ?: return null
    if (info.reauthRequired) return AccountTokenNote("Sign in again — Anthropic rejected this account's login", true)
    // `!info.expiresAt`: zero counts as none, so an API key never lapses.
    val expiresAt = info.expiresAt?.takeIf { it != 0L } ?: return null
    val lapsedFor = now - expiresAt * 1000
    if (lapsedFor <= 0) return null
    if (!info.hasRefreshToken) return AccountTokenNote("Token expired — sign in again", true)
    if (lapsedFor > UNRENEWED_TOKEN_MS) return AccountTokenNote("Can't renew the token — the numbers below may be out of date", false)
    return null
}

/** One per-model weekly limit row on the phone's Claude account card (e.g. Opus, Sonnet, Fable). */
data class ClaudeScopedBucketView(
    val label: String,
    /** Null (drawn "—") when the window is over in a stale reading. */
    val percent: Int?,
    val reset: String?,
)

/** What the phone's Claude card draws, decided once so a test can read it. */
data class ClaudeCardView(
    /** Null (drawn "—") for a window that is over in a [stale] reading; 0 for a window the usage does not have. */
    val sessionPercent: Int?,
    val weeklyPercent: Int?,
    val sessionReset: String?,
    val weeklyReset: String?,
    /** The numbers are older than [STALE_CLAUDE_USAGE_MS]: drawn dimmed, with [updatedAgo] beside them. */
    val stale: Boolean,
    /** "18h 29m ago" for a stale reading, else null. */
    val updatedAgo: String?,
    val tokenNote: AccountTokenNote?,
    /** Per-model weekly limits (`weeklyOpus`, `weeklySonnet`, `weeklyScoped`) in web/tablet card order. */
    val scopedBuckets: List<ClaudeScopedBucketView> = emptyList(),
)

fun claudeCardView(info: AccountInfo?, usage: AccountUsage, now: Long): ClaudeCardView {
    val current = currentClaudeUsage(usage, now)
    val stale = isClaudeUsageStale(usage.lastFetchedAt, now)
    val scoped = buildList {
        usage.weeklyOpus?.let { raw ->
            add(
                ClaudeScopedBucketView(
                    label = "Weekly (Opus)",
                    percent = claudeBucketPercent(raw, now, stale),
                    reset = formatResetTime(current.weeklyOpus, now),
                ),
            )
        }
        usage.weeklySonnet?.let { raw ->
            add(
                ClaudeScopedBucketView(
                    label = "Weekly (Sonnet)",
                    percent = claudeBucketPercent(raw, now, stale),
                    reset = formatResetTime(current.weeklySonnet, now),
                ),
            )
        }
        usage.weeklyScoped.forEachIndexed { index, raw ->
            val name = raw.label?.trim()?.takeIf { it.isNotEmpty() } ?: return@forEachIndexed
            add(
                ClaudeScopedBucketView(
                    label = scopedBucketLabel(name),
                    percent = claudeBucketPercent(raw, now, stale),
                    reset = formatResetTime(current.weeklyScoped.getOrNull(index), now),
                ),
            )
        }
    }
    return ClaudeCardView(
        // `?.let { … } ?: 0` would turn the null of an over window into 0 too.
        sessionPercent = if (usage.session == null) 0 else claudeBucketPercent(usage.session!!, now, stale),
        weeklyPercent = if (usage.weekly == null) 0 else claudeBucketPercent(usage.weekly!!, now, stale),
        sessionReset = formatResetTime(current.session, now),
        weeklyReset = formatResetTime(current.weekly, now),
        stale = stale,
        updatedAgo = if (stale) formatLastUpdated(isoMillis(usage.lastFetchedAt), now) else null,
        tokenNote = claudeTokenNote(info, now),
        scopedBuckets = scoped,
    )
}
