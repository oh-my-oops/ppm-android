package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AccountInfo
import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.LimitBucket
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * ppm/125: a Claude account whose token the server stopped renewing showed as "active" with the numbers read last
 * (vincent-claude on 12/12/2026: 100 % and 60 % read 18 hours earlier, its access token lapsed since 00:09).
 */
class ClaudeAccountHealthTest {
    private val now = Instant.parse("2026-12-12T09:36:00Z").toEpochMilli()
    private val nowSeconds = now / 1000

    private fun bucket(utilization: Double, resetsAt: String = "", minutes: Long? = null, hours: Double? = null, window: Double = 5.0) =
        LimitBucket(utilization, resetsAt, minutes, hours, window)

    private fun account(expiresAt: Long?, refresh: Boolean = true, reauth: Boolean = false) =
        AccountInfo("a1", "vincent", null, "active", expiresAt, refresh, reauth, null)

    @Test
    fun `a window whose reset has passed has restarted, one still ahead or with no moment is as it was read`() {
        val passed = bucket(1.0, "2026-12-11T18:09:59.629581+00:00", minutes = 182)
        val restarted = currentUsageBucket(passed, now)
        assertEquals(0.0, restarted.utilization, 0.0)
        assertEquals("", restarted.resetsAt)
        assertNull(restarted.resetsInMinutes)
        assertNull(formatResetTime(restarted, now))

        val ahead = bucket(0.6, "2026-12-17T20:00:00Z", hours = 130.4)
        assertEquals(ahead, currentUsageBucket(ahead, now))
        val noMoment = bucket(0.4, "", minutes = 30)
        assertEquals(noMoment, currentUsageBucket(noMoment, now))
        // A moment that is exactly now has passed.
        assertEquals(0.0, currentUsageBucket(bucket(0.9, "2026-12-12T09:36:00Z"), now).utilization, 0.0)
    }

    @Test
    fun `a reset time is counted down from the moment, not from the minutes the server counted when it read`() {
        // The server read this 3 hours ago, when 182 minutes were left; 45 minutes are left now.
        assertEquals("45m", formatResetTime(bucket(0.5, "2026-12-12T10:21:00Z", minutes = 182), now))
        assertEquals("5d 10h 24m", formatResetTime(bucket(0.6, "2026-12-17T20:00:00Z", hours = 130.4, window = 168.0), now))
        // A moment past is now, whatever the countdown said.
        assertEquals("now", formatResetTime(bucket(0.5, "2026-12-12T09:00:00Z", minutes = 182), now))
        // No moment that parses: the countdowns stay what is shown.
        assertEquals("1h 30m", formatResetTime(bucket(0.5, "soon", minutes = 90), now))
        assertEquals("1h 30m", formatResetTime(bucket(0.5, "", hours = 1.5), now))
        assertEquals("now", formatResetTime(bucket(0.5, "soon"), now))
        assertNull(formatResetTime(bucket(0.5), now))
    }

    @Test
    fun `usage is stale after 30 minutes, and a missing or unreadable time is not`() {
        fun readAgo(ms: Long) = Instant.ofEpochMilli(now - ms).toString()
        assertFalse(isClaudeUsageStale(readAgo(STALE_CLAUDE_USAGE_MS), now))
        assertTrue(isClaudeUsageStale(readAgo(STALE_CLAUDE_USAGE_MS + 1_000), now))
        assertFalse(isClaudeUsageStale(readAgo(5 * 60_000L), now))
        assertFalse(isClaudeUsageStale(null, now))
        assertFalse(isClaudeUsageStale("", now))
        assertFalse(isClaudeUsageStale("yesterday", now))
    }

    @Test
    fun `a login Anthropic rejected, or one that lapsed with nothing to renew it, needs a new sign-in`() {
        val past = nowSeconds - 60
        val rejected = claudeTokenNote(account(expiresAt = nowSeconds + 3_600, reauth = true), now)!!
        assertTrue(rejected.needsSignIn)
        assertEquals("Sign in again — Anthropic rejected this account's login", rejected.text)
        // The rejection outranks everything else about the token.
        assertTrue(claudeTokenNote(account(expiresAt = past, reauth = true), now)!!.needsSignIn)

        val dead = claudeTokenNote(account(expiresAt = past, refresh = false), now)!!
        assertTrue(dead.needsSignIn)
        assertEquals("Token expired — sign in again", dead.text)
    }

    @Test
    fun `a lapsed token with a refresh token is a note only once it has stayed lapsed past 15 minutes`() {
        assertNull(claudeTokenNote(account(expiresAt = nowSeconds - 10 * 60), now))
        assertNull(claudeTokenNote(account(expiresAt = nowSeconds - UNRENEWED_TOKEN_MS / 1000), now))
        val stuck = claudeTokenNote(account(expiresAt = nowSeconds - UNRENEWED_TOKEN_MS / 1000 - 1), now)!!
        assertFalse("sign-in is not proven necessary", stuck.needsSignIn)
        assertEquals("Can't renew the token — the numbers below may be out of date", stuck.text)
        // 16.5 hours, as vincent's.
        assertFalse(claudeTokenNote(account(expiresAt = 1_797_008_987L), now)!!.needsSignIn)
    }

