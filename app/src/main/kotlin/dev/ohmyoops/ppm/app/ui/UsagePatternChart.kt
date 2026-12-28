package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.settings.UsageSnapshotPoint
import dev.ohmyoops.ppm.state.settings.usageHistoryModels
import dev.ohmyoops.ppm.state.settings.usagePattern
import kotlin.math.roundToInt

private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

/** The web's "Usage Pattern (7d)": which days and hours the account runs close to its limit. */
@Composable
internal fun UsagePatternChart(points: List<UsageSnapshotPoint>) {
    val tokens = LocalPpmTokens.current
    var picked by remember { mutableStateOf("5h") }
    val models = usageHistoryModels(points)
    // A model that fell out of the history leaves nothing to plot: read the weekly window instead.
    val mode = if (picked.startsWith("scoped:") && picked.removePrefix("scoped:") !in models) "weekly" else picked
    val pattern = remember(points, mode) { usagePattern(points, mode) }
    val windowName = when (mode) {
        "5h" -> "5-hour"
        "weekly" -> "weekly"
        else -> "${mode.removePrefix("scoped:")} weekly"
    }
    val empty = tokens.text3.color.copy(alpha = 0.15f)
    fun bar(v: Double): Color = when {
        v < 0.3 -> tokens.success.color
        v < 0.7 -> tokens.warning.color
        else -> tokens.error.color
    }
    val levels = listOf(
        tokens.success.color.copy(alpha = 0.3f),
        tokens.success.color.copy(alpha = 0.6f),
        tokens.warning.color.copy(alpha = 0.5f),
        tokens.warning.color.copy(alpha = 0.8f),
        tokens.error.color.copy(alpha = 0.8f),
    )
    fun cell(v: Double): Color = when {
        v == 0.0 -> empty
        v < 0.3 -> levels[0]
        v < 0.5 -> levels[1]
        v < 0.7 -> levels[2]
        v < 0.9 -> levels[3]
        else -> levels[4]
    }
    val small = ppmText(10f).copy(color = tokens.text3.color)
    fun percent(v: Double) = "${(v * 100).roundToInt()}%"

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText("Usage Pattern (7d)", style = ppmText(11f).copy(color = tokens.text2.color), modifier = Modifier.weight(1f))
            (listOf("5h" to "5h", "weekly" to "Wk") + models.map { "scoped:$it" to it }).forEach { (value, label) ->
                SettingsButton(label = label, primary = mode == value, onClick = { picked = value })
            }
        }
        BasicText(
            "Avg $windowName limit usage over ${pattern.daysWithData}d (${pattern.dataPoints} samples). Higher % = closer to rate limit.",
            style = small,
        )

        BasicText("Avg usage by day of week", style = small)
        val maxDay = maxOf(pattern.day.max(), 0.01)
        DAYS.forEachIndexed { i, day ->
            val v = pattern.day[i]
            Row(
                Modifier.fillMaxWidth().semantics(mergeDescendants = true) { contentDescription = "$day ${percent(v)}" },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BasicText(day, style = small, modifier = Modifier.width(28.dp))
                Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(2.dp)).background(empty)) {
                    Box(Modifier.fillMaxWidth((v / maxDay).toFloat()).fillMaxHeight().background(bar(v)))
                }
                BasicText(percent(v), style = small, modifier = Modifier.width(32.dp))
            }
        }

        BasicText("Avg usage by hour (0h-23h)", style = small)
        val maxHour = maxOf(pattern.hour.max(), 0.01)
        Row(Modifier.fillMaxWidth().height(32.dp).testTag("usage-hours"), horizontalArrangement = Arrangement.spacedBy(1.dp), verticalAlignment = Alignment.Bottom) {
            pattern.hour.forEach { v ->
                Box(Modifier.weight(1f).fillMaxHeight((v / maxHour).toFloat().coerceAtLeast(0.04f)).background(if (v == 0.0) empty else bar(v)))
            }
        }
        HourAxis()

        BasicText("Day x Hour heatmap", style = small)
        Column(Modifier.testTag("usage-heatmap"), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            pattern.cells.forEachIndexed { d, row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(1.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(DAYS[d].take(1), style = small, modifier = Modifier.width(12.dp))
                    row.forEach { v -> Box(Modifier.weight(1f).height(10.dp).background(cell(v))) }
                }
            }
        }
        HourAxis(start = 13)

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText("Low", style = small)
            levels.forEach { Box(Modifier.size(8.dp).background(it)) }
            BasicText("High  |", style = small)
            Box(Modifier.size(8.dp).background(empty))
            BasicText("No data", style = small)
        }
    }
}

/** 0h, 6h, 12h, 18h, each over the first of its six columns. */
@Composable
private fun HourAxis(start: Int = 0) {
    val style = ppmText(9f).copy(color = LocalPpmTokens.current.text3.color)
    Row(Modifier.fillMaxWidth()) {
        if (start > 0) Box(Modifier.width(start.dp))
        listOf("0h", "6h", "12h", "18h").forEach { BasicText(it, style = style, modifier = Modifier.weight(1f)) }
    }
}
