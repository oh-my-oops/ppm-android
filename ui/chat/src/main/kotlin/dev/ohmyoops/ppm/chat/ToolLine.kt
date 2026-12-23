package dev.ohmyoops.ppm.chat

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.vector
import dev.ohmyoops.ppm.state.ChatViewMode
import dev.ohmyoops.ppm.state.ToolRowRules.Status

private val metaText = ppmText(11.5f, lineHeight = 16f)
private val errorText = ppmText(12f, lineHeight = 18f)

/** A short fact at the end of a line: "exit 1", "3 steps", "Stopped". */
internal data class LineMeta(val text: String, val tag: String? = null, val failed: Boolean = false)

/** The meta's status word: only what a tick or a spinner does not already say (`statusWord`). */
internal fun statusWord(status: Status): String? =
    if (status == Status.STOPPED || status == Status.NO_RESULT) statusLabel(status) else null

internal fun statusLabel(s: Status) = when (s) {
    Status.RUNNING -> "Running"
    Status.DONE -> "Done"
    Status.ERROR -> "Failed"
    Status.STOPPED -> "Stopped"
    Status.NO_RESULT -> "No result"
}

/**
 * Whether a call's line or card is open: kept by the transcript where it has [LocalOpenCards], so it
 * stays as left after scrolling away. The Verbose view mode opens everything.
 */
@Composable
internal fun rememberCardOpen(toolUseId: String?, openAnyway: Boolean = false): Pair<Boolean, (Boolean) -> Unit> {
    val openCards = LocalOpenCards.current
    val id = toolUseId?.takeIf { openCards != null }
    val verbose = LocalChatViewMode.current == ChatViewMode.VERBOSE
    var ownOpen by remember(verbose) { mutableStateOf<Boolean?>(null) }
    val open = (if (id != null) openCards?.get(id) else ownOpen) ?: (verbose || openAnyway)
    return open to { value: Boolean -> if (id != null) openCards?.put(id, value) else ownOpen = value }
}

/**
 * One thing the AI did, as one line (`tool-line.tsx`, ppm/289): icon, what it was, how it went.
 * What the call sent and got back opens under it; [error] shows while it is closed. A finger's
 * 44 dp high. On a phone [actions] stand on a row of their own: beside the line they leave it no room.
 */
@Composable
internal fun ToolLine(
    style: ToolChipStyle,
    status: Status,
    open: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    toolUseId: String? = null,
    meta: List<LineMeta> = emptyList(),
    error: String = "",
    errorTag: String = "tool-line-error",
    actions: @Composable () -> Unit = {},
    name: @Composable () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(8.dp)
    // Named for "Show in chat", and lit once it is jumped to.
    val anchors = LocalEditAnchors.current
    if (anchors != null && toolUseId != null) DisposableEffect(anchors, toolUseId) { onDispose { anchors.cards.remove(toolUseId) } }
    val lit by animateFloatAsState(if (anchors != null && toolUseId != null && anchors.flash == toolUseId) 1f else 0f, tween(200, easing = CubicBezierEasing(0f, 0f, 0.58f, 1f)), label = "flash")
    val failed = status == Status.ERROR
    val ground = if (failed) tokens.error.opacity(0.07).color else tokens.panel2.color
    val edge = tokens.accent.opacity(0.6).mix(tokens.border, lit.toDouble())
    val statusColor = when (status) {
        Status.RUNNING -> tokens.accent
        Status.DONE -> tokens.text2
        Status.ERROR -> tokens.error
        Status.STOPPED, Status.NO_RESULT -> tokens.warning
    }.color
    Column(
        modifier
            .fillMaxWidth()
            .then(if (anchors != null && toolUseId != null) Modifier.onGloballyPositioned { anchors.cards[toolUseId] = it } else Modifier)
            .clip(shape)
            .background(tokens.panel2.color)
            .background(ground)
            .cssBorder(edge.color, shape)
            .testTag("tool-line"),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .weight(1f)
                    .ppmClickable(pressedColor = tokens.text.opacity(0.04).color, hoverColor = tokens.text.opacity(0.04).color, onClick = onToggle)
                    .heightIn(min = 44.dp)
                    .padding(start = 12.dp, end = 10.dp)
                    .testTag("tool-line-head"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (style.lucide != null) PpmIcon(vector = style.lucide.vector, size = 15.dp, tint = tokens.text2.color) else PpmIcon(style.icon, 15.dp, tokens.text2.color)
                Box(Modifier.weight(1f)) { name() }
                if (meta.isNotEmpty()) {
                    // Capped, so that a long fact never takes the name, the status or the chevron.
                    Row(Modifier.widthIn(max = 160.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (m in meta) {
                            BasicText(
                                m.text,
                                (if (m.tag != null) Modifier.testTag(m.tag) else Modifier).weight(1f, fill = false),
                                style = metaText.copy(color = if (m.failed) tokens.error.color else statusColor),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Box(
                    Modifier
                        .size(15.dp)
                        .semantics { contentDescription = statusLabel(status) }
                        .testTag("tool-status-${status.name.lowercase()}"),
                ) {
                    when (status) {
                        Status.RUNNING -> PpmIcon(ProductIcon.Loader2, 15.dp, statusColor, spinning = true)
                        Status.DONE -> PpmIcon(ProductIcon.Check, 15.dp, statusColor)
                        Status.ERROR -> PpmIcon(ProductIcon.XCircle, 15.dp, statusColor)
                        Status.STOPPED -> PpmIcon(ProductIcon.Square, 15.dp, statusColor)
                        Status.NO_RESULT -> PpmIcon(ProductIcon.CircleHelp, 15.dp, statusColor)
                    }
                }
                PpmIcon(if (open) ProductIcon.ChevronDown else ProductIcon.ChevronRight, 12.dp, tokens.text3.color)
            }
            if (!mobile) actions()
        }
        if (error.isNotEmpty() && !open) {
            SelectionContainer {
                BasicText(
                    error,
                    Modifier.fillMaxWidth().padding(start = 35.dp, end = 12.dp, bottom = 8.dp).testTag(errorTag),
                    style = errorText.copy(color = tokens.error.color),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        // Under the words of the line; empty, it takes no height.
        if (mobile) Box(Modifier.padding(start = 27.dp)) { actions() }
        if (open) {
            Column(Modifier.fillMaxWidth().cssBorder(tokens.borderSoft.color, sides = CssSides.Top)) { body() }
        }
    }
}
