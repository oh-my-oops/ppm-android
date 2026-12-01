package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AiApprovedMark

/**
 * The chat's "AI-approved" marks by tool call id (`AiApprovedMarksContext`), from the greeting and
 * from live events. A tool card looks itself up here, so the mark stays after a history reload and
 * shows on a device that was not watching when the judge ran. Not static: only the cards read it.
 */
val LocalAiApprovedMarks = compositionLocalOf<Map<String, AiApprovedMark>> { emptyMap() }

/**
 * The small "AI-approved" mark under a tool card (`ai-approved-mark.tsx`): Smart's judge let this
 * call run without asking. Tapping it shows the judge's reason, and nothing else: its verdicts are
 * not rules the user made. `rounded-full border border-accent-2/30 bg-accent-2/10 h-6 (22 px on a
 * phone) px-2 text-[11px]`, under `flex-col items-start gap-1 pl-1 pt-0.5`.
 */
@Composable
fun AiApprovedMarkView(mark: AiApprovedMark, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    var open by remember(mark.requestId) { mutableStateOf(false) }
    val reason = mark.reason
    val shape = RoundedCornerShape(999.dp)
    val accent = tokens.accent2
    Column(
        modifier.padding(start = 4.dp, top = 2.dp).testTag("ai-approved-" + mark.requestId),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Row(
            Modifier
                .height(if (LocalPpmMobile.current) 22.dp else 24.dp)
                .clip(shape)
                .background(accent.opacity(0.1).color)
                .cssBorder(accent.opacity(0.3).color, shape)
                .ppmClickable(pressedColor = accent.opacity(0.15).color) { open = !open }
                .semantics {
                    role = Role.Button
                    contentDescription = "AI-approved"
                    stateDescription = if (open) "Expanded" else "Collapsed"
                }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PpmIcon(ProductIcon.Sparkles, 12.dp, accent.color)
            BasicText("AI-approved", style = ppmText(11f, FontWeight.Medium).copy(color = accent.color), maxLines = 1)
        }
        if (open && reason.isNotEmpty()) {
            BasicText(reason, Modifier.testTag("ai-approved-reason"), style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
        }
    }
}
