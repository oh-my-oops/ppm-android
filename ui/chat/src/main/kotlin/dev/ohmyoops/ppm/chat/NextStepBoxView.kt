package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.ClampedText
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.TruncatedText
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.NextStepBox

/**
 * The next-step box (ppm/155, `next-step-box.tsx`): under the last answer, the AI's short recap, the one
 * question it leaves the person, and one to three reply buttons, the first being its recommendation.
 * A button sends its label as the person's message; with a keyboard, Ctrl+Enter on an empty composer
 * presses the first one, which its hint says on a tablet. Typing anything else still works: the next
 * message, whatever it is, makes the server withdraw the box.
 *
 * `mx-2 mb-1.5 rounded-lg border bg-panel-2 px-3 py-2.5 md:mx-3`; chips are text controls (28 dp, 26 on a
 * phone, 44 dp touch target there) and wrap.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NextStepBoxView(box: NextStepBox, onReply: (String) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier
            .fillMaxWidth()
            .padding(start = if (mobile) 8.dp else 12.dp, end = if (mobile) 8.dp else 12.dp, bottom = 6.dp)
            .clip(shape)
            .background(tokens.panel2.color)
            .cssBorder(tokens.border.color, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("next-step-box"),
    ) {
        if (box.recap.isNotEmpty()) {
            ClampedText(
                AnnotatedString(box.recap),
                ppmText(12.5f, lineHeight = 12.5f * 1.375f).copy(color = tokens.text2.color),
                maxLines = if (mobile) 4 else 3,
                modifier = Modifier.padding(bottom = 6.dp).testTag("next-step-recap"),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
            PpmIcon(ProductIcon.Sparkles, 14.dp, tokens.accent.color, Modifier.padding(top = 2.dp))
            BasicText(
                box.ask,
                Modifier.semantics { heading() }.testTag("next-step-ask"),
                style = ppmText(13f, FontWeight.Medium, lineHeight = 13f * 1.375f).copy(color = tokens.text.color),
            )
        }
        FlowRow(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            box.replies.forEachIndexed { i, label ->
                ReplyChip(label, primary = i == 0, mobile = mobile, enabled = enabled, hint = i == 0 && !mobile, index = i) { onReply(label) }
            }
        }
    }
}

@Composable
private fun ReplyChip(label: String, primary: Boolean, mobile: Boolean, enabled: Boolean, hint: Boolean, index: Int, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(999.dp)
    val fg = if (primary) tokens.accentFg.color else tokens.text.color
    Row(
        Modifier
            .heightIn(min = if (mobile) 44.dp else 0.dp)
            .alpha(if (enabled) 1f else 0.5f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .height(if (mobile) 26.dp else 28.dp)
                .widthIn(max = 320.dp)
                .clip(shape)
                .background(if (primary) tokens.accent.color else tokens.bgSolid.color)
                .cssBorder(if (primary) tokens.accent.color else tokens.border.color, shape)
                .ppmClickable(
                    enabled = enabled,
                    pressedColor = if (primary) tokens.accent.opacity(0.9).color else tokens.surfaceHover.color,
                    shape = shape,
                    onClickLabel = label,
                    onClick = onClick,
                )
                .padding(horizontal = if (mobile) 10.dp else 12.dp)
                .testTag("next-step-reply-$index"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TruncatedText(AnnotatedString(label), ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = fg))
            if (hint) {
                BasicText("Ctrl↩", Modifier.alpha(0.75f), style = ppmText(10.5f, lineHeight = 14f).copy(color = fg))
            }
        }
    }
}
