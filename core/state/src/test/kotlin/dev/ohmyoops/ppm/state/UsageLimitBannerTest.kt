package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.UsageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** `usage-limit-banner.test.ts`: which window warns, dismissals per reset period, the account with room. */
class UsageLimitBannerTest {
    private val five = UsageLimitBanner.Window(UsageLimitBanner.Key.FIVE_HOUR, 80, "2026-12-16T10:00:00Z")
    private val week = UsageLimitBanner.Window(UsageLimitBanner.Key.WEEK, 80, "2026-12-20T10:00:00Z")
    private val keyOf = { k: UsageLimitBanner.Key -> UsageLimitBanner.dismissKey("claude", "a1", k) }

    @Test
    fun `nothing under the threshold, the fullest window first, the week on a tie`() {
        assertNull(UsageLimitBanner.bannerWindow(listOf(five.copy(pct = 74), week.copy(pct = 10)), emptyMap(), keyOf))
        assertEquals(week, UsageLimitBanner.bannerWindow(listOf(five, week), emptyMap(), keyOf))
        assertEquals(five.copy(pct = 90), UsageLimitBanner.bannerWindow(listOf(five.copy(pct = 90), week), emptyMap(), keyOf))
        assertEquals(five.copy(pct = 75), UsageLimitBanner.bannerWindow(listOf(five.copy(pct = 75)), emptyMap(), keyOf))
    }

    @Test
    fun `a dismissal holds for its window's period only`() {
        val dismissed = mapOf(keyOf(UsageLimitBanner.Key.WEEK) to week.resetsAt!!)
        assertEquals(five, UsageLimitBanner.bannerWindow(listOf(five, week), dismissed, keyOf))
        // The window reset: a new period, so it warns again.
        val next = week.copy(resetsAt = "2026-12-27T10:00:00Z")
        assertEquals(next, UsageLimitBanner.bannerWindow(listOf(next), dismissed, keyOf))
        assertEquals("unknown", UsageLimitBanner.periodOf(week.copy(resetsAt = null)))
        assertEquals("claude:a1:week", keyOf(UsageLimitBanner.Key.WEEK))
        assertEquals("claude:default:five_hour", UsageLimitBanner.dismissKey("", null, UsageLimitBanner.Key.FIVE_HOUR))
    }

    @Test
    fun `adding a dismissal drops periods already over`() {
        val now = Instant.parse("2026-12-18T00:00:00Z").toEpochMilli()
        val before = mapOf("claude:a1:five_hour" to "2026-12-16T10:00:00Z", "codex:b:week" to "unknown", "claude:a2:week" to "2026-12-20T10:00:00Z")
        assertEquals(
            mapOf("codex:b:week" to "unknown", "claude:a2:week" to "2026-12-20T10:00:00Z", "claude:a1:week" to "2026-12-20T10:00:00Z"),
            UsageLimitBanner.withDismissal(before, "claude:a1:week", "2026-12-20T10:00:00Z", now),
        )
    }

    @Test
    fun `the text says how much was used, or that the limit was hit`() {
        val now = Instant.parse("2026-12-16T09:00:00Z").toEpochMilli()
        val (used, resets) = UsageLimitBanner.text(week.copy(pct = 76, resetsAt = null), now)
        assertEquals("You've used 76% of your weekly limit", used)
        assertNull(resets)
        assertEquals("You've hit your 5-hour limit", UsageLimitBanner.text(five.copy(pct = 100), now).first)
        assertTrue(UsageLimitBanner.text(five, now).second!!.startsWith("resets "))
    }

    @Test
    fun `windows are read only while the figures are this account's`() {
        val info = UsageInfo(fiveHour = 0.8, sevenDay = 0.5, activeAccountId = "a1")
        val shown = UsageLimitBanner.windows(resolveFooterUsage("claude", info, pickedAccountId = "a1"))
        assertEquals(listOf(UsageLimitBanner.Key.FIVE_HOUR, UsageLimitBanner.Key.WEEK), shown.map { it.key })
        assertEquals(80, shown.first().pct)
        assertEquals(emptyList<UsageLimitBanner.Window>(), UsageLimitBanner.windows(resolveFooterUsage("claude", info, pickedAccountId = "a2")))
    }

    @Test
    fun `the account with room is another usable one under the threshold, most room first`() {
        val accounts = listOf(
            SwitchAccount("a1", "Me", fiveHourPct = 90, weekPct = 50),
            SwitchAccount("a2", "Full", fiveHourPct = 80, weekPct = 10),
            SwitchAccount("a3", "Half", fiveHourPct = 50, weekPct = 40),
            SwitchAccount("a4", "Fresh", fiveHourPct = 5, weekPct = 1, refusal = "Disabled"),
            SwitchAccount("a5", "Roomy", fiveHourPct = 20, weekPct = 30),
            SwitchAccount("a6", "Unknown"),
        )
        assertEquals("a5", UsageLimitBanner.accountWithRoom(accounts, "a1")?.id)
        assertNull(UsageLimitBanner.accountWithRoom(accounts.take(2), "a1"))
        assertNull(UsageLimitBanner.accountWithRoom(listOf(SwitchAccount("x", "Out", fiveHourPct = 1, signedOut = true)), "a1"))
    }
}
