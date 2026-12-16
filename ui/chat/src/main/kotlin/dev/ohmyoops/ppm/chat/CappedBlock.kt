package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.cssScrollY
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import java.util.Locale

/** A fact this long, or on several lines (a description), gets a few lines of its own and expands (`LONG_FACT_CHARS`). */
const val LONG_FACT_CHARS = 160

/** "Show all 152 lines" when the text has several lines, else "Show all" (`showAllLabel`). */
fun showAllLabel(text: String?): String {
    val lines = if (text.isNullOrEmpty()) 0 else text.removeSuffix("\n").split("\n").size
    return if (lines > 1) "Show all " + String.format(Locale.US, "%,d", lines) + " lines" else "Show all"
}

/**
 * A long text with a height of its own (`CappedBlock` in approval-card-long-content.tsx): held to
 * [cap] and scrolling inside until the reader asks for all of it, then at its full height in the
 * card. Nothing is cut: a capped text still scrolls to its last line, and the whole of it is one
 * press away. The button only appears when the text is taller than the cap. [style] is the box's
 * own look (background, border), drawn inside the cap. [text] re-arms the cap when it changes and
 * counts the lines for the button.
 */
@Composable
internal fun CappedBlock(
    text: String?,
    cap: Dp,
    style: Modifier = Modifier,
    tag: String = "capped-block",
    content: @Composable () -> Unit,
) {
    var open by remember(text) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    // Before the first layout a scroll state's maxValue is Int.MAX_VALUE; only a measured overflow counts.
    val overflows = !open && scroll.maxValue in 1 until Int.MAX_VALUE
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (open) Modifier else Modifier.heightIn(max = cap))
                .then(style)
                .then(if (open) Modifier else Modifier.cssScrollY(scroll))
                .testTag(tag + if (open) "-open" else "-capped"),
        ) { content() }
        if (overflows || open) CappedBlockToggle(if (open) "Collapse" else showAllLabel(text), tag) { open = !open }
    }
}

/** The toggle under a capped block (`TEXT_BUTTON border border-border font-medium text-text-secondary`). */
@Composable
private fun CappedBlockToggle(label: String, tag: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(999.dp)
    val mobile = LocalPpmMobile.current
    Box(
        Modifier
            .height(if (mobile) 26.dp else 28.dp)
            .clip(shape)
            .cssBorder(tokens.border.color, shape)
            .ppmClickable(hoverColor = tokens.panel2.color, onClick = onClick)
            .padding(horizontal = if (mobile) 5.dp else 10.dp)
            .testTag("$tag-toggle"),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = ppmText(11.5f, FontWeight.Medium).copy(color = tokens.text2.color), maxLines = 1)
    }
}