    @Test
    fun `a healthy login, an API key and no account info say nothing`() {
        assertNull(claudeTokenNote(account(expiresAt = nowSeconds + 3_600), now))
        assertNull(claudeTokenNote(account(expiresAt = nowSeconds + 3_600, refresh = false), now))
        assertNull(claudeTokenNote(account(expiresAt = null, refresh = false), now))
        assertNull(claudeTokenNote(account(expiresAt = 0, refresh = false), now))
        assertNull(claudeTokenNote(null, now))
    }

    @Test
    fun `vincent's card on 12 December reads as what it is, not as an active account at its limit`() {
        val usage = AccountUsage(
            lastFetchedAt = "2026-12-11T15:08:01Z",
            session = bucket(1.0, "2026-12-11T18:09:59.629581+00:00", minutes = 182),
            weekly = bucket(0.6, "2026-12-17T20:00:00Z", hours = 130.4, window = 168.0),
        )
        val view = claudeCardView(account(expiresAt = 1_797_008_987L), usage, now)

        // The 5-hour window reset at 18:10 the evening before, and nothing has been read since: no number is known.
        assertNull(view.sessionPercent)
        assertNull(view.sessionReset)
        assertEquals(60, view.weeklyPercent)
        assertEquals("5d 10h 24m", view.weeklyReset)
        assertTrue(view.stale)
        assertEquals("18h 27m ago", view.updatedAgo)
        assertEquals(false, view.tokenNote?.needsSignIn)
        assertEquals("Can't renew the token — the numbers below may be out of date", view.tokenNote?.text)
    }

    @Test
    fun `a window that is over reads 0 percent in a recent reading and a dash in a stale one`() {
        val over = bucket(1.0, "2026-12-12T09:00:00Z", minutes = 30)
        assertEquals(0, claudeBucketPercent(over, now, stale = false))
        assertNull(claudeBucketPercent(over, now, stale = true))
        // A window still ahead, or with no moment, keeps its number either way.
        assertEquals(60, claudeBucketPercent(bucket(0.6, "2026-12-17T20:00:00Z"), now, stale = true))
        assertEquals(40, claudeBucketPercent(bucket(0.4, ""), now, stale = true))
        assertTrue(isWindowOver(over, now))
        assertFalse(isWindowOver(bucket(0.4, ""), now))
        assertFalse(isWindowOver(bucket(0.4, "soon"), now))

        // Read 40 minutes ago with the session window over since: the card shows a dash, the weekly number stays.
        val usage = AccountUsage(
            lastFetchedAt = Instant.ofEpochMilli(now - 40 * 60_000).toString(),
            session = over,
            weekly = bucket(0.3, "2026-12-17T20:00:00Z", window = 168.0),
        )
        val view = claudeCardView(null, usage, now)
        assertNull(view.sessionPercent)
        assertEquals(30, view.weeklyPercent)
    }

    @Test
    fun `a card read a minute ago with a good login has nothing to flag`() {
        val usage = AccountUsage(
            lastFetchedAt = Instant.ofEpochMilli(now - 60_000).toString(),
            session = bucket(0.42, "2026-12-12T12:00:00Z", minutes = 144),
            weekly = bucket(0.1, "2026-12-17T20:00:00Z", hours = 130.4, window = 168.0),
        )
        val view = claudeCardView(account(expiresAt = nowSeconds + 3_000), usage, now)

        assertEquals(42, view.sessionPercent)
        assertEquals("2h 24m", view.sessionReset)
        assertFalse(view.stale)
        assertNull(view.updatedAgo)
        assertNull(view.tokenNote)
    }

    @Test
    fun `an account with no usage yet shows zero, no note and no staleness`() {
        val view = claudeCardView(null, AccountUsage(), now)
        assertEquals(0, view.sessionPercent)
        assertEquals(0, view.weeklyPercent)
        assertFalse(view.stale)
        assertNull(view.tokenNote)
    }

    @Test
    fun `every window of the usage is brought up to date, scoped ones included`() {
        val usage = AccountUsage(
            weekly = bucket(0.9, "2026-12-11T00:00:00Z", window = 168.0),
            weeklyOpus = bucket(0.8, "2026-12-11T00:00:00Z", window = 168.0),
            weeklySonnet = bucket(0.7, "2026-12-13T00:00:00Z", window = 168.0),
            weeklyScoped = listOf(bucket(0.6, "2026-12-11T00:00:00Z", window = 168.0)),
        )
        val current = currentClaudeUsage(usage, now)
        assertEquals(0.0, current.weekly!!.utilization, 0.0)
        assertEquals(0.0, current.weeklyOpus!!.utilization, 0.0)
        assertEquals(0.7, current.weeklySonnet!!.utilization, 0.0)
        assertEquals(0.0, current.weeklyScoped.single().utilization, 0.0)
        assertNull(current.session)
    }
}
