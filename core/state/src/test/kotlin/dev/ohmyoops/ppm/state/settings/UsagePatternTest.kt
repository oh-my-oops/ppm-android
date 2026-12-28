package dev.ohmyoops.ppm.state.settings

import java.time.ZoneId
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class UsagePatternTest {
    // 2026-12-28 is a Monday.
    private val points = parseUsageHistory(
        Json.parseToJsonElement(
            """[{"recorded_at":"2026-12-28 20:00:00","five_hour_util":0.2,"weekly_util":0.5},
                {"recorded_at":"2026-12-28 20:30:00","five_hour_util":0.6,"weekly_util":null},
                {"recorded_at":"2026-12-29 01:00:00","weekly_util":0.9}]""",
        ),
    )

    @Test
    fun `averages by day and hour, and a window a row did not record is not counted as zero`() {
        val five = usagePattern(points, "5h", ZoneId.of("UTC"))
        assertEquals(2, five.dataPoints)
        assertEquals(1, five.daysWithData)
        assertEquals(0.4, five.day[0], 1e-9)
        assertEquals(0.4, five.cells[0][20], 1e-9)
        assertEquals(0.0, five.day[1], 1e-9)
        val week = usagePattern(points, "weekly", ZoneId.of("UTC"))
        assertEquals(2, week.dataPoints)
        assertEquals(0.5, week.hour[20], 1e-9)
        assertEquals(0.9, week.cells[1][1], 1e-9)
    }

    @Test
    fun `the day and hour are the reader's, not UTC`() {
        val p = usagePattern(points, "5h", ZoneId.of("Asia/Ho_Chi_Minh"))
        assertEquals(0.4, p.cells[1][3], 1e-9)
    }

    @Test
    fun `a model mode reads only that model`() {
        assertEquals(0, usagePattern(points, "scoped:Fable", ZoneId.of("UTC")).dataPoints)
        val fable = UsageSnapshotPoint("a", 1798459200000L, fiveHour = 0.4, sevenDay = 0.8, scoped = listOf("Fable" to 0.9))
        assertEquals(1, usagePattern(listOf(fable), "scoped:Fable", ZoneId.of("UTC")).dataPoints)
    }
}
