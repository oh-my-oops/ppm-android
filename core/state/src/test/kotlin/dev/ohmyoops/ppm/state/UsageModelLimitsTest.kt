package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.LimitBucket
import dev.ohmyoops.ppm.protocol.UsageInfo
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.settings.parseUsageHistory
import dev.ohmyoops.ppm.state.settings.usageHistoryModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Per-model weekly limits (ppm/169) and Antigravity's quota groups (ppm/66). */
class UsageModelLimitsTest {
    private val future = "2099-01-01T00:00:00Z"

    private fun b(u: Double, hours: Double, label: String? = null, group: String? = null) =
        LimitBucket(u, future, null, null, hours, label, group)

    @Test fun `a usage-history row carries each model's weekly limit from extra_json`() {
        val rows = parseUsageHistory(
            WireJson.parse(
                """[{"recorded_at":"2026-12-15 10:00:00","five_hour_util":0.2,"weekly_util":0.4,
                "extra_json":"{\"scoped\":[{\"label\":\"Fable\",\"utilization\":0.25,\"resetsAt\":\"x\"},{\"label\":\"Opus\",\"utilization\":0.5}]}"},
                {"recorded_at":"2026-12-15 11:00:00","five_hour_util":0.3,"weekly_util":0.4,"extra_json":"not json"},
                {"recorded_at":"2026-12-15 12:00:00","five_hour_util":0.3,"weekly_util":0.4,"extra_json":"{\"scoped\":[{\"label\":\"Sonnet\",\"utilization\":0.1}]}"}]""",
            ),
        )
        assertEquals(listOf("Fable" to 0.25, "Opus" to 0.5), rows[0].scoped)
        assertEquals(emptyList<Pair<String, Double>>(), rows[1].scoped)
        assertEquals(listOf("Fable", "Opus", "Sonnet"), usageHistoryModels(rows))
    }

    @Test fun `Antigravity rows go week first per group, groups in agy's order`() {
        val usage = UsageInfo(
            session = b(0.1, 5.0),
            weekly = b(0.2, 168.0),
            weeklyScoped = listOf(
                b(0.3, 5.0, "Claude and GPT · 5-Hour", "Claude and GPT models"),
                b(0.4, 168.0, "Claude and GPT · Weekly", "Claude and GPT models"),
            ),
        )
        assertEquals(
            listOf("Gemini · Weekly", "Gemini · 5-Hour", "Claude and GPT · Weekly", "Claude and GPT · 5-Hour"),
            antigravityBucketRows(usage).map { it.first },
        )
        assertEquals(listOf("Gemini · Weekly", "Gemini · 5-Hour"), antigravityBucketRows(UsageInfo(), showUnread = true).map { it.first })
        assertEquals(emptyList<String>(), antigravityBucketRows(UsageInfo()).map { it.first })
    }

    @Test fun `an Antigravity chat's ring shows its model's quota group, named in the title`() {
        val usage = UsageInfo(
            session = b(0.1, 5.0),
            weekly = b(0.2, 168.0),
            weeklyScoped = listOf(b(0.6, 5.0, "Claude and GPT · 5-Hour", "Claude and GPT models"), b(0.7, 168.0, "Claude and GPT · Weekly", "Claude and GPT models")),
        )
        val gemini = antigravityRingBuckets(usage, "gemini-3-pro", 0)
        assertEquals("Gemini models", gemini.group)
        assertEquals(0.1, gemini.session!!.utilization, 0.0)
        val claude = resolveFooterUsage("antigravity", usage, now = 0, model = "claude-sonnet-4-6")
        assertEquals(60, claude.fiveHourPct)
        assertEquals(70, claude.weekPct)
        assertEquals("Claude and GPT models · 5h 60%", claude.ringTitle.substringBefore(" (").substringBefore(" · Week"))
        // No model yet: agy's default, a Gemini model; a Claude chat is untouched.
        assertEquals(10, resolveFooterUsage("antigravity", usage, now = 0).fiveHourPct)
        assertNull(antigravityRingBuckets(UsageInfo(), "gpt-5", 0).weekly)
        assertEquals(null, resolveFooterUsage("claude", usage, now = 0, model = "claude-sonnet-4-6").ringTitle.takeIf { "models" in it })
    }
}
