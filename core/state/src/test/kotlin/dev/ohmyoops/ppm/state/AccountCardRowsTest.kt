package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.CapBlock
import dev.ohmyoops.ppm.protocol.CapState
import dev.ohmyoops.ppm.protocol.CapUnchecked
import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.protocol.DailyGuard
import dev.ohmyoops.ppm.protocol.DailyGuardGroup
import dev.ohmyoops.ppm.protocol.LimitBucket
import dev.ohmyoops.ppm.protocol.UsageCaps
import dev.ohmyoops.ppm.protocol.UsageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

/** What the one account card says, from the server's readings: rows only for windows reported, caps and the Daily guard. */
class AccountCardRowsTest {
    private val now = Instant.parse("2026-12-21T10:00:00Z").toEpochMilli()
    private val resets = "2026-12-21T12:00:00Z"

    private fun bucket(utilization: Double, window: Double = 5.0, label: String? = null) =
        LimitBucket(utilization, resets, null, null, window, label)

    @Test
    fun `a Codex plan with a five hour window at 0 percent still shows that row`() {
        // Plus: `session` is there with 0, which is a real 0 %, not a missing window.
        val rows = codexUsageRows(UsageInfo(session = bucket(0.0), weekly = bucket(0.4, 168.0)), now)
        assertEquals(listOf("5-Hour Session", "Weekly"), rows.map { it.label })
        assertEquals(0, rows[0].pct)
        assertEquals("2h", rows[0].reset)
    }

    @Test
    fun `a weekly only plan has no five hour row, and a read of nothing keeps both rows as dashes`() {
        assertEquals(listOf("Weekly"), codexUsageRows(UsageInfo(weekly = bucket(0.4, 168.0)), now).map { it.label })
        val unread = codexUsageRows(UsageInfo(), now)
        assertEquals(listOf("5-Hour Session" to null, "Weekly" to null), unread.map { it.label to it.pct })
    }

    @Test
    fun `a Claude account draws only the windows it reports, Fable among the scoped ones`() {
        val usage = AccountUsage(weekly = bucket(0.5, 168.0), weeklyScoped = listOf(bucket(0.1, 168.0, "Fable")))
        assertEquals(listOf("Weekly", "Weekly (Fable)"), claudeUsageRows(usage, now).map { it.label })
        assertTrue(claudeUsageRows(AccountUsage(), now).isEmpty())
    }

    @Test
    fun `an Antigravity account lists each group's windows, and a read of nothing is two dashes`() {
        val usage = UsageInfo(
            session = bucket(0.2),
            weekly = bucket(0.3, 168.0),
            weeklyScoped = listOf(bucket(0.7, 168.0, "Claude and GPT models · Weekly")),
        )
        assertEquals(
            listOf("Gemini · Weekly", "Gemini · 5-Hour", "Claude and GPT models · Weekly"),
            antigravityUsageRows(usage, now).map { it.label },
        )
        assertEquals(listOf("Gemini · Weekly" to null, "Gemini · 5-Hour" to null), antigravityUsageRows(UsageInfo(), now).map { it.label to it.pct })
    }

    private fun guard(enabled: Boolean, used: Double, cap: Double = 0.6, day: Int = 3) =
        DailyGuard(enabled, day, cap, used, used >= cap, "m")

    @Test
    fun `the guard block says paused in red only when it is on and at its cap`() {
        assertEquals(
            listOf(GuardLine("70% used / 60% daily cap. New turns paused.", true)),
            dailyGuardLines(guard(enabled = true, used = 0.7)),
        )
        assertEquals(listOf(GuardLine("Weekday 3/5, 60% daily cap", false)), dailyGuardLines(guard(enabled = true, used = 0.3)))
        // Over the cap with the switch off: the account is free, so the block is not red.
        assertEquals(listOf(GuardLine("Weekday 3/5, 60% daily cap", false)), dailyGuardLines(guard(enabled = false, used = 0.7)))
    }

