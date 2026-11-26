package dev.ohmyoops.ppm.app.ui

import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Which ends of a horizontal scroller still hide content (`scrollEdges`, `use-scroll-edge-fades.ts`). */
internal data class ScrollEdges(val start: Boolean, val end: Boolean)

/** Below a pixel is rounding, not hidden content. */
internal fun scrollEdges(value: Int, maxValue: Int): ScrollEdges {
    if (maxValue <= 1) return ScrollEdges(start = false, end = false)
    return ScrollEdges(start = value > 1, end = value < maxValue - 1)
}

/**
 * The chat footer's chip row fading out at whichever end still hides chips (`.footer-chips`,
 * `data-fade-start` / `data-fade-end`): a [width] mask at that edge, eased in and out over 150 ms.
 * Put it before the row's `horizontalScroll`, so the mask sits on the scroller's own edges. The
 * chips' popovers are drawn in the footer's popover slot, outside this row, so they open whole.
 */
internal fun Modifier.scrollEdgeFades(state: ScrollState, width: Dp = 24.dp): Modifier = composed {
    val edges = scrollEdges(state.value, state.maxValue)
    val spec = if (LocalReducedMotion.current) snap<Dp>() else tween(150, easing = EaseOut)
    val start by animateDpAsState(if (edges.start) width else 0.dp, spec, label = "fade start")
    val end by animateDpAsState(if (edges.end) width else 0.dp, spec, label = "fade end")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val left = (if (rtl) end else start).toPx()
            val right = (if (rtl) start else end).toPx()
            if (left > 0f) {
                drawRect(
                    Brush.horizontalGradient(0f to Color.Transparent, 1f to Color.Black, startX = 0f, endX = left),
                    size = Size(left, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
            if (right > 0f) {
                drawRect(
                    Brush.horizontalGradient(0f to Color.Black, 1f to Color.Transparent, startX = size.width - right, endX = size.width),
                    topLeft = Offset(size.width - right, 0f),
                    size = Size(right, size.height),
                    blendMode = BlendMode.DstIn,
                )
            }
        }
}
