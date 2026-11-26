package dev.ohmyoops.ppm.app.ui.webbrowser

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.BottomSheet
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmShadow
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserServerMessage
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserScreen
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserViewState
import dev.ohmyoops.ppm.state.webbrowser.webBrowserDownloadLine

/** Which panel the toolbar opened (`PanelKind`). */
internal enum class WbPanel { INFO, DOWNLOADS, MENU, TABS }

/** What covers the picture when there is no page to show (`WebBrowserStateScreen`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BoxScope.WebBrowserStateScreen(
    screen: WebBrowserScreen?,
    reconnect: () -> Unit,
    start: () -> Unit,
    takeover: () -> Unit,
    openSettings: () -> Unit,
) {
    screen ?: return
    val tokens = LocalPpmTokens.current
    val (icon, title, body) = when (screen) {
        is WebBrowserScreen.Failed -> Triple(ProductIcon.AlertTriangle, screen.title, screen.body)
        is WebBrowserScreen.Disconnected -> Triple(ProductIcon.Globe, "Disconnected from the browser", screen.body)
        WebBrowserScreen.Starting -> Triple(ProductIcon.Loader2, "Starting the browser on the host…", null)
        is WebBrowserScreen.Stopped -> Triple(
            ProductIcon.Power,
            if (screen.crashed) "The browser closed unexpectedly" else "The browser was stopped",
            screen.body,
        )
        WebBrowserScreen.ElsewhereInUse -> Triple(ProductIcon.Monitor, "In use on another device", "Only one device controls the browser at a time.")
    }
    Column(
        Modifier.matchParentSize().background(tokens.bgSolid.color)
            // The picture below must not get the taps meant for this screen.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(24.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("web-browser-screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PpmIcon(icon, 32.dp, tokens.text3.color)
        BasicText(title, style = ppmText(14f, FontWeight.Medium).copy(color = tokens.text.color, textAlign = TextAlign.Center))
        if (!body.isNullOrEmpty()) {
            BasicText(
                body,
                Modifier.widthIn(max = 448.dp),
                style = ppmText(12f, lineHeight = 19.5f).copy(color = tokens.text2.color, textAlign = TextAlign.Center),
            )
        }
        val buttons: List<Triple<String, WbTone, () -> Unit>> = when (screen) {
            is WebBrowserScreen.Failed -> listOfNotNull(
                if (screen.offerSettings) Triple("Open Settings", WbTone.PRIMARY, openSettings) else null,
                Triple("Try again", WbTone.OUTLINE, start),
            )
            is WebBrowserScreen.Disconnected -> listOf(Triple("Reconnect", WbTone.PRIMARY, reconnect))
            WebBrowserScreen.Starting -> emptyList()
            is WebBrowserScreen.Stopped -> listOf(Triple("Start again", WbTone.PRIMARY, start))
            WebBrowserScreen.ElsewhereInUse -> listOf(Triple("Use here", WbTone.PRIMARY, takeover))
        }
        if (buttons.isNotEmpty()) {
            FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
                buttons.forEach { (label, tone, run) -> WbTextButton(label, tone = tone, onClick = run) }
            }
        }
    }
}

private val PAGE_BLUE = Color(0xFF1A73E8)
private val PAGE_INK = Color(0xFF1F1F1F)
private val PAGE_GREY = Color(0xFF5F6368)

/**
 * A page's alert/confirm/prompt (`WebBrowserPageDialog`): drawn inside the browser, headed with the
 * page's origin and styled unlike PPM's own dialogs, so a page cannot pass for PPM asking.
 */
