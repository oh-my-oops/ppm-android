package dev.ohmyoops.ppm.media

import android.os.Build
import android.view.View
import android.view.WindowInsets as PlatformInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import dev.ohmyoops.ppm.design.*
import kotlin.math.roundToInt

internal enum class MediaMenuPage { Main, Speed, Orientation }

/** Back from a sub-page is the list; from the list it closes the menu (null). */
internal fun MediaMenuPage.back(): MediaMenuPage? = if (this == MediaMenuPage.Main) null else MediaMenuPage.Main

/** 1 → "Normal", 1.5 → "1.5x" (video-menu-parts.tsx). */
internal fun speedLabel(rate: Float): String = if (rate == 1f) "Normal" else rate.toString().removeSuffix(".0") + "x"

/** {90, flipH} → "90° · Mirrored"; identity → "Normal" (video-menu-parts.tsx). */
internal fun orientationLabel(t: VideoTransform): String {
    if (t.identity) return "Normal"
    val parts = mutableListOf<String>()
    if (t.rotation != 0) parts += "${t.rotation}°"
    when {
        t.flipH && t.flipV -> parts += "Flipped both"
        t.flipH -> parts += "Mirrored"
        t.flipV -> parts += "Upside down"
    }
    return parts.joinToString(" · ")
}

/**
 * The gear's menu, laid out as the web's (`video-settings-menu.tsx`, YouTube's): a short list showing each setting's value,
 * one page per setting. A bottom sheet on a phone, a small card above the gear ([anchor], on screen) on a tablet. It is a
 * window of its own so that it is drawn over the full-screen player too; Back (the system's) leaves a page for the list
 * and the list for the player. [volume] is given only when the control bar has no room for its slider.
 */
