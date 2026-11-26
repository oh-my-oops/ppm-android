package dev.ohmyoops.ppm.app.ui.webbrowser

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.PpmTextField
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserServerMessage
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserTabInfo
import dev.ohmyoops.ppm.state.webbrowser.blockedReasonText
import dev.ohmyoops.ppm.state.webbrowser.webBrowserAddressText
import dev.ohmyoops.ppm.state.webbrowser.webBrowserAiLine
import dev.ohmyoops.ppm.state.webbrowser.webBrowserStatusLine
import dev.ohmyoops.ppm.state.webbrowser.webBrowserTabLabel

/** What the toolbar's buttons do (`ToolbarProps`). */
internal class WebBrowserToolbarActions(
    val navigate: (String) -> Unit = {},
    val back: () -> Unit = {},
    val forward: () -> Unit = {},
    val reload: () -> Unit = {},
    val stop: () -> Unit = {},
    val showInfo: () -> Unit = {},
    val showDownloads: () -> Unit = {},
    val showMenu: () -> Unit = {},
    val showTabs: () -> Unit = {},
    val keyboard: () -> Unit = {},
)

/**
 * Back / Forward / Reload, the address field, the "On host" chip, downloads and the menu
 * (`web-browser-toolbar.tsx`). A tablet puts it above the page; a phone puts it below, in the
 * thumb zone, with the tab count and a Keyboard button.
 */
@Composable
internal fun WebBrowserToolbar(
    tab: WebBrowserTabInfo?,
    latencyMs: Long?,
    downloads: Int,
    phone: Boolean,
    tabCount: Int,
    a: WebBrowserToolbarActions,
) {
    val tokens = LocalPpmTokens.current
    val nav: @Composable RowScope.() -> Unit = {
        WbIconButton(ProductIcon.ArrowLeft, "Back", enabled = tab?.canBack == true, onClick = a.back)
        WbIconButton(ProductIcon.ArrowRight, "Forward", enabled = tab?.canForward == true, onClick = a.forward)
        if (tab?.loading == true) WbIconButton(ProductIcon.X, "Stop loading", onClick = a.stop)
        else WbIconButton(ProductIcon.RotateCw, "Reload", onClick = a.reload)
    }
    val chip: @Composable () -> Unit = {
        WbTextButton(
            label = latencyMs?.let { "$it ms" } ?: "—",
            tone = WbTone.OUTLINE,
            modifier = Modifier.semantics { contentDescription = "Runs on the host machine — click for details" },
            leading = {
                Box(Modifier.size(6.dp).clip(CircleShape).background(tokens.success.color))
                PpmIcon(ProductIcon.Monitor, 14.dp, tokens.text2.color)
                if (!phone) BasicText("On host", style = ppmText(11.5f, FontWeight.Medium).copy(color = tokens.text2.color))
            },
            onClick = a.showInfo,
        )
    }
    val downloadsButton: @Composable () -> Unit = {
        Box {
            WbIconButton(ProductIcon.Download, "Downloads", onClick = a.showDownloads)
            if (downloads > 0) {
                Box(
                    Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).heightIn(min = 14.dp).widthIn(min = 14.dp)
                        .clip(CircleShape).background(tokens.accent.color).padding(horizontal = 2.dp),
                    contentAlignment = Alignment.Center,
                ) { BasicText("$downloads", style = ppmText(9f, lineHeight = 14f).copy(color = Color.White)) }
            }
        }
    }
    val menu: @Composable () -> Unit = { WbIconButton(ProductIcon.MoreHorizontal, "More", onClick = a.showMenu) }

    if (phone) {
        Column(
            Modifier.fillMaxWidth().cssBorder(tokens.border.color, sides = CssSides.Top).background(tokens.panel.color)
                .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                .semantics { contentDescription = "Browser" }
                .testTag("web-browser-toolbar"),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chip()
                AddressField(tab, Modifier.weight(1f), a.navigate)
                WbIconButton(ProductIcon.Globe, "Tabs", onClick = a.showTabs, content = {
                    Box(
                        Modifier.size(16.dp).cssBorder(tokens.text2.color, RoundedCornerShape(4.dp), width = 1.5.dp),
                        contentAlignment = Alignment.Center,
                    ) { BasicText("$tabCount", style = ppmText(10f, FontWeight.SemiBold, lineHeight = 10f).copy(color = tokens.text2.color)) }
                })
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                nav()
                WbIconButton(ProductIcon.Keyboard, "Keyboard", onClick = a.keyboard)
                downloadsButton()
                menu()
            }
        }
        return
    }
    Row(
        Modifier.fillMaxWidth().height(36.dp).cssBorder(tokens.border.color, sides = CssSides.Bottom).background(tokens.panel.color)
            .padding(horizontal = 8.dp)
            .semantics { contentDescription = "Browser" }
            .testTag("web-browser-toolbar"),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        nav()
        AddressField(tab, Modifier.weight(1f), a.navigate)
        chip()
        downloadsButton()
        menu()
    }
}

