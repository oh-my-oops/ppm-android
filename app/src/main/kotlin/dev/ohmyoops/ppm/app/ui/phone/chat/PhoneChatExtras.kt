package dev.ohmyoops.ppm.app.ui.phone.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.app.ui.ContextMeterChip
import dev.ohmyoops.ppm.client.contextUsage
import dev.ohmyoops.ppm.design.kit.KitSpec
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.TruncatedText
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.app.ui.pressable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.TurnOptions
import dev.ohmyoops.ppm.state.ChatController
import dev.ohmyoops.ppm.state.ChatState

/**
 * The context meter in the phone's context row (`ContextMeterFace` + `ContextMeterPanel`), which
 * has no footer cluster: "Ctx 42%" once a Claude turn has reported it, its breakdown in a sheet,
 * and Compact now while the chat is connected and idle.
 */
@Composable
internal fun PhoneContextMeterChip(model: AppModel, tab: ChatTab, chat: ChatController?, state: ChatState) {
    ContextMeterChip(
        sessionId = tab.session?.id ?: state.sessionId,
        providerId = tab.providerId,
        contextPct = state.contextWindowPct,
        load = { id -> model.api?.contextUsage(tab.project, id) ?: error("Not connected") },
        onCompact = if (chat != null && state.connected && !state.isRunning) {
            { chat.send("/compact", TurnOptions(permissionMode = tab.permissionMode?.value)) }
        } else {
            null
        },
    )
}

/**
 * Claude's suggested next prompt as a tap (`prompt-suggestion-chip`), a pill over the composer with
 * a sparkle and the suggestion on one line; a 44 dp target around its 30 dp face.
 */
@Composable
internal fun PhonePromptSuggestionChip(suggestion: String, onTurnOff: (() -> Unit)? = null, onAccept: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(999.dp)
    // PPM's own suggestion: a long press opens a sheet with "Turn off suggestions" (`composer-suggestion-chip.tsx`).
    var menuOpen by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(KitSpec.MinTouchTarget)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Row(
            Modifier
                .height(30.dp)
                .clip(shape)
                .background(tokens.panel2.color)
                .cssBorder(tokens.border.color, shape)
                .then(
                    if (onTurnOff == null) {
                        Modifier.ppmClickable(pressedColor = tokens.surfaceHover.color, shape = shape, onClickLabel = "Use this suggestion", onClick = onAccept)
                    } else {
                        Modifier.pressable(pressedColor = tokens.surfaceHover.color, shape = shape, onLongClick = { menuOpen = true }, onClick = onAccept)
                    },
                )
                .padding(horizontal = 12.dp)
                .testTag("prompt-suggestion-chip"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PpmIcon(ProductIcon.Sparkles, 14.dp, tokens.text2.color)
            TruncatedText(AnnotatedString(suggestion), ppmText(13f, lineHeight = 18f).copy(color = tokens.text2.color))
        }
    }
    if (menuOpen && onTurnOff != null) {
        dev.ohmyoops.ppm.design.kit.Sheet(title = "Suggested next message", onDismiss = { menuOpen = false }, forceBottomSheet = true) {
            dev.ohmyoops.ppm.app.ui.SheetRow(
                label = "Turn off suggestions",
                onClick = {
                    menuOpen = false
                    onTurnOff()
                },
            )
        }
    }
}
