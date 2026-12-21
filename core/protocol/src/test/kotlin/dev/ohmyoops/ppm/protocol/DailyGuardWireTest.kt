package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `dailyGuard`, `usageCaps` and `capState` as ppm-rs answers them (ppm/232 contract P2.7). Every
 * fixture is the JSON the Rust side builds: `daily_guard::usage_json` (`accounts/daily_guard.rs`),
 * `usage_caps::agy_pacing_json` (`accounts/usage_caps.rs`) and `usage_caps::block_json` /
 * `state_for`, so the keys here are the server's, not ours.
 */
class DailyGuardWireTest {
    private fun json(text: String) = WireJson.parse(text)

    /** `daily_guard::usage_json(true, state)`, the day-1 Codex test of `accounts.rs` (`data["c0"]["dailyGuard"]`). */
    private val codexBlocked = """{"enabled":true,"day":1,"cap":0.2,"used":0.9,"blocked":true,"message":"Daily guard reached: 90% used of a 20% daily cap."}"""

    @Test
    fun `a guard reading is read key by key`() {
        val g = DailyGuard.from(json(codexBlocked))!!
        assertEquals(DailyGuard(true, 1, 0.2, 0.9, true, "Daily guard reached: 90% used of a 20% daily cap."), g)
        assertTrue(g.held)
    }

    @Test
    fun `a missing key means no guard, never an empty one`() {
        assertNull(DailyGuard.from(null))
        assertNull(DailyGuard.from(json("null")))
        assertNull(DailyGuard.from(json("{}")))
        val u = UsageInfo.from(json("""{"session":{"utilization":0,"resetsAt":"2030-01-01T00:00:00Z","windowHours":5}}"""))!!
        assertNull(u.dailyGuard)
    }

    @Test
    fun `blocked alone does not hold turns back while the switch is off`() {
        val g = DailyGuard.from(json("""{"enabled":false,"day":2,"cap":0.4,"used":0.5,"blocked":true,"message":"m"}"""))!!
        assertTrue(g.blocked)
        assertFalse(g.held)
    }

    @Test
    fun `usage of a Codex, a Claude and an Antigravity account carry the same key`() {
        val codex = UsageInfo.from(json("""{"weekly":{"utilization":0.9,"resetsAt":"2030-01-01T00:00:00Z","windowHours":168},"dailyGuard":$codexBlocked}"""))!!
        assertEquals(0.9, codex.dailyGuard!!.used, 0.0)
        // claude_accounts.rs: usages[..]["usage"]["dailyGuard"]
        val claude = AccountUsageEntry.from(json("""{"accountId":"paced","accountStatus":"active","isOAuth":true,"usage":{"dailyGuard":$codexBlocked}}"""))!!
        assertTrue(claude.usage.dailyGuard!!.held)
    }

    @Test
    fun `an Antigravity reading carries each group and is red when any group is held`() {
        val free = """{"enabled":true,"day":3,"cap":0.6,"used":0.3,"blocked":false,"message":"free"}"""
        val held = """{"enabled":true,"day":3,"cap":0.6,"used":0.7,"blocked":true,"message":"held"}"""
        // agy_pacing_json: the top level is the first group present (Gemini's), `groups` has each.
        val g = DailyGuard.from(json("""{"enabled":true,"day":3,"cap":0.6,"used":0.3,"blocked":false,"message":"free","groups":{"gemini":$free,"claudeGpt":$held}}"""))!!
        assertEquals(listOf("Gemini", "Claude and GPT"), g.groups.map { it.name })
        assertFalse(g.blocked)
        assertTrue("the top level says free, the Claude and GPT group is held", g.held)
        // only the group that has a weekly window is listed, and one held group is enough
        val only = DailyGuard.from(json("""{"enabled":true,"day":3,"cap":0.6,"used":0.7,"blocked":true,"message":"held","groups":{"claudeGpt":$held}}"""))!!
        assertEquals(listOf("Claude and GPT"), only.groups.map { it.name })
        assertTrue(only.held)
    }

    @Test
    fun `a group that is held with its switch off is not red`() {
        val off = """{"enabled":false,"day":3,"cap":0.6,"used":0.7,"blocked":true,"message":"held"}"""
        val g = DailyGuard.from(json("""{"enabled":false,"day":3,"cap":0.6,"used":0.7,"blocked":true,"message":"held","groups":{"gemini":$off}}"""))!!
        assertFalse(g.held)
    }

    @Test
    fun `caps and their verdict are read from the record`() {
        // block_json + state_for: a weekly cap of 80 reached, Fable's cap unread, 12.5% of the weekly daily cap spent.
        val record = json(
            """{"id":"a","label":"A","status":"active","usageCaps":{"session":95,"weekly":80},
               "capState":{"blocked":{"window":"weekly","cap":80,"used":82.5,"projected":83,"rate":null,"ageMinutes":2,"early":false,"resetsAt":"2030-01-01T12:00:00Z","message":"A is at its weekly cap"},
               "fableBlocked":null,"unchecked":[{"window":"fable","cap":90,"reason":"no usage has been read yet","message":"x"}],
               "dailyUsed":{"dailyWeek":12.5,"daily5h":null}}}""",
        )
        val caps = AccountInfo.from(record)!!.caps
        assertEquals(mapOf(CapWindow.Session to 95, CapWindow.Weekly to 80), caps.caps!!.limits)
        assertEquals(CapWindow.Weekly, caps.state!!.blocked!!.window)
        assertFalse(caps.state!!.blocked!!.early)
        assertEquals(listOf(CapUnchecked(CapWindow.Fable, 90, "no usage has been read yet")), caps.state!!.unchecked)
        assertEquals(12.5, caps.state!!.dailyWeekUsed!!, 0.0)
        assertNull(caps.state!!.daily5hUsed)
    }

    @Test
    fun `an Antigravity record has one caps pair per group`() {
        // antigravity.rs: usageCaps {"groups":{"gemini":{"weekly":80,...},"claudeGpt":{"session":60}}}, capState {"groups":{...}}
        val record = json(
            """{"id":"a1","label":"Ann","usageCaps":{"groups":{"gemini":{"weekly":80,"dailyWeek":20,"daily5h":100},"claudeGpt":{"session":60}}},
               "capState":{"groups":{"gemini":{"blocked":null,"fableBlocked":null,"unchecked":[],"dailyUsed":{"dailyWeek":null,"daily5h":null}}}}}""",
        )
        val groups = AntigravityAccount.from(record)!!.groupCaps
        assertEquals(80, groups.getValue("gemini").caps!!.limits[CapWindow.Weekly])
        assertTrue(groups.getValue("gemini").caps!!.isSet(CapWindow.Daily5h))
        assertEquals(mapOf(CapWindow.Session to 60), groups.getValue("claudeGpt").caps!!.limits)
        assertNull(groups.getValue("claudeGpt").state)
        assertNull(groups.getValue("gemini").state!!.blocked)
    }

    @Test
    fun `an unset or full cap is not a cap, except for the daily five hours`() {
        val caps = UsageCaps.from(json("""{"session":100,"weekly":0,"dailyWeek":20,"daily5h":100}"""))!!
        assertFalse(caps.isSet(CapWindow.Session))
        assertFalse(caps.isSet(CapWindow.Weekly))
        assertTrue(caps.isSet(CapWindow.DailyWeek))
        assertTrue("100 is a real cap of one full 5-hour window a day", caps.isSet(CapWindow.Daily5h))
        assertFalse(UsageCaps.from(json("{}"))!!.isSet(CapWindow.Daily5h))
    }
}
