package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AccountInfo
import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.AccountUsageEntry
import dev.ohmyoops.ppm.protocol.ContributingCause
import dev.ohmyoops.ppm.protocol.ContributingMcp
import dev.ohmyoops.ppm.protocol.ContributingRange
import dev.ohmyoops.ppm.protocol.LimitBucket
import dev.ohmyoops.ppm.protocol.UsageContributing
import dev.ohmyoops.ppm.protocol.UsageInfo
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for ppm/198:
 * 1. Phone Claude account card per-model weekly limits (`claudeCardView.scopedBuckets`).
 * 2. Chat footer usage chip/ring per-model limits (`resolveFooterUsage.scoped`).
 * 3. "Account and usage" dialog presentation model (`AccountUsageView` + contributing rows).
 */
class ScopedUsageAndAccountDialogTest {
    private val now = Instant.parse("2026-12-17T05:00:00Z").toEpochMilli()

    private fun bucket(
        utilization: Double,
        resetsAt: String = "2026-12-20T12:00:00Z",
        windowHours: Double = 168.0,
        label: String? = null,
        group: String? = null,
    ) = LimitBucket(
        utilization = utilization,
        resetsAt = resetsAt,
        resetsInMinutes = null,
        resetsInHours = null,
        windowHours = windowHours,
        label = label,
        group = group,
    )

    @Test
    fun `claudeCardView builds scoped buckets for Opus, Sonnet, and weeklyScoped with reset times and stale handling`() {
        val usage = AccountUsage(
            lastFetchedAt = Instant.ofEpochMilli(now - 60_000).toString(),
            session = bucket(0.47, "2026-12-17T08:12:00Z", windowHours = 5.0),
            weekly = bucket(0.52, "2026-12-20T12:00:00Z"),
            weeklyOpus = bucket(0.30, "2026-12-20T12:00:00Z"),
            weeklySonnet = bucket(0.10, "2026-12-20T12:00:00Z"),
            weeklyScoped = listOf(
                bucket(0.25, "2026-12-19T13:00:00Z", label = "Fable"),
                bucket(0.15, "2026-12-19T13:00:00Z", label = "Claude · Weekly"),
            ),
        )
        val view = claudeCardView(null, usage, now)
        assertEquals(
            listOf(
                ClaudeScopedBucketView("Weekly (Opus)", 30, "3d 7h"),
                ClaudeScopedBucketView("Weekly (Sonnet)", 10, "3d 7h"),
                ClaudeScopedBucketView("Weekly (Fable)", 25, "2d 8h"),
                ClaudeScopedBucketView("Claude · Weekly", 15, "2d 8h"),
            ),
            view.scopedBuckets,
        )

        // In a stale reading, a scoped window whose reset has passed reads null ("—") with no reset hint.
        val staleUsage = AccountUsage(
            lastFetchedAt = Instant.ofEpochMilli(now - STALE_CLAUDE_USAGE_MS - 60_000).toString(),
            session = bucket(0.20, "2026-12-17T08:00:00Z", windowHours = 5.0),
            weekly = bucket(0.40, "2026-12-20T12:00:00Z"),
            weeklyScoped = listOf(bucket(0.95, "2026-12-16T00:00:00Z", label = "Fable")),
        )
        val staleView = claudeCardView(null, staleUsage, now)
        assertEquals(listOf(ClaudeScopedBucketView("Weekly (Fable)", null, null)), staleView.scopedBuckets)
    }

