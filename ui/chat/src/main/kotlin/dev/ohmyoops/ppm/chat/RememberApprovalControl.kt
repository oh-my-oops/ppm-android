package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText

/** A card suggests remembering its kind after the user approved it this many times by hand (`REMEMBER_SUGGEST_AFTER`). */
const val REMEMBER_SUGGEST_AFTER = 3

/**
 * "Allow & remember" on an approval card (`RememberApprovalControl`): allows this request and makes
 * PPM approve the same kind by itself from then on, in this project. What "the same kind" is was
 * worked out by the server ([label]) and is said beside the button. After the user allowed the same
 * kind by hand often enough, the card [suggest]s it — and still remembers nothing until pressed.
 * The button is a button with text: 28 dp, 26 on a phone.
 */
@Composable
fun RememberApprovalControl(label: String, suggest: Boolean, enabled: Boolean, onRemember: () -> Unit, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val box = RoundedCornerShape(6.dp)
    Column(
        modifier
            .fillMaxWidth()
            .testTag(if (suggest) "remember-offer-suggest" else "remember-offer")
            .then(if (suggest) Modifier.background(tokens.accent.opacity(0.1).color, box) else Modifier)
            .cssBorder((if (suggest) tokens.accent.opacity(0.5) else tokens.border).color, box)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (suggest) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PpmIcon(ProductIcon.Lightbulb, 14.dp, tokens.accent.color, Modifier.padding(top = 1.dp))
                BasicText(
                    "You have allowed this $REMEMBER_SUGGEST_AFTER times. Remember it?",
                    style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.accent.color),
                )
            }
        }
        val line: @Composable (Modifier) -> Unit = { m ->
            BasicText(
                buildAnnotatedString {
                    append("Next time PPM approves this by itself, in this project: ")
                    withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.Medium)) { append(label) }
                },
                m,
                style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color),
            )
        }
        val button: @Composable () -> Unit = {
            val shape = RoundedCornerShape(999.dp)
            val ink = if (suggest) tokens.accentFg else tokens.success
            Row(
                Modifier
                    .height(if (mobile) 26.dp else 28.dp)
                    .then(if (suggest) Modifier.background(tokens.accent.color, shape) else Modifier.cssBorder(tokens.success.opacity(0.6).color, shape))
                    .ppmClickable(enabled = enabled, shape = shape, onClick = onRemember)
                    .alpha(if (enabled) 1f else 0.5f)
                    .padding(horizontal = if (mobile) 5.dp else 10.dp)
                    .testTag("remember-approval"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PpmIcon(ProductIcon.ShieldCheck, 14.dp, ink.color)
                BasicText("Allow & remember", style = ppmText(11.5f, FontWeight.Medium).copy(color = ink.color), maxLines = 1)
            }
        }
        // Stacked on a phone, side by side on a wider screen.
        if (mobile) {
            button()
            line(Modifier)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                button()
                line(Modifier.weight(1f))
            }
        }
    }
}
