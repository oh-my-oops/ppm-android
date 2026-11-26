package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.SessionCollabApprovalInput

private val xs = ppmText(12f, lineHeight = 16f)

/**
 * The body of a chat's ask to drive PPM's web browser (`kind: "browser"` in
 * `collab-approval-card.tsx`): the first page, what the AI can do there, and what allowing means.
 */
@Composable
internal fun CollabBrowserBody(input: SessionCollabApprovalInput.Browser) {
    val tokens = LocalPpmTokens.current
    input.url?.let { url ->
        BasicText(
            buildAnnotatedString {
                append("First page: ")
                withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(url) }
            },
            style = xs.copy(color = tokens.text.color),
        )
    }
    BasicText(
        "It opens pages, reads them, clicks and types on its own tab. You watch it in the Browser window and can take it back at any time.",
        style = xs.copy(color = tokens.text.color),
    )
    BasicText(
        "Sites that browser is signed in to are signed in for the AI too. Allow for this chat lasts until PPM restarts.",
        style = xs.copy(color = tokens.text3.color),
    )
}
