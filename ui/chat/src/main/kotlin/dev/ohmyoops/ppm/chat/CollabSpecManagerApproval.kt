package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.SessionCollabApprovalInput

private val xs = ppmText(12f, lineHeight = 16f)

/** The card's heading (`heading` in collab-approval-card.tsx). */
internal fun specManagerHeading(input: SessionCollabApprovalInput.SpecManager): String =
    "The manager chat asks to manage specs in ${input.projectName}"

/**
 * The body of a manager chat's ask to manage its project's specs (`kind: "spec_manager"` in
 * `collab-approval-card.tsx`): what it could then do, the one consequence to weigh, and where the
 * right is taken back.
 */
@Composable
internal fun CollabSpecManagerBody() {
    val tokens = LocalPpmTokens.current
    BasicText(
        "It could then do everything you can do in the Spec pane for this project's specs: approve or request changes to each document, " +
            "run a task or Run all, reset a task, stop a run, check the suite and switch Thorough TDD.",
        style = xs.copy(color = tokens.text.color),
    )
    BasicText(
        "Resetting a task in Thorough unlocks its locked tests, so the task's chat can change them.",
        style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.warning.color),
    )
    BasicText(
        "Allow lasts until you revoke it in Settings → PPM Assistant, where every action it takes is listed.",
        style = xs.copy(color = tokens.text3.color),
    )
}