    @Test
    fun `resolveFooterUsage includes Claude scoped limits, falls back via switcher, and excludes Antigravity`() {
        val claudeUsage = UsageInfo(
            activeAccountId = "a1",
            activeAccountLabel = "Victor",
            fiveHour = 0.47,
            sevenDay = 0.52,
            session = bucket(0.47, "2026-12-17T08:12:00Z", windowHours = 5.0),
            weekly = bucket(0.52, "2026-12-19T13:00:00Z"),
            weeklyScoped = listOf(bucket(0.25, "2026-12-19T13:00:00Z", label = "Fable")),
        )
        val summary = resolveFooterUsage("claude", claudeUsage, now = now)
        assertEquals(listOf(ScopedFooterWindow("Fable", 25, "2026-12-19T13:00:00Z")), summary.scoped)
        assertTrue(summary.ringTitle.contains("Fable 25% (resets in 2d 8h)"))

        // Even if only a scoped bucket exists, hasUsage is true.
        val scopedOnly = resolveFooterUsage(
            "claude",
            UsageInfo(activeAccountId = "a1", weeklyScoped = listOf(bucket(0.18, "2026-12-19T13:00:00Z", label = "Fable"))),
            now = now,
        )
        assertTrue(scopedOnly.hasUsage)
        assertEquals(listOf(ScopedFooterWindow("Fable", 18, "2026-12-19T13:00:00Z")), scopedOnly.scoped)

        // When pickedAccountId disagrees with usageInfo, scoped windows come from switcherAccounts (never leaking).
        val switchedAccount = claudeSwitchAccount(
            entry = AccountUsageEntry(
                accountId = "a2",
                accountLabel = "Team",
                accountStatus = "active",
                isOAuth = true,
                usage = AccountUsage(
                    session = bucket(0.10, "2026-12-17T08:00:00Z", windowHours = 5.0),
                    weeklyScoped = listOf(bucket(0.60, "2026-12-19T13:00:00Z", label = "Fable")),
                ),
            ),
            now = now,
        )
        val switched = resolveFooterUsage(
            providerId = "claude",
            usageInfo = claudeUsage,
            pickedAccountId = "a2",
            switcherAccounts = listOf(switchedAccount),
            now = now,
        )
        assertEquals(listOf(ScopedFooterWindow("Fable", 60, "2026-12-19T13:00:00Z")), switched.scoped)

        // Antigravity keeps scoped empty because its weeklyScoped are quota groups handled by antigravityRingBuckets.
        val agy = resolveFooterUsage(
            providerId = "antigravity",
            usageInfo = UsageInfo(
                session = bucket(0.1, "2026-12-17T08:00:00Z", windowHours = 5.0),
                weeklyScoped = listOf(bucket(0.6, "2026-12-17T08:00:00Z", windowHours = 5.0, label = "Claude · 5-Hour", group = "Claude and GPT models")),
            ),
            now = now,
            model = "claude-sonnet-4-6",
        )
        assertEquals(emptyList<ScopedFooterWindow>(), agy.scoped)
    }

    @Test
    fun `AccountUsageView builds limit rows, reset lines, plan lines, manage links and contributing rows`() {
        val zone = ZoneId.of("UTC")
        val baseNow = ZonedDateTime.of(2026, 12, 16, 4, 6, 0, 0, zone).toInstant().toEpochMilli()
        val sameDayReset = "2026-12-16T05:59:00Z"
        val nextDayReset = "2026-12-17T11:59:00Z"
        val passedReset = "2026-12-16T04:00:00Z"

        val buckets = resolveAccountUsageBuckets(
            usageInfo = UsageInfo(
                activeAccountId = "a1",
                fiveHour = 0.47,
                sevenDay = 0.52,
                session = bucket(0.47, sameDayReset, windowHours = 5.0),
                weekly = bucket(0.52, nextDayReset),
                weeklyScoped = listOf(bucket(0.25, nextDayReset, label = "Fable")),
            ),
            usageMatches = true,
        )
        val rows = limitRows(buckets, baseNow)
        assertEquals(listOf("five_hour", "week", "scoped:Fable"), rows.map { it.key })
        assertEquals(listOf("5-hour limit", "Weekly limit", "Fable limit"), rows.map { it.title })
        assertEquals(listOf(47, 52, 25), rows.map { it.pct })

        assertEquals("Resets at 5:59 AM · in 1h 53m", accountUsageResetLine(sameDayReset, baseNow, zone))
        assertEquals("Resets Thu, Dec 17 at 11:59 AM · in 1d 7h", accountUsageResetLine(nextDayReset, baseNow, zone))
        assertEquals("Resets now", accountUsageResetLine(passedReset, baseNow, zone))
        assertNull(accountUsageResetLine(null, baseNow, zone))

        assertEquals(
            listOf("five_hour@$passedReset"),
            passedResets(listOf(LimitRow("five_hour", "5-hour limit", 80, passedReset), rows[1]), baseNow),
        )
        assertEquals(113L * 60_000L, msUntilNextReset(rows, baseNow))

        val teamInfo = AccountInfo(
            id = "a1",
            label = "Work",
            email = null,
            status = "active",
            expiresAt = null,
            hasRefreshToken = true,
            reauthRequired = false,
            grantExpiresAt = null,
            profileEmail = "dev@nxsys.io",
            organizationType = "claude_team",
            organizationName = "Nxsys",
        )
        assertEquals("dev@nxsys.io", accountUsageDisplayName(teamInfo, "Work"))
        assertEquals("Claude Team · Nxsys", accountUsagePlanLine("claude", teamInfo, null))
        assertEquals("ChatGPT Plus", accountUsagePlanLine("codex", null, "Plus"))
        assertEquals("https://claude.ai/settings/usage", manageUsageLink("claude")?.href)
        assertEquals("https://chatgpt.com/codex/settings/usage", manageUsageLink("codex")?.href)
        assertNull(manageUsageLink("antigravity"))

        val contributing = UsageContributing(
            range = ContributingRange.DAY,
            turns = 10,
            unknownAccountTurns = 1,
            contextThresholdTokens = 150_000L,
            causes = listOf(
                ContributingCause("idle", 0.146),
                ContributingCause("context", 0.42),
                ContributingCause("other", 0.50),
                ContributingCause("context", 0.004), // rounds to 0%, filtered out
            ),
            mcp = listOf(
                ContributingMcp("slack-relia-mcp", 0.21),
                ContributingMcp("tiny-mcp", 0.002),
            ),
        )
        val causes = contributingCauseRows(contributing)
        assertEquals(listOf("context", "idle"), causes.map { it.key })
        assertEquals(listOf(42, 15), causes.map { it.pct })
        assertEquals("Turns run with 150k+ tokens in context", causes[0].detail)
        assertEquals("run /context", causes[0].hint)
        assertEquals("run /compact", causes[1].hint)
        assertEquals(listOf(ContributingMcpRow("slack-relia-mcp", 21)), contributingMcpRows(contributing))
        assertEquals("Last 24h · shares overlap", contributingRangeNote(ContributingRange.DAY))
        assertEquals("Last 7 days · shares overlap", contributingRangeNote(ContributingRange.WEEK))
    }

