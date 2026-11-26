package dev.ohmyoops.ppm.design

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.semantics.Role

/** Tailwind's `transition-colors`: 150 ms on `cubic-bezier(0.4, 0, 0.2, 1)`. */
val ColorsFade: FiniteAnimationSpec<Float> = tween(150, easing = FastOutSlowInEasing)

/** 0 to 1 as [on] turns true, and back, faded as `transition-colors` fades a change of look. */
@Composable
fun colorsFade(on: Boolean): Float = animateFloatAsState(if (on) 1f else 0f, ColorsFade, label = "colors").value

/** A mouse over one control: the [source] to give its clickable, and how far its hover look has faded in. */
class Hover(val source: MutableInteractionSource, val lit: Float)

/** A [Hover] for a control whose `hover:` fades in, or [instant] where the web's has no `transition-colors`. */
@Composable
fun rememberHover(enabled: Boolean = true, instant: Boolean = false): Hover {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val on = hovered && enabled
    return Hover(source, if (instant) (if (on) 1f else 0f) else colorsFade(on))
}

/**
 * A web ghost button for touch: what the web lights on hover (`hover:bg-surface`) is lit while
 * the finger is down. No ripple, as the web has none.
 *
 * [hoverColor] is the web's own `hover:bg-…` for a mouse over it, and only where the web has
 * one: Chrome on Android applies `hover:` once a mouse is connected, but never `can-hover:`,
 * which also asks for a fine primary pointer and a touch screen keeps that coarse. It fades in
 * as `transition-colors` fades it, or at once where the web's has none ([fade] false). [source]
 * lets the caller read the hover as well, for a `hover:text-…` ([rememberHover]).
 *
 * CSS `:hover` still matches a disabled button, so where the web gives its `disabled:` look no
 * `disabled:hover:` and no `pointer-events-none`, a mouse over it lights it all the same:
 * [hoverWhileDisabled].
 *
 * [litOnFocus] is for a control whose `focus:bg-…` is the `hover:bg-…` it has: [hoverColor] is lit
 * while it has the focus too (a keyboard's: a touch puts none on it), faded in as the hover is.
 */
@Composable
fun Modifier.ppmClickable(
    enabled: Boolean = true,
    pressedColor: Color = LocalPpmTokens.current.surfaceHover.color,
    hoverColor: Color = Color.Transparent,
    fade: Boolean = true,
    shape: Shape = RectangleShape,
    role: Role = Role.Button,
    onClickLabel: String? = null,
    source: MutableInteractionSource? = null,
    hoverWhileDisabled: Boolean = false,
    litOnFocus: Boolean = false,
    onClick: () -> Unit,
): Modifier {
    val own = remember { MutableInteractionSource() }
    val interactions = source ?: own
    val pressed by interactions.collectIsPressedAsState()
    val hovered by interactions.collectIsHoveredAsState()
    val hovers = enabled || hoverWhileDisabled
    // Only a control that lights on focus watches for it.
    val focused = litOnFocus && interactions.collectIsFocusedAsState().value
    val on = (hovered && hovers) || focused
    val lit = when {
        hoverColor.alpha == 0f -> 0f
        fade -> colorsFade(on)
        else -> if (on) 1f else 0f
    }
    val fill = when {
        pressed && enabled -> pressedColor
        !hovers -> Color.Transparent
        else -> hoverColor.copy(alpha = hoverColor.alpha * lit)
    }
    return background(fill, shape)
        .hoverable(interactions, hovers)
        .clickable(interactions, indication = null, enabled = enabled, onClickLabel = onClickLabel, role = role, onClick = onClick)
}

/**
 * CSS `filter: brightness([amount])` over everything drawn after it: each channel times [amount],
 * alpha untouched, the box drawn alone first as a filter draws it.
 */
fun Modifier.brightness(amount: Float): Modifier = drawWithContent {
    if (amount == 1f) {
        drawContent()
        return@drawWithContent
    }
    val paint = Paint().apply { colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToScale(amount, amount, amount, 1f) }) }
    drawIntoCanvas { canvas ->
        canvas.saveLayer(Rect(Offset.Zero, size), paint)
        drawContent()
        canvas.restore()
    }
}
