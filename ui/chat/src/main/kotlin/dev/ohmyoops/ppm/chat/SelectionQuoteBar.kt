package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.ChromeSelectionAreaState
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmShadow
import dev.ohmyoops.ppm.design.ppmText
import kotlin.math.roundToInt

/**
 * What a selection in a message can become (ppm/152, `selection-quote-toolbar.tsx`): Quote puts the
 * excerpt over the composer as a Reply; Ask on the side starts a `/btw` about it, null where the chat
 * cannot (not a Claude chat with a session, a draft on its way).
 */
class SelectionQuoteActions(val onQuote: (String) -> Unit, val onAskSide: ((String) -> Unit)?)

/** Provided by the chat; none leaves the bar out (an agent's window, the history window). */
val LocalSelectionQuote = compositionLocalOf<SelectionQuoteActions?> { null }

/**
 * Where the bar goes, in the area's px: above the selection on a tablet, below it on a phone, where
 * the system's own copy menu sits above. Kept inside the area (`toolbarPosition`).
 */
internal fun selectionBarPosition(rect: Rect, areaW: Float, areaH: Float, phone: Boolean, w: Float, h: Float, gap: Float): Pair<Float, Float> {
    var top = if (phone) rect.bottom + gap else rect.top - h - gap
    if (top < gap) top = rect.bottom + gap
    if (top + h > areaH - gap) top = maxOf(gap, rect.top - h - gap)
    val center = (rect.left + rect.right) / 2
    val left = minOf(maxOf(gap, center - w / 2), maxOf(gap, areaW - w - gap))
    return left to top
}

/** The bar itself, drawn by [dev.ohmyoops.ppm.design.ChromeSelectionArea] while something is selected. */
@Composable
internal fun SelectionQuoteBar(area: ChromeSelectionAreaState, actions: SelectionQuoteActions) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(8.dp)
    fun run(action: (String) -> Unit) {
        val text = area.selectedText?.trim()?.takeIf { it.isNotEmpty() } ?: return
        action(text)
        area.clear()
    }
    Row(
        Modifier
            .layout { measurable, constraints ->
                val p = measurable.measure(Constraints())
                val gap = 8.dp.toPx()
                val (x, y) = selectionBarPosition(area.selectionRect, constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), mobile, p.width.toFloat(), p.height.toFloat(), gap)
                area.barRect = Rect(x, y, x + p.width, y + p.height)
                layout(0, 0) { p.place(x.roundToInt(), y.roundToInt()) }
            }
            .ppmShadow(tokens.shadowFloat, shape)
            .clip(shape)
            .background(tokens.panel.color)
            .cssBorder(tokens.border.color, shape)
            .padding(2.dp)
            .semantics { contentDescription = "Selected text" }
            .testTag("selection-quote-bar"),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarButton(ProductIcon.RotateCcw, "Quote", "selection-quote") { run(actions.onQuote) }
        actions.onAskSide?.let { ask -> BarButton(ProductIcon.MessageSquare, "Ask on the side", "selection-ask-side") { run(ask) } }
    }
}

@Composable
private fun BarButton(icon: ProductIcon, label: String, tag: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .height(if (mobile) 32.dp else 28.dp)
            .clip(shape)
            .ppmClickable(shape = shape, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 8.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(icon, 14.dp, tokens.text.color)
        BasicText(label, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text.color), maxLines = 1)
    }
}
