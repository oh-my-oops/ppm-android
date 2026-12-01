package dev.ohmyoops.ppm.app.ui.settings.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.PpmSwitch
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText

/*
 * Two pieces of Settings → PPM Assistant → Manager chats (58c315db3, 40662c916): the switch that
 * decides whether every rule change an AI makes waits for the user, and the outlined text button
 * the pane's Edit template / Edit / Assign / create use, at the standard text-button height
 * (28 dp, 26 dp on a phone) rather than a 44 dp minimum.
 */

const val RULES_APPROVAL_LABEL = "AI rule changes wait for my approval"
const val RULES_APPROVAL_ON =
    "Every change an AI makes to rules (a manager's rules file, an agent's layers, a new agent's first rules) waits for you on a card, here and on Telegram. Nothing changes until you approve it."
const val RULES_APPROVAL_OFF =
    "Off: PPM judges each change itself. With the agent team on, a change is in force at once and you get a note; only a new line that orders an action in rules other chats read waits for you."

/** The pane's template note: the switch below it now decides whether a manager's changes wait. */
const val MANAGER_TEMPLATE_NOTE =
    "Copied into .ppm/manager.md when a project gets a manager chat. The manager may propose changes to its rules; the switch below decides whether they wait for you."

/** "AI rule changes wait for my approval": on until the row says otherwise; [on] null while the settings load. */
@Composable
internal fun RulesApprovalLine(on: Boolean?, busy: Boolean, onChange: (Boolean) -> Unit) {
    Box(Modifier.testTag("assistant-rules-approval")) {
        AsstLine(RULES_APPROVAL_LABEL, if (on == false) RULES_APPROVAL_OFF else RULES_APPROVAL_ON) {
            Box(Modifier.testTag("assistant-rules-approval-switch")) {
                PpmSwitch(on != false, onChange, enabled = on != null && !busy)
            }
        }
    }
}

/** An outlined text button at the app's standard text-button height (`TEXT_BUTTON`). */
@Composable
internal fun ManagerTextButton(
    label: String,
    modifier: Modifier = Modifier,
    icon: ProductIcon? = null,
    enabled: Boolean = true,
    onClickLabel: String? = null,
    onClick: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier
            .height(if (mobile) 26.dp else 28.dp)
            .clip(shape)
            .background(tokens.panel.color)
            .cssBorder(tokens.border.color, shape)
            .ppmClickable(enabled = enabled, shape = shape, onClickLabel = onClickLabel ?: label, onClick = onClick)
            .alpha(if (enabled) 1f else 0.5f)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) PpmIcon(icon, 14.dp, tokens.text.color)
        BasicText(label, style = ppmText(12f, FontWeight.Medium).copy(color = tokens.text.color), maxLines = 1)
    }
}
