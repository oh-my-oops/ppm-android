package dev.ohmyoops.ppm.state.settings

import java.time.Instant
import java.time.ZoneId

/**
 * The web's "Usage Pattern (7d)" (`account-usage-pattern-chart.tsx`): average utilization by local
 * day (Monday first) and hour. [mode] is "5h", "weekly" or "scoped:<model>".
 */
data class UsagePattern(
    val day: List<Double>,
    val hour: List<Double>,
    /** 7 days x 24 hours; 0 where nothing was recorded. */
    val cells: List<List<Double>>,
    val dataPoints: Int,
    val daysWithData: Int,
)

fun usagePattern(points: List<UsageSnapshotPoint>, mode: String, zone: ZoneId = ZoneId.systemDefault()): UsagePattern {
    val sum = Array(7) { DoubleArray(24) }
    val count = Array(7) { IntArray(24) }
    val dates = mutableSetOf<java.time.LocalDate>()
    for (p in points) {
        if (p.timestamp <= 0L) continue
        val value = when (mode) {
            "5h" -> p.fiveHour.takeIf { p.hasFiveHour }
            "weekly" -> p.sevenDay.takeIf { p.hasSevenDay }
            else -> p.scoped.firstOrNull { "scoped:${it.first}" == mode }?.second
        } ?: continue
        val at = Instant.ofEpochMilli(p.timestamp).atZone(zone)
        sum[at.dayOfWeek.value - 1][at.hour] += value
        count[at.dayOfWeek.value - 1][at.hour]++
        dates += at.toLocalDate()
    }
    fun avg(s: Double, n: Int) = if (n > 0) s / n else 0.0
    return UsagePattern(
        day = (0 until 7).map { d -> avg(sum[d].sum(), count[d].sum()) },
        hour = (0 until 24).map { h -> avg((0 until 7).sumOf { sum[it][h] }, (0 until 7).sumOf { count[it][h] }) },
        cells = (0 until 7).map { d -> (0 until 24).map { h -> avg(sum[d][h], count[d][h]) } },
        dataPoints = count.sumOf { it.sum() },
        daysWithData = dates.size,
    )
}
