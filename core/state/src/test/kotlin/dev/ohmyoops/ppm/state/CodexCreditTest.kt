package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.CodexAccount
import dev.ohmyoops.ppm.protocol.CreditHold
import dev.ohmyoops.ppm.protocol.UsageInfo
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class CodexCreditTest {
    private val utc = ZoneId.of("UTC")

    @Before
    fun englishNumbers() = Locale.setDefault(Locale.US)

    private val usage = UsageInfo.from(
        Json.parseToJsonElement(
            """{"codexRateLimits":{"ordinaryUsageAllowed":false,
              "rateLimits":{"limitId":"codex","credits":{"hasCredits":true,"unlimited":false,"balance":"1234.4"},
                "spendControlReached":true,"individualLimit":{"unit":"credits","used":"900","limit":"1000"}},
              "rateLimitsByLimitId":{"spark":{"primary":{"usedPercent":41.6,"windowDurationMins":300,"resetsAt":1798800000}}}}}""",
        ),
    )!!

    @Test
    fun `the credit and spend lines read as on the web`() {
        assertEquals(
            listOf(
                "Included usage paused",
                "spark 5h: 42% · resets Jan 1, 10:40 AM",
                "Credits: 1,234",
                "codex spend: 900 / 1,000 credits · limit reached",
            ),
            codexCreditLines(usage.codexRateLimits, utc),
        )
        assertEquals(emptyList<String>(), codexCreditLines(null, utc))
    }

    @Test
    fun `the hold line shows only while the hold holds`() {
        val now = 1_798_000_000_000L
        assertEquals("On hold: usage limit reached · until cleared", codexCreditHoldLine(CreditHold(null, false), now, utc))
        assertEquals(
            "On hold: workspace credits used up · until Jan 1, 10:40 AM",
            codexCreditHoldLine(CreditHold(1798800000L, false, "Workspace_out_of_credits"), now, utc),
        )
        assertNull(codexCreditHoldLine(CreditHold(1798800000L, true), now, utc))
        assertNull(codexCreditHoldLine(CreditHold(1L, false), now, utc))
        assertNull(codexCreditHoldLine(null, now, utc))
    }

    @Test
    fun `a switch row carries the lines`() {
        val account = CodexAccount(id = "c1", label = "Work", type = "chatgpt", planType = null, status = "active", dailyGuardEnabled = false, signedOut = false)
        assertEquals(codexCreditLines(usage.codexRateLimits), codexSwitchAccount(account, usage).creditLines)
    }
}