@Composable
internal fun MediaSettingsMenu(
    anchor: Rect?, fullscreen: Boolean, video: Boolean, speed: Float, volume: MediaVolume?, transform: VideoTransform,
    onSpeed: (Float) -> Unit, onVolume: (Float) -> Unit, onTransform: (VideoTransform) -> Unit, onDownload: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val colors = LocalPpmTokens.current
    val phone = LocalPpmMobile.current
    var page by remember { mutableStateOf(MediaMenuPage.Main) }
    Dialog(onDismissRequest = { page.back()?.let { page = it } ?: onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        val view = LocalView.current
        DisposableEffect(view, fullscreen) {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                // Over the full-screen player the bars stay hidden: a window taking focus would bring them back.
                if (fullscreen) {
                    if (Build.VERSION.SDK_INT >= 30) window.insetsController?.apply {
                        systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(PlatformInsets.Type.systemBars())
                    } else @Suppress("DEPRECATION") {
                        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    }
                }
            }
            onDispose { }
        }
        var origin by remember { mutableStateOf(Offset.Zero) }
        BoxWithConstraints(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionOnScreen() }) {
            // A sibling behind the menu, not its parent: a clickable parent would merge the whole menu into one node.
            Box(Modifier.fillMaxSize().background(if (phone) Color(0f, 0f, 0f, 0.4f) else Color.Transparent)
                .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Close menu", onClick = onDismiss))
            val body: @Composable ColumnScope.() -> Unit = {
                MediaMenuBody(page, { page = it }, phone, video, speed, volume, transform, onSpeed, onVolume, onTransform, onDownload, onDismiss)
            }
            // Taps on the menu stay in it, never reaching the scrim behind.
            val swallow = Modifier.pointerInput(Unit) { detectTapGestures { } }
            if (phone) {
                val shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(max = maxHeight * 0.88f).testTag("media-menu-sheet")
                    .clip(shape).background(colors.panel2.color, shape).cssBorder(colors.border.color, shape).then(swallow)
                    .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))) {
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(36.dp, 4.dp).background(colors.border.color, RoundedCornerShape(999.dp)))
                    }
                    Column(Modifier.cssScrollY(rememberScrollState()).padding(start = 8.dp, end = 8.dp, bottom = 8.dp), content = body)
                }
            } else {
                val shape = RoundedCornerShape(12.dp)
                val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.roundToPx() }
                val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() }
                Layout({
                    Column(Modifier.width(260.dp).heightIn(max = maxHeight - 16.dp).testTag("media-menu-popup")
                        .ppmShadow(colors.shadowFloat, shape).clip(shape).background(colors.panel2.color, shape)
                        .cssBorder(colors.border.color, shape).then(swallow).cssScrollY(rememberScrollState()).padding(4.dp), content = body)
                }, Modifier.fillMaxSize()) { measurables, constraints ->
                    val card = measurables.single().measure(constraints.copy(minWidth = 0, minHeight = 0))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        // Right-aligned with the gear and just above it (`side="top" align="end"`), kept on screen.
                        val right = anchor?.let { it.right - origin.x }?.roundToInt() ?: (constraints.maxWidth - margin)
                        val top = anchor?.let { it.top - origin.y }?.roundToInt() ?: (constraints.maxHeight - margin)
                        val x = (right - card.width).coerceIn(margin, (constraints.maxWidth - card.width - margin).coerceAtLeast(margin))
                        val y = (top - gap - card.height).coerceIn(margin, (constraints.maxHeight - card.height - margin).coerceAtLeast(margin))
                        card.place(x, y)
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.MediaMenuBody(
    page: MediaMenuPage, onPage: (MediaMenuPage) -> Unit, phone: Boolean, video: Boolean, speed: Float, volume: MediaVolume?,
    transform: VideoTransform, onSpeed: (Float) -> Unit, onVolume: (Float) -> Unit, onTransform: (VideoTransform) -> Unit,
    onDownload: (() -> Unit)?, onDismiss: () -> Unit,
) {
    val colors = LocalPpmTokens.current
    val text = if (phone) 15f else 13f
    when (page) {
        MediaMenuPage.Main -> Column(Modifier.testTag("media-menu-page-main")) {
            MenuRow("media-menu-speed", ProductIcon.Gauge, "Playback speed", speedLabel(speed), phone) { onPage(MediaMenuPage.Speed) }
            if (video) MenuRow("media-menu-orientation", ProductIcon.RotateCw, "Orientation", orientationLabel(transform), phone) { onPage(MediaMenuPage.Orientation) }
            if (volume != null || onDownload != null) MenuDivider()
            if (volume != null) Row(Modifier.fillMaxWidth().height(if (phone) 48.dp else 44.dp).testTag("media-menu-volume").padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PpmIcon(if (volume.effective == 0f) ProductIcon.VolumeX else if (volume.level < 0.5f) ProductIcon.Volume1 else ProductIcon.Volume2,
                    if (phone) 20.dp else 16.dp, colors.text2.color)
                MediaSlider("Volume", volume.effective.toDouble(), 1.0, 0.05, Modifier.weight(1f), onChange = { onVolume(it.toFloat()) })
            }
            if (onDownload != null) MenuRow("media-menu-download", ProductIcon.Download, "Download", null, phone, chevron = false) { onDownload(); onDismiss() }
        }
        MediaMenuPage.Speed -> Column(Modifier.testTag("media-menu-page-speed")) {
            PageHeader("Playback speed", phone) { onPage(MediaMenuPage.Main) }
            mediaSpeeds.forEach { rate ->
                val on = rate == speed
                val name = rate.toString().removeSuffix(".0")
                val shape = RoundedCornerShape(8.dp)
                Row(Modifier.fillMaxWidth().height(if (phone) 48.dp else 40.dp).testTag("media-speed-$name").semantics { selected = on }.clip(shape)
                    .ppmClickable(shape = shape, hoverColor = colors.surfaceHover.color, role = Role.RadioButton, onClickLabel = speedLabel(rate)) {
                        onSpeed(rate); onPage(MediaMenuPage.Main)
                    }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { if (on) PpmIcon(ProductIcon.Check, if (phone) 20.dp else 16.dp, colors.accent.color) }
                    BasicText(speedLabel(rate), Modifier.weight(1f), style = ppmText(text, if (on) FontWeight.Medium else FontWeight.Normal)
                        .copy(color = colors.text.color, fontFeatureSettings = "tnum"))
                }
            }
        }
        MediaMenuPage.Orientation -> Column(Modifier.testTag("media-menu-page-orientation")) {
            PageHeader("Orientation", phone) { onPage(MediaMenuPage.Main) }
            val gap = if (phone) 8.dp else 6.dp
            Column(Modifier.padding(horizontal = if (phone) 8.dp else 4.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Tile("media-rotate-left", ProductIcon.RotateCcw, "Rotate left", null, phone) { onTransform(transform.rotate(-1)) }
                    Tile("media-rotate-right", ProductIcon.RotateCw, "Rotate right", null, phone) { onTransform(transform.rotate(1)) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    Tile("media-flip-horizontal", ProductIcon.FlipHorizontal, "Flip horizontal", transform.flipH, phone) { onTransform(transform.copy(flipH = !transform.flipH)) }
                    Tile("media-flip-vertical", ProductIcon.FlipVertical, "Flip vertical", transform.flipV, phone) { onTransform(transform.copy(flipV = !transform.flipV)) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicText(orientationLabel(transform), Modifier.weight(1f).testTag("media-orientation-value"),
                    style = ppmText(if (phone) 14f else 12f).copy(color = colors.text3.color, fontFeatureSettings = "tnum"))
                val enabled = !transform.identity
                val shape = RoundedCornerShape(6.dp)
                Row(Modifier.heightIn(min = 44.dp).testTag("media-orientation-reset").clip(shape)
                    .ppmClickable(enabled = enabled, shape = shape, hoverColor = colors.surfaceHover.color, onClickLabel = "Reset orientation") { onTransform(VideoTransform()) }
                    .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val tint = if (enabled) colors.text2.color else colors.text2.color.copy(alpha = 0.4f)
                    PpmIcon(ProductIcon.Undo2, 14.dp, tint)
                    BasicText("Reset", style = ppmText(if (phone) 14f else 12f).copy(color = tint))
                }
            }
        }
    }
}

@Composable
private fun MenuRow(tag: String, icon: ProductIcon, label: String, value: String?, phone: Boolean, chevron: Boolean = true, onClick: () -> Unit) {
    val colors = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Row(Modifier.fillMaxWidth().height(if (phone) 48.dp else 44.dp).testTag(tag).clip(shape)
        .ppmClickable(shape = shape, hoverColor = colors.surfaceHover.color, onClickLabel = label, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PpmIcon(icon, if (phone) 20.dp else 16.dp, colors.text2.color)
        BasicText(label, Modifier.weight(1f), style = ppmText(if (phone) 15f else 13f).copy(color = colors.text.color), maxLines = 1)
        if (value != null) BasicText(value, style = ppmText(if (phone) 14f else 12f).copy(color = colors.text3.color, fontFeatureSettings = "tnum"), maxLines = 1)
        if (chevron) PpmIcon(ProductIcon.ChevronRight, 14.dp, colors.text3.color)
    }
}

/** Back arrow and title of a sub-page. */
@Composable
private fun PageHeader(title: String, phone: Boolean, onBack: () -> Unit) {
    val colors = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp).cssBorder(colors.borderSoft.color, sides = CssSides.Bottom).padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(44.dp).semantics { contentDescription = "Back" }.clip(shape)
            .ppmClickable(shape = shape, hoverColor = colors.surfaceHover.color, onClickLabel = "Back", onClick = onBack), contentAlignment = Alignment.Center) {
            PpmIcon(ProductIcon.ChevronLeft, if (phone) 20.dp else 16.dp, colors.text2.color)
        }
        BasicText(title, style = ppmText(if (phone) 15f else 13f, FontWeight.Medium).copy(color = colors.text.color))
    }
}

@Composable
private fun MenuDivider() {
    Box(Modifier.padding(horizontal = 4.dp, vertical = 4.dp).fillMaxWidth().height(1.dp).background(LocalPpmTokens.current.borderSoft.color))
}

/** One of the orientation page's four tiles; [on] lights a flip that is in effect (null for the rotations). */
@Composable
private fun RowScope.Tile(tag: String, icon: ProductIcon, label: String, on: Boolean?, phone: Boolean, onClick: () -> Unit) {
    val colors = LocalPpmTokens.current
    val lit = on == true
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.weight(1f).height(if (phone) 80.dp else 64.dp).testTag(tag)
        .then(if (on != null) Modifier.semantics { selected = lit } else Modifier).clip(shape)
        .background(if (lit) colors.accentWash.color else Color.Transparent, shape)
        .cssBorder(if (lit) colors.accent.color.copy(alpha = 0.6f) else colors.borderSoft.color, shape)
        .ppmClickable(shape = shape, hoverColor = colors.surfaceHover.color, role = if (on != null) Role.Checkbox else Role.Button, onClickLabel = label, onClick = onClick),
        verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        val tint = if (lit) colors.accent.color else colors.text2.color
        PpmIcon(icon, if (phone) 24.dp else 20.dp, tint)
        BasicText(label, style = ppmText(if (phone) 14f else 12f).copy(color = tint))
    }
}
