package dev.ohmyoops.ppm.app.ui.webbrowser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.rememberHover

/*
 * Button sizes of the browser's UI (`web-browser-button-styles.ts`, from the design guidelines'
 * Mobile-First rule 3): a button with text is 28 tall on a tablet and 26 on a phone, an icon
 * button 24 (at least 26 wide) and 22 (at least 22 wide). The web sets no 44 minimum here and no
 * invisible press area, and neither does this.
 */

internal enum class WbTone { PLAIN, PRIMARY, OUTLINE, DANGER }

/** `WB_ICON_BUTTON`: an icon-only toolbar button, its glyph 14. */
@Composable
internal fun WbIconButton(
    icon: ProductIcon,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
    content: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val phone = LocalPpmMobile.current
    val hover = rememberHover(enabled = enabled)
    Box(
        modifier
            .height(if (phone) 22.dp else 24.dp)
            .widthIn(min = if (phone) 22.dp else 26.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .semantics { contentDescription = label }
            .ppmClickable(enabled = enabled, pressedColor = tokens.panel2.color, hoverColor = tokens.panel2.color, shape = CircleShape, onClickLabel = label, source = hover.source, onClick = onClick)
            .padding(horizontal = if (phone) 4.dp else 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (content != null) content() else PpmIcon(icon, 14.dp, tint ?: (if (hover.lit > 0.5f) tokens.text else tokens.text2).color)
    }
}

/** `WB_TEXT_BUTTON` and its primary, outline and danger forms. */
@Composable
internal fun WbTextButton(
    label: String,
    modifier: Modifier = Modifier,
    tone: WbTone = WbTone.PLAIN,
    icon: ProductIcon? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val phone = LocalPpmMobile.current
    val hover = rememberHover(enabled = enabled)
    val fg = when (tone) {
        WbTone.PRIMARY -> Color.White
        WbTone.DANGER -> tokens.error.color
        WbTone.OUTLINE -> tokens.text.color
        WbTone.PLAIN -> tokens.text2.color
    }
    val bg = when (tone) {
        WbTone.PRIMARY -> tokens.accent.color
        else -> Color.Transparent
    }
    Row(
        modifier
            .height(if (phone) 26.dp else 28.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(bg)
            .then(if (tone == WbTone.OUTLINE) Modifier.cssBorder(tokens.border.color, CircleShape) else Modifier)
            .ppmClickable(
                enabled = enabled,
                pressedColor = if (tone == WbTone.PRIMARY) Color.Black.copy(alpha = 0.1f) else tokens.panel2.color,
                hoverColor = if (tone == WbTone.PRIMARY) Color.Black.copy(alpha = 0.1f) else tokens.panel2.color,
                shape = CircleShape,
                source = hover.source,
                onClick = onClick,
            )
            .padding(horizontal = if (phone) 5.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        icon?.let { PpmIcon(it, 14.dp, fg) }
        BasicText(label, style = ppmText(11.5f, FontWeight.Medium).copy(color = fg), maxLines = 1)
    }
}