/** The address: the tab's URL until it is focused, then whatever is typed; Go opens it. */
@Composable
private fun AddressField(tab: WebBrowserTabInfo?, modifier: Modifier, navigate: (String) -> Unit) {
    val tokens = LocalPpmTokens.current
    val field = rememberTextFieldState(webBrowserAddressText(tab))
    var editing by remember { mutableStateOf(false) }
    val url = webBrowserAddressText(tab)
    LaunchedEffect(url, editing) { if (!editing) field.setTextAndPlaceCursorAtEnd(url) }
    val shape = CircleShape
    Row(
        modifier.height(28.dp).clip(shape).background(tokens.panel2.color).cssBorder(tokens.border.color, shape).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (tab?.url?.startsWith("https://") == true) PpmIcon(ProductIcon.Lock, 14.dp, tokens.text3.color)
        PpmTextField(
            field,
            "Search or type an address",
            Modifier.weight(1f).semantics { contentDescription = "Address" }.testTag("web-browser-address"),
            style = ppmText(13f, lineHeight = 18f),
            desktopStyle = ppmText(12f, lineHeight = 16f),
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Go,
            ),
            onKeyboardAction = {
                editing = false
                navigate(field.text.toString())
            },
            onFocusChanged = { focused ->
                if (focused && !editing) field.edit { selectAll() }
                editing = focused
            },
        )
    }
}