    @Test
    fun `resolveAccountUsageBuckets with usageMatches false reads claudeEntry instead of another account's usageInfo`() {
        val otherAccountUsage = UsageInfo(
            activeAccountId = "other",
            fiveHour = 0.99,
            sevenDay = 0.98,
            session = bucket(0.99, "2026-12-17T06:00:00Z", windowHours = 5.0),
            weekly = bucket(0.98, "2026-12-18T00:00:00Z"),
            weeklyScoped = listOf(bucket(0.97, "2026-12-18T00:00:00Z", label = "OtherModel")),
        )
        val pickedEntry = AccountUsageEntry(
            accountId = "picked",
            accountLabel = "Picked",
            accountStatus = "active",
            isOAuth = true,
            usage = AccountUsage(
                session = bucket(0.12, "2026-12-17T09:00:00Z", windowHours = 5.0),
                weekly = bucket(0.34, "2026-12-20T12:00:00Z"),
                weeklyScoped = listOf(bucket(0.20, "2026-12-20T12:00:00Z", label = "Fable")),
            ),
        )
        val rows = limitRows(
            resolveAccountUsageBuckets(
                usageInfo = otherAccountUsage,
                usageMatches = false,
                claudeEntry = pickedEntry,
                listed = SwitchAccount(id = "picked", label = "Picked", fiveHourPct = 55, weekPct = 66),
            ),
            now = now,
        )
        assertEquals(listOf("five_hour", "week", "scoped:Fable"), rows.map { it.key })
        assertEquals(listOf(12, 34, 20), rows.map { it.pct })
        assertEquals("2026-12-17T09:00:00Z", rows[0].resetsAt)
    }

    @Test
    fun `resolveAccountUsageBuckets with usageMatches false and only listed falls back to listed without borrowing usageInfo`() {
        val otherAccountUsage = UsageInfo(
            activeAccountId = "other",
            fiveHour = 0.99,
            sevenDay = 0.98,
            session = bucket(0.99, "2026-12-17T06:00:00Z", windowHours = 5.0),
            weekly = bucket(0.98, "2026-12-18T00:00:00Z"),
            weeklyScoped = listOf(bucket(0.97, "2026-12-18T00:00:00Z", label = "OtherModel")),
        )
        val listed = SwitchAccount(
            id = "picked",
            label = "Picked",
            fiveHourPct = 15,
            weekPct = 40,
            fiveHourResetsAt = "2026-12-17T10:00:00Z",
            weekResetsAt = "2026-12-21T00:00:00Z",
            scoped = listOf(ScopedFooterWindow("Fable", 25, "2026-12-21T00:00:00Z")),
        )
        val rows = limitRows(
            resolveAccountUsageBuckets(
                usageInfo = otherAccountUsage,
                usageMatches = false,
                claudeEntry = null,
                listed = listed,
            ),
            now = now,
        )
        assertEquals(listOf("five_hour", "week", "scoped:Fable"), rows.map { it.key })
        assertEquals(listOf(15, 40, 25), rows.map { it.pct })
        assertEquals("2026-12-17T10:00:00Z", rows[0].resetsAt)
        assertEquals("2026-12-21T00:00:00Z", rows[2].resetsAt)
    }
}
