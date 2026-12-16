package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmShadow
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.webTitle
import dev.ohmyoops.ppm.state.ChatFind
import dev.ohmyoops.ppm.state.ChatState
import kotlinx.coroutines.delay

/**
 * Find in chat (ppm/152, `chat-find-bar.tsx`): ··· → Find in chat, or Ctrl+F in the composer, opens
 * a bar over the transcript. Enter and Shift+Enter step through the matches, each bringing the message
 * that holds it on screen; Escape or × closes it. Only the loaded messages are searched; when older
 * ones exist the bar offers to load them.
 */
@Composable
internal fun ChatFindBar(model: AppModel, tab: ChatTab, state: ChatState, onLoadEarlier: () -> Unit, modifier: Modifier = Modifier) {
    var open by remember(tab.tabId) { mutableStateOf(false) }
    val query = remember(tab.tabId) { TextFieldState() }
    val focus = remember { FocusRequester() }
    var focusTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(tab.findSignal) {
        if (tab.findSignal > 0) {
            open = true
            focusTick++
        }
    }
    LaunchedEffect(focusTick) {
        if (focusTick == 0) return@LaunchedEffect
        // Once the bar is on screen: focusing before the field exists leaves it open with no caret.
        delay(16)
        runCatching { focus.requestFocus() }
        query.edit { selectAll() }
    }
    if (!open) return
    // Search as you type, a beat after the last key; new messages search again, keeping the place.
    var typed by remember { mutableStateOf("") }
    LaunchedEffect(query) {
        snapshotFlow { query.text.toString() }.collect {
            delay(120)
            typed = it
        }
    }
    val found = remember(typed, state.items) { ChatFind.matches(state.items, typed) }
    var index by remember { mutableIntStateOf(-1) }
    LaunchedEffect(typed) { index = if (found.isEmpty()) -1 else 0 }
    LaunchedEffect(found.size) { index = if (found.isEmpty()) -1 else index.coerceIn(0, found.lastIndex) }
    val sessionId = tab.session?.id ?: state.sessionId
    LaunchedEffect(index, found) {
        val id = found.getOrNull(index) ?: return@LaunchedEffect
        if (sessionId != null) model.jumpToMessage(sessionId, id)
    }
    val close = {
        open = false
        query.clearText()
        typed = ""
    }
    val step = { d: Int -> index = ChatFind.stepIndex(index, found.size, d) }

    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(8.dp)
    Box(modifier.fillMaxWidth().padding(start = if (mobile) 8.dp else 12.dp, end = if (mobile) 8.dp else 12.dp, top = 8.dp), contentAlignment = Alignment.TopEnd) {
        Column(
            (if (mobile) Modifier.fillMaxWidth() else Modifier.widthIn(max = 320.dp))
                .ppmShadow(tokens.shadowFloat, shape)
                .clip(shape)
                .background(tokens.panel.color)
                .cssBorder(tokens.border.color, shape)
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag("chat-find-bar"),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PpmIcon(ProductIcon.Search, 14.dp, tokens.text3.color)
                PpmTextField(
                    query,
                    placeholder = "Find in chat",
                    modifier = Modifier
                        .weight(1f)
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.Enter, Key.NumPadEnter -> { step(if (e.isShiftPressed) -1 else 1); true }
                                Key.Escape -> { close(); true }
                                else -> false
                            }
                        }
                        .testTag("chat-find-input"),
                    style = ppmText(14f, lineHeight = 20f),
                    focusRequester = focus,
                )
                if (typed.isNotBlank()) {
                    BasicText(
                        ChatFind.countLabel(index, found.size, found.size >= ChatFind.MAX_MATCHES),
                        Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("chat-find-count"),
                        style = ppmText(11f, lineHeight = 16f).copy(color = tokens.text3.color, fontFeatureSettings = "tnum"),
                    )
                }
                FindIconButton(ProductIcon.ChevronUp, "Previous match", "Previous match (Shift+Enter)", found.isNotEmpty(), "chat-find-prev") { step(-1) }
                FindIconButton(ProductIcon.ChevronDown, "Next match", "Next match (Enter)", found.isNotEmpty(), "chat-find-next") { step(1) }
                FindIconButton(ProductIcon.X, "Close find", "Close (Esc)", true, "chat-find-close", close)
            }
            if (state.hasEarlier) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    BasicText("Searches the messages loaded here.", style = small(tokens.text3.color))
                    BasicText(
                        "Load earlier messages",
                        Modifier.ppmClickable(onClick = onLoadEarlier).testTag("chat-find-load-earlier"),
                        style = small(tokens.accent.color),
                    )
                }
            }
        }
    }
}

private fun small(color: androidx.compose.ui.graphics.Color): TextStyle = ppmText(11f, lineHeight = 16f).copy(color = color)

@Composable
private fun FindIconButton(icon: ProductIcon, label: String, title: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(4.dp)
    Box(
        Modifier
            .size(if (mobile) 32.dp else 24.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .ppmClickable(enabled = enabled, shape = shape, onClickLabel = label, onClick = onClick)
            .webTitle(title)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        PpmIcon(icon, 14.dp, tokens.text3.color)
    }
}