    @Test
    fun `an Antigravity guard has a line per group and one held group paints the block`() {
        val g = guard(enabled = true, used = 0.3).copy(
            groups = listOf(
                DailyGuardGroup("Gemini", guard(true, 0.3)),
                DailyGuardGroup("Claude and GPT", guard(true, 0.7)),
            ),
        )
        assertEquals(
            listOf(
                GuardLine("Gemini: weekday 3/5, 60% daily cap, 30% used", false),
                GuardLine("Claude and GPT: 70% used / 60% daily cap. Paused.", true),
            ),
            dailyGuardLines(g),
        )
        assertTrue(g.held)
    }

    private fun block(window: CapWindow = CapWindow.Weekly, early: Boolean = false, rate: Double? = null) =
        CapBlock(window, 80, 82.4, rate, 2.0, early, "2026-12-21T12:30:00Z", "msg")

    @Test
    fun `caps are named, summed up and held back in the web's words`() {
        val caps = UsageCaps(mapOf(CapWindow.Session to 95, CapWindow.Weekly to 80, CapWindow.Fable to 100))
        assertEquals("5-hour 95% · Weekly 80%", capSummary(caps, listOf(CapWindow.Session, CapWindow.Weekly, CapWindow.Fable)))
        assertNull(capSummary(UsageCaps(), listOf(CapWindow.Session)))
        assertNull(capSummary(null, listOf(CapWindow.Session)))

        assertEquals("Cap reached · 80%", capChipText(block()))
        assertEquals("Near cap · 80%", capChipText(block(early = true)))
        val utc = ZoneOffset.UTC
        assertEquals("Held back from new turns. Weekly resets 12:30.", capHeldBackText(block(), now = now, zone = utc))
        assertEquals(
            "Held back from new turns early. 82% read 2 min ago, rising about 0.5%/min. Weekly resets 12:30.",
            capHeldBackText(block(early = true, rate = 0.5), now = now, zone = utc),
        )
    }

    @Test
    fun `the chip is red for a block, amber for a cap that cannot be checked, absent otherwise`() {
        val blocked = CapState(blocked = block())
        assertEquals("Cap reached · 80%", capChipLabel(blocked))
        assertEquals("Fable Cap reached · 80%", capChipLabel(CapState(fableBlocked = block(CapWindow.Fable))))
        val unchecked = CapState(unchecked = listOf(CapUnchecked(CapWindow.Weekly, 95, "no usage has been read yet")))
        assertEquals("Cap not checked", capChipLabel(unchecked))
        assertEquals(listOf("Weekly cap 95% not checked: no usage has been read yet. PPM may spend past it."), capUncheckedLines(unchecked))
        assertNull(capChipLabel(CapState()))
        assertNull(capChipLabel(null))
    }

    @Test
    fun `what today spent is printed as JavaScript prints it`() {
        assertEquals("Today: 12.5% of weekly · 140% of 5-hour", capTodayText(CapState(dailyWeekUsed = 12.5, daily5hUsed = 140.0)))
        assertEquals("Today: 12% of weekly", capTodayText(CapState(dailyWeekUsed = 12.0)))
        assertNull(capTodayText(CapState()))
    }

    @Test
    fun `a caps view with nothing to say is left out, and the held one is not`() {
        assertTrue(capsView(null, UsageCaps(), CapState(), listOf(CapWindow.Weekly), now).isEmpty)
        val held = capsView(null, UsageCaps(mapOf(CapWindow.Weekly to 80)), CapState(blocked = block()), listOf(CapWindow.Weekly), now)
        assertFalse(held.isEmpty)
        assertFalse(held.chipWarning)
        assertEquals("Weekly 80%", held.summary)
    }

    @Test
    fun `cap windows follow the account's own windows`() {
        assertEquals(listOf(CapWindow.Weekly, CapWindow.DailyWeek, CapWindow.Daily5h), codexCapWindows(UsageInfo(weekly = bucket(0.1, 168.0))))
        assertEquals(CapWindow.Session, codexCapWindows(UsageInfo(session = bucket(0.0), weekly = bucket(0.1, 168.0))).first())
        val withFable = AccountUsage(weeklyScoped = listOf(bucket(0.1, 168.0, " fable ")))
        assertTrue(CapWindow.Fable in claudeCapWindows(withFable, null))
        assertTrue(CapWindow.Fable in claudeCapWindows(AccountUsage(), UsageCaps(mapOf(CapWindow.Fable to 90))))
        assertFalse(CapWindow.Fable in claudeCapWindows(AccountUsage(), null))
    }
}
