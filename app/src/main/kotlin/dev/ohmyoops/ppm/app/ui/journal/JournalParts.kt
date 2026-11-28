package dev.ohmyoops.ppm.app.ui.journal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText

/** The web's button variants the Journal uses. */
internal enum class JournalButtonStyle { PRIMARY, OUTLINE, GHOST }

/** A button at the web's text-button size (28 dp, 26 on a phone): History, Edit, Save, Undo, Open. */
@Composable
internal fun JournalButton(
    label: String,
    icon: ProductIcon?,
    style: JournalButtonStyle,
    testTag: String,
    enabled: Boolean = true,
    spinning: Boolean = false,
    pressed: Boolean = false,
    description: String = label,
    onClick: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    val fg = when (style) {
        JournalButtonStyle.PRIMARY -> tokens.accentFg.color
        JournalButtonStyle.OUTLINE -> tokens.text.color
        JournalButtonStyle.GHOST -> if (pressed) tokens.text.color else tokens.text2.color
    }
    val bg = when {
        style == JournalButtonStyle.PRIMARY -> tokens.accent.color
        pressed -> tokens.surfaceHover.color
        else -> Color.Transparent
    }
    Row(
        Modifier
            .height(if (LocalPpmMobile.current) 26.dp else 28.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(shape)
            .background(bg, shape)
            .cssBorder(if (style == JournalButtonStyle.OUTLINE) tokens.border.color else Color.Transparent, shape)
            .ppmClickable(enabled = enabled, shape = shape, role = Role.Button, onClickLabel = description, onClick = onClick)
            .padding(horizontal = 8.dp)
            .semantics { contentDescription = description }
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        icon?.let { PpmIcon(it, 14.dp, fg, spinning = spinning) }
        BasicText(label, style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = fg), maxLines = 1)
    }
}

/** An icon-only button: previous and next day, back to the days, close the history. */
@Composable
internal fun JournalIconButton(
    icon: ProductIcon,
    description: String,
    testTag: String,
    enabled: Boolean = true,
    size: Dp = if (LocalPpmMobile.current) 44.dp else 28.dp,
    onClick: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .ppmClickable(enabled = enabled, shape = shape, role = Role.Button, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description }
            .testTag(testTag),
        contentAlignment = Alignment.Center,
    ) {
        PpmIcon(icon, 16.dp, tokens.text3.color)
    }
}

/** A line of grey text: an empty list, an empty day. */
@Composable
internal fun JournalNote(text: String, testTag: String, modifier: Modifier = Modifier, center: Boolean = false) {
    val tokens = LocalPpmTokens.current
    BasicText(
        text,
        style = ppmText(if (center) 13f else 12f, lineHeight = if (center) 18f else 16f).copy(
            color = tokens.text3.color,
            textAlign = if (center) TextAlign.Center else TextAlign.Start,
        ),
        modifier = modifier.fillMaxWidth().testTag(testTag),
    )
}

/** A load error, in the error colour. */
@Composable
internal fun JournalError(text: String, testTag: String, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    BasicText(text, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.error.color), modifier = modifier.fillMaxWidth().testTag(testTag))
}

/** A month's heading in a list of days: "NOVEMBER 2026". */
@Composable
internal fun JournalMonthHeading(title: String, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    BasicText(
        title.uppercase(),
        style = ppmText(10.5f, FontWeight.SemiBold, lineHeight = 14f).copy(color = tokens.text3.color, letterSpacing = 0.5.sp),
        modifier = modifier,
    )
}
