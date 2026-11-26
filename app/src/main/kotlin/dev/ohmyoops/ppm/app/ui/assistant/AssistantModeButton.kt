package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.settings.assistant.AsstConfirm
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/*
 * The Assistant window's quick switch between Full and Ask (`assistant-mode-button.tsx`); Settings →
 * PPM Assistant → General → Permissions holds the same setting. A word as well as an icon: "Full"
 * with a bolt, "Ask" with a hand. Going back to Ask is one press; going to Full asks first, as a
 * stray tap on a phone would otherwise switch every card off. The toast offers Undo either way.
 */

/** What switching to Full lets the Assistant do, shown before it is switched on (`FULL_MODE_CONFIRM`). */
const val FULL_MODE_CONFIRM = "In turns you start, the Assistant will message and open chats, change schedules, projects and git, edit files and run commands without asking. It reads other chats, logs and web pages, and text in them can try to steer it. Pushing, publishing, sending to other people, database writes (unless you tick a connection), the vault and your private folders still ask; turns PPM starts on its own (watch reports, the digest, restart news) never act. An Assistant chat already open takes this on at once for everything but file edits, and restarts for those the moment it is idle."
const val FULL_MODE_CONFIRM_TITLE = "Switch the Assistant to Full mode?"

/** The chip's label and description (`modeButtonLabel`). */
fun modeButtonLabel(mode: String): String = if (mode == "full") {
    "Full mode: the Assistant does what you ask without cards. Click to switch to Ask."
} else {
    "Ask mode: the Assistant shows a card before each change. Click to switch to Full."
}

private fun modeToast(mode: String) = if (mode == "full") "Full mode: the Assistant does what you ask without cards" else "Ask mode: the Assistant asks before each change"

private const val MODE_TOAST_NOTE = "Pushing, publishing, sending to other people and the vault always ask."

/** Saves [to] on [on] and says so, with Undo back to [from] (`useModeSwitch`'s `apply`). */
fun AppModel.applyAssistantMode(on: CoroutineScope, store: AssistantStore, from: String, to: String) {
    on.launch {
        val error = store.setPermissionMode(to)
        toast(
            if (error != null) {
                ErrorToastMessage("Could not change the mode", error)
            } else {
                ErrorToastMessage(
                    modeToast(to), MODE_TOAST_NOTE,
                    action = ErrorToastMessage.Action("Undo") { scope.launch { store.setPermissionMode(from) } },
                    kind = ErrorToastMessage.Kind.SUCCESS,
                )
            },
        )
    }
}

/** The chip in the Assistant's head: 28 dp on a tablet, 26 on a phone (the chip row's height). */
@Composable
fun AssistantModeHeadButton(model: AppModel, store: AssistantStore, mode: String?) {
    if (mode == null) return
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    var confirming by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val full = mode == "full"
    val label = modeButtonLabel(mode)
    val shape = RoundedCornerShape(999.dp)
    val ink = if (full) tokens.warning else tokens.text2
    Box(Modifier.testTag("assistant-mode-chip")) {
    Row(
        Modifier
            .height(if (mobile) 26.dp else 28.dp)
            .cssBorder(tokens.border.color, shape)
            .ppmClickable(shape = shape) { if (full) model.applyAssistantMode(scope, store, "full", "ask") else confirming = true }
            .semantics {
                contentDescription = label
                selected = full
            }
            .padding(horizontal = if (mobile) 5.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(if (full) ProductIcon.Zap else ProductIcon.Hand, 14.dp, ink.color)
        BasicText(if (full) "Full" else "Ask", style = ppmText(11.5f, FontWeight.Medium).copy(color = ink.color))
    }
    }
    if (confirming) {
        AsstConfirm(FULL_MODE_CONFIRM_TITLE, FULL_MODE_CONFIRM, "Use Full", onClose = { confirming = false }) {
            confirming = false
            model.applyAssistantMode(scope, store, "ask", "full")
        }
    }
}