@Composable
internal fun BoxScope.WebBrowserPageDialog(dialog: WebBrowserServerMessage.Dialog, answer: (Boolean, String?) -> Unit) {
    val tokens = LocalPpmTokens.current
    val text = rememberTextFieldState(dialog.defaultText)
    val who = dialog.origin.ifEmpty { "This page" }
    Box(
        Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.3f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .padding(start = 16.dp, end = 16.dp, top = 40.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        val shape = RoundedCornerShape(6.dp)
        Column(
            Modifier.fillMaxWidth().widthIn(max = 384.dp).ppmShadow(tokens.shadowFloat, shape).clip(shape).background(Color.White)
                .cssBorder(tokens.text3.color, shape, width = 2.dp)
                .padding(16.dp)
                .semantics { contentDescription = "$who says" }
                .testTag("web-browser-page-dialog"),
        ) {
            BasicText("$who says:", Modifier.padding(bottom = 4.dp), style = ppmText(12f, FontWeight.SemiBold).copy(color = PAGE_GREY))
            BasicText(
                if (dialog.kind == "beforeunload") "Leave this page? Changes you made may not be saved." else dialog.message,
                style = ppmText(14f).copy(color = PAGE_INK),
            )
            if (dialog.kind == "prompt") {
                Box(
                    Modifier.padding(top = 12.dp).fillMaxWidth().cssBorder(Color(0xFFDADCE0), RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    // The page's own colours, whatever PPM's theme: PPM's text field would draw light text on white.
                    BasicTextField(
                        text,
                        Modifier.fillMaxWidth().testTag("web-browser-page-dialog-input"),
                        textStyle = ppmText(14f, lineHeight = 20f).copy(color = PAGE_INK),
                        cursorBrush = SolidColor(PAGE_BLUE),
                        lineLimits = TextFieldLineLimits.SingleLine,
                    )
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                if (dialog.kind != "alert") PageButton("Cancel", false) { answer(false, null) }
                PageButton(if (dialog.kind == "beforeunload") "Leave" else "OK", true) {
                    answer(true, if (dialog.kind == "prompt") text.text.toString() else null)
                }
            }
        }
    }
}

@Composable
private fun PageButton(label: String, filled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.heightIn(min = 28.dp).clip(shape).background(if (filled) PAGE_BLUE else Color.Transparent)
            .ppmClickable(pressedColor = Color(0xFFF1F3F4), hoverColor = Color(0xFFF1F3F4), shape = shape, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) { BasicText(label, style = ppmText(11.5f, FontWeight.Medium).copy(color = if (filled) Color.White else PAGE_BLUE)) }
}

/** `PanelFrame`: a dropdown-sized card under the toolbar on a tablet, a bottom sheet on a phone. */
@Composable
internal fun BoxScope.WebBrowserPanelFrame(phone: Boolean, title: String?, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val tokens = LocalPpmTokens.current
    if (phone) {
        BottomSheet(onDismiss = close, modifier = Modifier.testTag("web-browser-panel")) {
            if (title != null) {
                BasicText(title, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp), style = ppmText(14f, FontWeight.SemiBold).copy(color = tokens.text.color))
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = content)
        }
        return
    }
    Box(Modifier.matchParentSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = close))
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.align(Alignment.TopEnd).padding(top = 44.dp, end = 8.dp).width(320.dp)
            .ppmShadow(tokens.shadowPanel, shape).clip(shape)
            .background(tokens.panel2.over(tokens.bgSolid).color).cssBorder(tokens.border.color, shape)
            .padding(8.dp)
            .testTag("web-browser-panel"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        if (title != null) BasicText(title, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 4.dp), style = ppmText(12f, FontWeight.SemiBold).copy(color = tokens.text2.color))
        content()
    }
}

/** `InfoPanel`: what "On host" means. */
@Composable
internal fun WebBrowserInfoPanel(s: WebBrowserViewState, latencyMs: Long?) {
    val tokens = LocalPpmTokens.current
    val style = ppmText(12f, lineHeight = 19.5f).copy(color = tokens.text2.color)
    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.Bold)) { append("Runs on the host, not on this device.") }
                append(" PPM shows the page as pictures and sends your mouse, keys and taps back.")
            },
            style = style,
        )
        BasicText(
            buildAnnotatedString {
                append("Round trip: ")
                withStyle(ppmText(12f, kind = FontKind.MONO).toSpanStyle()) { append(latencyMs?.let { "$it ms" } ?: "—") }
                s.ramMB?.takeIf { it > 0 }?.let { append(" · RAM $it MB") }
            },
            style = style,
        )
        BasicText("Its own profile: it does not share logins with your Chrome, nor with AI chats' Playwright.", style = style)
        BasicText(
            "It can open this machine's local services and devices on your network, if Settings allow it; PPM's own ports and cloud metadata addresses are always blocked.",
            style = style,
        )
    }
}

