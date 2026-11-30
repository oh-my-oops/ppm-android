package dev.ohmyoops.ppm.app.ui.remotedesktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.remotedesktop.CLICK_FEEDBACK_MS
import dev.ohmyoops.ppm.state.remotedesktop.RD_CURSOR_SIZES
import dev.ohmyoops.ppm.state.remotedesktop.RdFraction
import dev.ohmyoops.ppm.state.remotedesktop.RdRect
import kotlin.math.roundToInt

/*
 * The phone viewer's touch extras (web `remote-desktop-mobile-toolbar.tsx`, `remote-desktop-mobile-view.tsx`,
 * `remote-desktop-mobile-settings.tsx`): the Right click chip, the ring where a right click landed,
 * the virtual cursor drawn at the chosen pointer size, and the Pointer size row.
 */

/** The phone's text-control height (`TEXT_CONTROL_HEIGHT` below `md`, design rule 3). */
internal val RD_PHONE_TEXT_CONTROL_HEIGHT = 26.dp

/** Where a right click just landed; [id] changes per click so the ring restarts on the same spot. */
internal data class RdClickFeedback(val at: RdFraction, val id: Int)

/** The key bar's sticky modifiers now held, read by the soft keyboard without recomposing anything. */
internal class RdStickyKeys {
    @Volatile
    var held: Set<String> = emptySet()

    /** A sticky Ctrl/Alt/Win is down: a letter typed on the soft keyboard becomes a chord. */
    fun comboHeld(): Boolean = held.any { it != "ShiftLeft" }
}

/**
 * The Right click chip above the toolbar row: on, the next one-finger tap right-clicks, and it
 * turns itself off once used. A chip rather than an eighth equal-width button: it is a state the
 * user turns on for one tap and watches, so it reads better labelled and lit.
 */
@Composable
internal fun RdRightClickChip(armed: Boolean, onToggle: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(percent = 50)
    val fg = if (armed) tokens.accentFg.color else Color.White.copy(alpha = 0.8f)
    Row(
        Modifier
            .height(RD_PHONE_TEXT_CONTROL_HEIGHT)
            .clip(shape)
            .background(if (armed) tokens.accent.color else Color.Transparent)
            // Ahead of the border, which insets what follows: the border is part of the button (as
            // in CSS), and the node reports the chip's full 26 dp.
            .ppmClickable(shape = shape, pressedColor = Color.White.copy(alpha = 0.10f), onClick = onToggle)
            .testTag("remote-desktop-right-click-button")
            .cssBorder(if (armed) tokens.accent.color else Color.White.copy(alpha = 0.2f), shape)
            .semantics { stateDescription = if (armed) "On" else "Off"; selected = armed }
            .padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(ProductIcon.MousePointerClick, 14.dp, fg)
        BasicText(
            if (armed) "Next tap right-clicks" else "Right click",
            style = ppmText(11.5f, lineHeight = 15f).copy(color = fg),
            maxLines = 1,
        )
    }
}

/**
 * The virtual cursor (Mouse mode), drawn inside the zoomed stage at [cursor] over the letterboxed
 * picture [videoRect] and counter-scaled by 1/zoom so it keeps [sizeDp] on screen. Every moving
 * value is read in a layout or draw lambda, so a drag repositions it without recomposing.
 */
@Composable
internal fun RdVirtualCursorMarker(
    cursor: () -> RdFraction,
    videoRect: () -> RdRect,
    zoom: () -> Double,
    sizeDp: Int,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val halfPx = with(LocalDensity.current) { (sizeDp.dp.toPx() / 2f).roundToInt() }
    Box(
        modifier
            .offset {
                val c = cursor()
                val r = videoRect()
                IntOffset(
                    (r.left + c.xFrac * r.width).roundToInt() - halfPx,
                    (r.top + c.yFrac * r.height).roundToInt() - halfPx,
                )
            }
            .graphicsLayer {
                val s = (1.0 / zoom().coerceAtLeast(0.01)).toFloat()
                scaleX = s
                scaleY = s
            }
            .size(sizeDp.dp)
            .testTag("remote-desktop-virtual-cursor")
            .clip(CircleShape)
            .background(tokens.accent.color)
            .cssBorder(Color.White, CircleShape, width = 2.dp),
    )
}

private val EASE_OUT = CubicBezierEasing(0f, 0f, 0.58f, 1f)

/**
 * A ring where a right click landed (long press, two-finger tap, armed button): it grows and fades
 * over [CLICK_FEEDBACK_MS], then [onDone] removes it. Inside the zoomed stage, so it is
 * counter-scaled by 1/zoom like the cursor; the animation is read in the draw phase only.
 */
@Composable
internal fun RdClickFeedbackRing(
    feedback: RdClickFeedback,
    videoRect: () -> RdRect,
    zoom: () -> Double,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val progress = remember(feedback.id) { Animatable(0f) }
    LaunchedEffect(feedback.id) {
        progress.animateTo(1f, tween(CLICK_FEEDBACK_MS.toInt(), easing = EASE_OUT))
        onDone()
    }
    val halfPx = with(LocalDensity.current) { (36.dp.toPx() / 2f).roundToInt() }
    Box(
        modifier
            .offset {
                val r = videoRect()
                IntOffset(
                    (r.left + feedback.at.xFrac * r.width).roundToInt() - halfPx,
                    (r.top + feedback.at.yFrac * r.height).roundToInt() - halfPx,
                )
            }
            .graphicsLayer {
                val p = progress.value
                val s = ((1.0 / zoom().coerceAtLeast(0.01)) * (0.5 + 0.65 * p)).toFloat()
                scaleX = s
                scaleY = s
                alpha = 1f - p
            }
            .size(36.dp)
            .testTag("remote-desktop-click-feedback")
            .clip(CircleShape)
            .background(tokens.accent.opacity(0.2).color)
            .cssBorder(tokens.accent.color, CircleShape, width = 2.dp),
    )
}

/** "Pointer size (Mouse mode)": Small, Medium, Large, remembered per device. */
@Composable
internal fun RdPointerSizeRow(size: String, onSetSize: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("remote-desktop-mobile-cursor-size"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            "Pointer size (Mouse mode)",
            Modifier.weight(1f),
            style = ppmText(12f, lineHeight = 16f).copy(color = Color.White.copy(alpha = 0.85f)),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((id, label) in RD_CURSOR_SIZES) {
                val on = size == id
                val shape = RoundedCornerShape(percent = 50)
                Box(
                    Modifier
                        .height(RD_PHONE_TEXT_CONTROL_HEIGHT)
                        .clip(shape)
                        .background(Color.White.copy(alpha = if (on) 0.25f else 0.10f))
                        .ppmClickable(
                            shape = shape,
                            pressedColor = Color.White.copy(alpha = 0.20f),
                            role = Role.RadioButton,
                        ) { onSetSize(id) }
                        .semantics { selected = on }
                        .padding(horizontal = 7.dp)
                        .testTag("remote-desktop-mobile-cursor-size-$id"),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        label,
                        style = ppmText(11.5f, lineHeight = 15f)
                            .copy(color = if (on) Color.White else Color.White.copy(alpha = 0.7f)),
                    )
                }
            }
        }
    }
}