/** The browser's own tabs (`web-browser-tab-strip.tsx`): a strip on a tablet, a list in a sheet on a phone. */
@Composable
internal fun WebBrowserTabStrip(
    tabs: List<WebBrowserTabInfo>,
    activeTabId: String?,
    maxTabs: Int,
    vertical: Boolean,
    activate: (String) -> Unit,
    close: (String) -> Unit,
    new: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val full = tabs.size >= maxTabs
    val item: @Composable (WebBrowserTabInfo) -> Unit = { t ->
        val active = t.id == activeTabId
        val shape = RoundedCornerShape(6.dp)
        val label = webBrowserTabLabel(t)
        Row(
            Modifier
                .then(if (vertical) Modifier.fillMaxWidth().heightIn(min = 40.dp) else Modifier.height(28.dp).widthIn(max = 208.dp))
                .clip(shape)
                .background(if (active) tokens.panel.color else Color.Transparent)
                .then(if (active) Modifier.cssBorder(tokens.border.color, shape) else Modifier)
                .ppmClickable(pressedColor = tokens.panel2.color, hoverColor = tokens.panel2.color, shape = shape) { activate(t.id) }
                .semantics { selected = active }
                .testTag("web-browser-tab-${t.id}")
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (t.ai) PpmIcon(ProductIcon.Bot, 14.dp, tokens.accent2.color) else PpmIcon(ProductIcon.Globe, 14.dp, tokens.text3.color)
            BasicText(
                label,
                Modifier.weight(1f),
                style = ppmText(if (vertical) 14f else 12f).copy(color = (if (active) tokens.text else tokens.text2).color),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            WbIconButton(ProductIcon.X, "Close $label") { close(t.id) }
        }
    }
    val newTab: @Composable () -> Unit = {
        if (vertical) WbTextButton("New tab", icon = ProductIcon.Plus, enabled = !full, onClick = new)
        else WbIconButton(ProductIcon.Plus, if (full) "At most $maxTabs tabs (Settings → Web browser)" else "New tab", enabled = !full, onClick = new)
    }
    if (vertical) {
        Column(Modifier.fillMaxWidth().testTag("web-browser-tabs"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEach { item(it) }
            newTab()
        }
    } else {
        Row(
            Modifier.fillMaxWidth().height(36.dp).background(tokens.rail.color).cssBorder(tokens.border.color, sides = CssSides.Bottom)
                .horizontalScroll(rememberScrollState()).padding(start = 8.dp, end = 8.dp, top = 4.dp)
                .testTag("web-browser-tabs"),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { item(it) }
            newTab()
        }
    }
}

/** "RAM 1.0 GB · 2 tabs · stops after 10 min unused" and Stop (`web-browser-status-bar.tsx`); only while it runs. */
@Composable
internal fun WebBrowserStatusBar(running: Boolean, ramMB: Long?, tabCount: Int, idleStopAt: Long?, stop: () -> Unit) {
    if (!running) return
    val tokens = LocalPpmTokens.current
    Row(
        Modifier.fillMaxWidth().height(32.dp).cssBorder(tokens.border.color, sides = CssSides.Top).background(tokens.panel.color).padding(horizontal = 12.dp)
            .testTag("web-browser-status"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(
            webBrowserStatusLine(ramMB, tabCount, idleStopAt),
            Modifier.weight(1f),
            style = ppmText(12f, kind = FontKind.MONO).copy(color = tokens.text3.color),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        WbTextButton("Stop", tone = WbTone.DANGER, icon = ProductIcon.Power, onClick = stop)
    }
}

/** Which chat acts in the browser, and Take back / Let the AI continue (`WebBrowserAiBanner`). */
@Composable
internal fun WebBrowserAiBanner(ai: WebBrowserServerMessage.Ai?, takeBack: () -> Unit, giveBack: () -> Unit) {
    val line = webBrowserAiLine(ai) ?: return
    val tokens = LocalPpmTokens.current
    Row(
        Modifier.fillMaxWidth().background(tokens.accent2.opacity(0.15).color).cssBorder(tokens.border.color, sides = CssSides.Bottom)
            .padding(horizontal = 12.dp, vertical = 4.dp).testTag("web-browser-ai"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.Bot, 16.dp, tokens.accent2.color)
        BasicText(line, Modifier.weight(1f), style = ppmText(12f).copy(color = tokens.text.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (ai?.heldByUser == true) WbTextButton("Let the AI continue", tone = WbTone.OUTLINE, onClick = giveBack)
        else WbTextButton("Take back", tone = WbTone.PRIMARY, onClick = takeBack)
    }
}

/** "Blocked <url> — <why>" with Dismiss. */
@Composable
internal fun WebBrowserBlockedBar(blocked: WebBrowserServerMessage.Blocked?, dismiss: () -> Unit) {
    blocked ?: return
    val tokens = LocalPpmTokens.current
    Row(
        Modifier.fillMaxWidth().background(tokens.warning.opacity(0.15).color).cssBorder(tokens.border.color, sides = CssSides.Bottom)
            .padding(horizontal = 12.dp, vertical = 4.dp).testTag("web-browser-blocked"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(
            "Blocked ${blocked.url} — ${blockedReasonText(blocked.reason)}",
            Modifier.weight(1f),
            style = ppmText(12f).copy(color = tokens.text.color),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        WbTextButton("Dismiss", onClick = dismiss)
    }
}
