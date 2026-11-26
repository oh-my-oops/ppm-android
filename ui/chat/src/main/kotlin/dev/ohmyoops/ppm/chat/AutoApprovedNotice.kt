package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicText
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmText

/** Opens Settings at a category (`openSettings`); none where the chat cannot, and its links are not offered. */
val LocalOpenSettings = staticCompositionLocalOf<((String) -> Unit)?> { null }

/**
 * The one line a chat shows where a remembered rule approved a request in place of a card
 * (`AutoApprovedNotice`), so the user always sees what ran without being asked, and can review the
 * rules from there.
 */
@Composable
fun AutoApprovedNotice(label: String, ruleId: String) {
    val tokens = LocalPpmTokens.current
    val open = LocalOpenSettings.current
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).testTag("auto-approved-notice-$ruleId"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PpmIcon(ProductIcon.ShieldCheck, 14.dp, tokens.success.color, Modifier.padding(top = 3.dp))
        BasicText(
            buildAnnotatedString {
                append("Approved by your rule: ")
                withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.Medium)) { append(label) }
                append(".")
                if (open != null) {
                    append(" ")
                    withLink(
                        LinkAnnotation.Clickable(
                            "review-rules",
                            TextLinkStyles(SpanStyle(color = tokens.accent.color, fontWeight = FontWeight.Medium)),
                        ) { open("approvals") },
                    ) { append("Review rules") }
                }
            },
            Modifier.weight(1f),
            style = ppmText(13f, lineHeight = 19.5f).copy(color = tokens.text2.color),
        )
    }
}
