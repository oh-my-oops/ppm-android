package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.HardLimitHit

/** The two lines of [HardLimitBanner] (`approval-card.tsx`): which limits, then why and that it always asks. */
internal fun hardLimitLines(hits: List<HardLimitHit>): Pair<String, String> {
    val title = "Always asks: " + hits.joinToString(", ") { it.label }
    val tail = if (hits.any { it.category == "message" }) ", and is never remembered." else "."
    return title to hits.joinToString("; ") { it.reason } + ". This always asks, whatever the chat's mode" + tail
}

/**
 * Why a card asks whatever the chat's mode (`data-hard-limits` in `approval-card.tsx`): the Smart
 * hard limits the call hits, by name and reason. `rounded-md border border-error/40 bg-error/10
 * px-2.5 py-1.5 text-xs`.
 */
@Composable
internal fun HardLimitBanner(hits: List<HardLimitHit>) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    val (title, body) = hardLimitLines(hits)
    Column(
        Modifier
            .fillMaxWidth()
            .testTag("hard-limits")
            .background(tokens.error.opacity(0.1).color, shape)
            .cssBorder(tokens.error.opacity(0.4).color, shape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        BasicText(title, style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.error.color))
        BasicText(body, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
    }
}
