package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AccountCaps
import dev.ohmyoops.ppm.protocol.AccountInfo
import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.AntigravityAccount
import dev.ohmyoops.ppm.protocol.CapBlock
import dev.ohmyoops.ppm.protocol.CapState
import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.protocol.CodexAccount
import dev.ohmyoops.ppm.protocol.CreditHold
import dev.ohmyoops.ppm.protocol.LimitBucket
import dev.ohmyoops.ppm.protocol.UsageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** The web's account rows (claude / codex / antigravity) and `accountState`: when a card says "On hold until". */
class AccountHoldTest {
    private val now = Instant.parse("2026-12-28T12:00:00Z").toEpochMilli()
    private val soon = "2026-12-28T15:00:00Z"
    private val later = "2027-01-02T00:15:00Z"

    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()
    private fun bucket(utilization: Double, resetsAt: String, window: Double = 5.0, group: String? = null) =
        LimitBucket(utilization, resetsAt, null, null, window, group = group)
    private fun claude(status: String = "active", reauth: Boolean = false) =
        AccountInfo("a1", "work", null, status, null, true, reauth, null)
    private fun blocked(resetsAt: String = soon) = AccountCaps(
        state = CapState(blocked = CapBlock(CapWindow.entries.first(), 80, 85.0, null, 1.0, false, resetsAt, "Capped at 80%")),
    )
    private fun usage(session: Double = 0.1, weekly: Double = 0.1) =
        AccountUsage(session = bucket(session, soon), weekly = bucket(weekly, later))

    @Test
    fun `claude is held by a 5-hour window at 95 or a weekly one at 100, until the later reset`() {
        assertEquals(AccountHold(ms(soon), "usage limit reached"), claudeAccountHold(claude(), usage(session = 0.95), now))
        assertNull(claudeAccountHold(claude(), usage(session = 0.94, weekly = 0.99), now))
        assertEquals(ms(later), claudeAccountHold(claude(), usage(weekly = 1.0), now)?.untilMillis)
        assertEquals(ms(later), claudeAccountHold(claude(), usage(session = 1.0, weekly = 1.0), now)?.untilMillis)
        // A window whose reset has passed holds nothing.
        assertNull(claudeAccountHold(claude(), usage(session = 1.0), ms(soon) + 1))
    }

    @Test
    fun `claude is held by the server's limit, or parked while cooling down`() {
        val limit = claude().copy(limitUntil = ms(later) / 1000, limitReason = "weekly limit")
        assertEquals(AccountHold(ms(later), "weekly limit"), claudeAccountHold(limit, usage(), now))
        val parked = claude("cooldown").copy(cooldownUntil = ms(soon) / 1000)
        assertEquals(AccountHold(ms(soon), "usage limit reached"), claudeAccountHold(parked, usage(), now))
        assertNull(claudeAccountHold(parked.copy(status = "active"), usage(), now))
    }

    @Test
    fun `claude's cap says so itself, unless a limit is being waited out too`() {
        val capped = claude().copy(caps = blocked())
        assertNull(claudeAccountHold(capped, usage(session = 1.0), now))
        assertEquals(
            AccountHold(ms(later), "Capped at 80%"),
            claudeAccountHold(capped.copy(limitUntil = ms(later) / 1000), usage(), now),
        )
    }

    @Test
    fun `an account that is off or signed out is not on hold`() {
        assertNull(claudeAccountHold(claude("disabled"), usage(session = 1.0), now))
        assertNull(claudeAccountHold(claude(reauth = true), usage(session = 1.0), now))
    }

    private val codex = CodexAccount("c1", "codex", "chatgpt", "plus", "active", false, false)

    @Test
    fun `codex is held by a full window, and says nothing under a cap or a credit hold`() {
        val full = UsageInfo(session = bucket(0.2, soon), weekly = bucket(1.0, later))
        assertEquals(AccountHold(ms(later), "usage limit reached"), codexAccountHold(codex, full, now))
        // The flat share counts first; the reset is the bucket's, so a share without one has no date to show.
        assertEquals(ms(soon), codexAccountHold(codex, UsageInfo(fiveHour = 0.96, session = bucket(0.2, soon)), now)?.untilMillis)
        assertNull(codexAccountHold(codex, UsageInfo(fiveHour = 0.96, fiveHourResetsAt = soon), now))
        assertNull(codexAccountHold(codex.copy(caps = blocked()), full, now))
        assertNull(codexAccountHold(codex.copy(creditHold = CreditHold(null, false)), full, now))
        assertEquals(ms(later), codexAccountHold(codex.copy(creditHold = CreditHold(null, true)), full, now)?.untilMillis)
        assertNull(codexAccountHold(codex.copy(status = "disabled"), full, now))
        assertNull(codexAccountHold(codex.copy(signedOut = true), full, now))
    }

    private val agy = AntigravityAccount("g1", "google")
    private val bothFull = UsageInfo(
        session = bucket(1.0, soon),
        weeklyScoped = listOf(bucket(1.0, later, 168.0, "Claude and GPT models")),
    )

    @Test
    fun `antigravity is held only when both model groups are`() {
        assertNull(antigravityAccountHold(agy, UsageInfo(session = bucket(1.0, soon)), now))
        assertEquals(AccountHold(ms(later), "every model group is at its limit"), antigravityAccountHold(agy, bothFull, now))
        assertNull(antigravityAccountHold(agy.copy(groupCaps = mapOf("claudeGpt" to blocked())), bothFull, now))
        assertNull(antigravityAccountHold(agy.copy(authFailed = true), bothFull, now))
        assertNull(antigravityAccountHold(agy.copy(status = "disabled"), bothFull, now))
    }

    @Test
    fun `the hold line and the priority words are the web's`() {
        assertEquals(
            "On hold until Sat 2 Jan 00:15: usage limit reached. Chats skip this account until then.",
            accountHoldText(AccountHold(ms(later), "usage limit reached"), ZoneId.of("UTC")),
        )
        assertEquals("Priority 0 (default order)", accountPrioritySummary(0))
        assertEquals("Priority 5 · used first", accountPrioritySummary(5))
        assertEquals("Priority -5 · used last", accountPrioritySummary(-5))
        assertEquals("", accountPriorityInputError("-100"))
        listOf("", "101", "1.5", "a").forEach {
            assertEquals("Enter a whole number from -100 to 100", accountPriorityInputError(it))
        }
    }
}
