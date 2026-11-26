package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.tablet.Edge
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTheme
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.Rgba
import dev.ohmyoops.ppm.app.ui.tablet.edge
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import java.text.NumberFormat

/** Tailwind's `amber-600` and `amber-400`, as Chrome draws their `oklch()` in sRGB. */
private val AMBER_600 = Rgba(225.0 / 255, 113.0 / 255, 0.0, 1.0)
private val AMBER_400 = Rgba(1.0, 185.0 / 255, 0.0, 1.0)

/** The notice's sentence (`CommandPaletteTruncatedNotice`), the count in the reader's own grouping. */
internal fun paletteTruncatedText(count: Int): String =
    "File list cut at ${NumberFormat.getIntegerInstance().format(count)} entries — some files will not be found here."

internal const val PALETTE_TRUNCATED_LINK = "Exclude large folders in this project's File Filters"

/**
 * The palette's notice that the server stopped listing the project at its entry cap (861f1c946):
 * files past it are in neither the list nor search, and nothing else on screen says so — a search
 * for one of them simply comes back empty. Points at the place to fix it, the project's file
 * filters. Inline with the sentence on a tablet; a whole 44 dp row to tap on a phone.
 */
@Composable
internal fun PaletteTruncatedNotice(count: Int, onOpenFilters: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val dark = LocalPpmTheme.current.isDark
    val style = ppmText(11f, lineHeight = 13.75f).copy(color = tokens.text2.color)
    Row(
        Modifier
            .fillMaxWidth()
            .background(AMBER_500.opacity(0.1).color)
            .edge(Edge.Bottom, tokens.border.opacity(0.5).color)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("palette-truncated-notice"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.TriangleAlert, 14.dp, (if (dark) AMBER_400 else AMBER_600).color, Modifier.padding(top = 2.dp))
        if (mobile) {
            Column(Modifier.weight(1f)) {
                BasicText(paletteTruncatedText(count), style = style)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .ppmClickable(pressedColor = Color.Transparent, onClickLabel = PALETTE_TRUNCATED_LINK, onClick = onOpenFilters)
                        .testTag("palette-truncated-filters"),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicText(PALETTE_TRUNCATED_LINK, style = style.copy(color = tokens.accent.color))
                }
            }
        } else {
            val text = buildAnnotatedString {
                append(paletteTruncatedText(count))
                append(" ")
                withLink(
                    LinkAnnotation.Clickable(
                        "file-filters",
                        TextLinkStyles(
                            style = SpanStyle(color = tokens.accent.color),
                            hoveredStyle = SpanStyle(color = tokens.accent.color, textDecoration = TextDecoration.Underline),
                        ),
                    ) { onOpenFilters() },
                ) { append(PALETTE_TRUNCATED_LINK) }
            }
            BasicText(text, Modifier.weight(1f).testTag("palette-truncated-filters"), style = style)
        }
    }
}
