package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.cssScrollY
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.rememberHover
import dev.ohmyoops.ppm.design.webTitle
import dev.ohmyoops.ppm.protocol.Compaction
import dev.ohmyoops.ppm.protocol.TaskItem
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Claude's tasks pinned over the transcript (`TasksBar`): folded, it names the task under way; open,
 * it lists them all. Gone while there are none or every one is finished.
 */
@Composable
internal fun TaskTracker(tasks: List<TaskItem>) {
    if (tasks.isEmpty() || tasks.all { it.finished }) return
    val tokens = LocalPpmTokens.current
    var collapsed by rememberSaveable { mutableStateOf(true) }
    val completed = tasks.count { it.status == TaskItem.Status.COMPLETED }
    val current = tasks.firstOrNull { it.status == TaskItem.Status.IN_PROGRESS }
    val size = if (LocalPpmMobile.current) 13f else 12f
    val style = ppmText(size, lineHeight = 18f).copy(color = tokens.text2.color)
    Column(
        Modifier
            .fillMaxWidth()
            .background(tokens.panel2.color)
            .cssBorder(tokens.border.color, sides = CssSides.Bottom),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 44.dp)
                .ppmClickable(pressedColor = tokens.panel.color, hoverColor = tokens.panel.color) { collapsed = !collapsed }
                .padding(horizontal = 16.dp)
                .testTag("tasks-bar-head"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PpmIcon(ProductIcon.ListTodo, 14.dp, tokens.text2.color)
            BasicText("Tasks", style = ppmText(size, FontWeight.Medium, lineHeight = 18f).copy(color = tokens.text.color))
            BasicText("$completed/${tasks.size}", style = style)
            BasicText(current?.subject.orEmpty(), Modifier.weight(1f), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Box(Modifier.size(width = 64.dp, height = 4.dp).clip(CircleShape).background(tokens.border.color)) {
                // `Math.round` of the percentage, as the web sizes it.
                val pct = Math.round(completed.toDouble() / tasks.size * 100) / 100f
                Box(Modifier.fillMaxHeight().fillMaxWidth(pct).background(tokens.success.color))
            }
            PpmIcon(if (collapsed) ProductIcon.ChevronRight else ProductIcon.ChevronDown, 12.dp, tokens.text2.color)
        }
        if (!collapsed) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 192.dp)
                    .cssScrollY()
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            ) {
                for (task in tasks) {
                    TaskRow(task.status) { text ->
                        if (task.subject.isEmpty()) {
                            BasicText("#${task.id} (no title)", style = text.copy(fontStyle = FontStyle.Italic))
                        } else {
                            BasicText(task.subject, style = text)
                        }
                    }
                }
            }
        }
    }
}

/** One task's row (`TaskRows`), for the tasks bar and an opened TodoWrite call: its mark, then [text] in the row's style. */
@Composable
internal fun TaskRow(status: TaskItem.Status, text: @Composable (TextStyle) -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val active = status == TaskItem.Status.IN_PROGRESS
    val (icon, color, word) = when (status) {
        TaskItem.Status.COMPLETED -> Triple(ProductIcon.CheckCircle2, tokens.success, "done")
        TaskItem.Status.IN_PROGRESS -> Triple(ProductIcon.ArrowRight, tokens.accent, "in progress")
        TaskItem.Status.STOPPED -> Triple(ProductIcon.Square, tokens.warning, "stopped")
        TaskItem.Status.PENDING -> Triple(ProductIcon.Circle, tokens.text2, "")
    }
    val line = if (mobile) 20f else 18f
    val style = ppmText(if (mobile) 13f else 12f, if (active) FontWeight.Medium else FontWeight.Normal, lineHeight = line).copy(
        color = (if (active) tokens.text else tokens.text2).color,
        textDecoration = if (status == TaskItem.Status.COMPLETED) TextDecoration.LineThrough else null,
    )
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).testTag("task-row-${status.wire}"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Centred on the text's first line, however large the font is set.
        val firstLine = with(LocalDensity.current) { line.sp.toDp() }
        Box(
            Modifier.height(firstLine).then(if (word.isEmpty()) Modifier else Modifier.semantics { contentDescription = word }),
            contentAlignment = Alignment.Center,
        ) {
            PpmIcon(icon, 15.dp, color.color)
        }
        Box(Modifier.weight(1f)) { text(style) }
    }
}

/**
 * What stands in for the conversation being fetched above the messages (`PreCompactSkeleton`): a
 * spinner line and three pulsing bubbles, in the flow, so scrolling up lands on something the
 * size of what is coming.
 */