/** `DownloadsPanel`: what the page downloaded, each one saved onto this device with Save. */
@Composable
internal fun WebBrowserDownloadsPanel(downloads: List<WebBrowserServerMessage.Download>, saving: Set<String>, save: (WebBrowserServerMessage.Download) -> Unit) {
    val tokens = LocalPpmTokens.current
    if (downloads.isEmpty()) {
        BasicText(
            "No downloads yet. Files stay on the host until you save them here.",
            Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
            style = ppmText(12f).copy(color = tokens.text2.color),
        )
        return
    }
    downloads.forEach { d ->
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp).testTag("web-browser-download-${d.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PpmIcon(ProductIcon.Download, 16.dp, tokens.text3.color)
            Column(Modifier.weight(1f)) {
                BasicText(d.name, style = ppmText(14f).copy(color = tokens.text.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(webBrowserDownloadLine(d), style = ppmText(12f).copy(color = tokens.text3.color))
            }
            if (d.state == "done") WbTextButton(if (d.id in saving) "Saving…" else "Save", tone = WbTone.PRIMARY, enabled = d.id !in saving) { save(d) }
        }
    }
}

/** One row of the menu (`row`). */
@Composable
private fun MenuRow(icon: ProductIcon, label: String, enabled: Boolean = true, danger: Boolean = false, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val phone = dev.ohmyoops.ppm.design.LocalPpmMobile.current
    val shape = RoundedCornerShape(6.dp)
    val color = if (danger) tokens.error.color else tokens.text.color
    Row(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.4f).clip(shape)
            .ppmClickable(enabled = enabled, pressedColor = tokens.panel2.color, hoverColor = tokens.panel2.color, shape = shape, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = if (phone) 8.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(icon, 16.dp, color)
        BasicText(label, style = ppmText(14f).copy(color = color))
    }
}

/** `MenuPanel`. Open in my browser only for an http(s) page; Mute only when the host can send sound. */
@Composable
internal fun WebBrowserMenuPanel(
    url: String?,
    audioAvailable: Boolean,
    muted: Boolean,
    openOutside: (String) -> Unit,
    toggleMute: () -> Unit,
    clear: () -> Unit,
    closeBrowser: () -> Unit,
) {
    val http = url != null && (url.startsWith("http://") || url.startsWith("https://"))
    MenuRow(ProductIcon.ExternalLink, "Open in my browser", enabled = http) { if (url != null) openOutside(url) }
    if (audioAvailable) MenuRow(if (muted) ProductIcon.VolumeX else ProductIcon.Volume2, if (muted) "Unmute" else "Mute", onClick = toggleMute)
    MenuRow(ProductIcon.Trash2, "Clear browsing data…", onClick = clear)
    MenuRow(ProductIcon.X, "Close the browser on the host", danger = true, onClick = closeBrowser)
}

/** `FileChooserPanel`: the page asked for files; pick them on this device, they are uploaded to the host. */
@Composable
internal fun WebBrowserFileChooserPanel(chooser: WebBrowserServerMessage.FileChooser, uploading: Boolean, pick: () -> Unit, cancel: () -> Unit) {
    val tokens = LocalPpmTokens.current
    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText("The page wants ${if (chooser.multiple) "files" else "a file"} from you.", style = ppmText(12f).copy(color = tokens.text2.color))
        WbTextButton(if (uploading) "Uploading…" else "Choose from this device", Modifier.fillMaxWidth(), tone = WbTone.PRIMARY, icon = ProductIcon.Upload, enabled = !uploading, onClick = pick)
        WbTextButton("Cancel", Modifier.fillMaxWidth(), tone = WbTone.OUTLINE, onClick = cancel)
    }
}

/** A thin line between the menu and the phone's status bar, which the phone shows in the menu. */
@Composable
internal fun WebBrowserPanelDivider() {
    val tokens = LocalPpmTokens.current
    Box(Modifier.fillMaxWidth().size(1.dp).cssBorder(tokens.border.color, sides = CssSides.Top))
}