@Composable
internal fun PreCompactSkeleton() {
    val tokens = LocalPpmTokens.current
    val alpha = pulse()
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            PpmIcon(ProductIcon.Loader2, 12.dp, tokens.text2.color, spinning = true)
            BasicText("Loading previous conversation…", style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
        }
        for (i in 0..2) {
            val mine = i % 2 == 0
            Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.TopEnd else Alignment.TopStart) {
                Column(
                    Modifier
                        .fillMaxWidth(if (mine) 0.5f else 0.75f)
                        .alpha(alpha)
                        .background(tokens.panel.color, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SkeletonLine(1f)
                    SkeletonLine(5f / 6)
                    if (!mine) SkeletonLine(2f / 3)
                }
            }
        }
    }
}

@Composable
private fun SkeletonLine(width: Float) {
    Box(Modifier.fillMaxWidth(width).height(12.dp).background(LocalPpmTokens.current.border.color, RoundedCornerShape(4.dp)))
}

/**
 * Loading what is above failed: why, and Retry (`compactLoadError`), over the top of the chat.
 * The web's hover swaps the surface for the translucent `bg-surface-hover`, at once, and a long
 * reason wraps centred, as a `<button>` centres its text.
 */
@Composable
internal fun EarlierErrorPill(message: String, retry: () -> Unit, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val hover = rememberHover(instant = true)
    val pressed by hover.source.collectIsPressedAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier
            .heightIn(min = if (LocalPpmMobile.current) 44.dp else 0.dp)
            .background(if (pressed || hover.lit > 0f) tokens.surfaceHover.color else tokens.panel.color, shape)
            .ppmClickable(pressedColor = Color.Transparent, source = hover.source, onClick = retry)
            .cssBorder(tokens.border.color, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text.color)
        PpmIcon(ProductIcon.AlertCircle, 14.dp, tokens.error.color)
        BasicText("Could not load previous conversation: $message", Modifier.weight(1f, fill = false), style.copy(textAlign = TextAlign.Center))
        BasicText("Retry", style = style.copy(textDecoration = TextDecoration.Underline))
    }
}

/**
 * The rule above a compact summary, saying what that compaction saved (`CompactionDivider`); its
 * `title` says how it ran, what it took the context from and to, and how long it took.
 */
@Composable
internal fun CompactionDivider(compaction: Compaction) {
    val tokens = LocalPpmTokens.current
    // `text-[11px]` under preflight's `line-height: 1.5`.
    val style = ppmText(11f, lineHeight = 16.5f).copy(color = tokens.text3.color, fontFeatureSettings = "tnum")
    Row(
        Modifier.fillMaxWidth().webTitle(remember(compaction) { compactionDetail(compaction) }).padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f).height(1.dp).background(tokens.border.color))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PpmIcon(ProductIcon.Layers, 14.dp, tokens.text3.color)
            BasicText("Compacted session · saved ${fmtTokens(compaction.savedTokens)} tokens", style = style)
        }
        Box(Modifier.weight(1f).height(1.dp).background(tokens.border.color))
    }
}

/** The divider's `title`. */
internal fun compactionDetail(compaction: Compaction): String = listOfNotNull(
    if (compaction.manual) "Ran with /compact" else "Ran automatically on a full context window",
    "${fmtTokens(compaction.preTokens)} → ${fmtTokens(compaction.postTokens)} tokens",
    compaction.durationMs?.let { "took ${compactionDuration(it)}" },
).joinToString(" · ")

/** Coarse on purpose, as the web's: a compaction is never sub-second. */
private fun compactionDuration(ms: Long): String {
    val seconds = Math.round(ms / 1000.0)
    return if (seconds < 60) "${seconds}s" else "${seconds / 60}m ${seconds % 60}s"
}

/** `fmtTokens` (turn-usage.ts): 950, 1.2k, 12k, 1.2M, rounded as `toFixed` rounds and with a point whatever the locale. */
internal fun fmtTokens(n: Long): String = when {
    n >= 1_000_000 -> fixed(n / 1_000_000.0, 1) + "M"
    n >= 1_000 -> fixed(n / 1_000.0, if (n >= 10_000) 0 else 1) + "k"
    else -> n.toString()
}

/** `toFixed`: the double's exact value, a half rounded up. */
internal fun fixed(value: Double, digits: Int): String = BigDecimal(value).setScale(digits, RoundingMode.HALF_UP).toPlainString()
