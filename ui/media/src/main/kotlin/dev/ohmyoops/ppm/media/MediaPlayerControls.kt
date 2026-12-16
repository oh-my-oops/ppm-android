package dev.ohmyoops.ppm.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import dev.ohmyoops.ppm.design.*
import dev.ohmyoops.ppm.state.media.MediaPlaybackState

@Composable
internal fun MediaButton(icon: ProductIcon, label: String, enabled: Boolean = true, selected: Boolean = false, onClick: () -> Unit) {
    val colors = LocalPpmTokens.current
    Box(Modifier.size(44.dp).background(if (selected) colors.accentWash.color else androidx.compose.ui.graphics.Color.Transparent)
        .semantics { contentDescription = label }
        .ppmClickable(enabled = enabled, onClickLabel = label, onClick = onClick), contentAlignment = Alignment.Center) {
        PpmIcon(icon, 20.dp, if (!enabled) colors.text3.color else if (selected) colors.accent.color else colors.text2.color)
    }
}

@Composable
internal fun MediaPlayerControls(
    state: MediaPlaybackState, position: Double, video: Boolean, speed: Float, volume: MediaVolume,
    transform: VideoTransform, fullscreen: Boolean,
    onAction: (MediaAction) -> Unit, onVolume: (Float) -> Unit, onSpeed: (Float) -> Unit,
    onTransform: (VideoTransform) -> Unit, onScrub: (Double) -> Unit, onSeek: () -> Unit,
    onDownload: (() -> Unit)? = null,
) {
    val colors = LocalPpmTokens.current
    var settings by remember { mutableStateOf(false) }
    var gear by remember { mutableStateOf<Rect?>(null) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val showVolume = maxWidth >= 640.dp
        // The panel's colour runs under the navigation bar, the buttons and the seek bar stop above it: under gesture navigation
        // the strip at the bottom edge is the system's, and a horizontal drag that starts there is taken from the app.
        Row(Modifier.fillMaxWidth().background(colors.panel.color).cssBorder(colors.border.color, sides = CssSides.Top)
            .windowInsetsPadding(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))
            .padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            MediaButton(if (state.playWhenReady) ProductIcon.Pause else ProductIcon.Play,
                if (state.playWhenReady) "Pause" else "Play", enabled = state.playback != null) { onAction(MediaAction.Play) }
            BasicText(mediaClock(position) + (state.durationSeconds?.let { " / ${mediaClock(it)}" } ?: ""),
                modifier = Modifier.widthIn(min = 72.dp), style = ppmText(12f).copy(color = colors.text2.color, fontFeatureSettings = "tnum"))
            val duration = state.durationSeconds
            if (duration != null && duration > 0) MediaSlider("Seek", mediaSeekBar(position, duration), duration, 0.1,
                Modifier.weight(1f), state.bufferedSeconds, state.playback != null, onScrub, onSeek)
            else Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MediaButton(if (volume.effective == 0f) ProductIcon.VolumeX else if (volume.level < 0.5f) ProductIcon.Volume1 else ProductIcon.Volume2,
                    if (volume.muted) "Unmute" else "Mute") { onAction(MediaAction.Mute) }
                if (showVolume) MediaSlider("Volume", volume.effective.toDouble(), 1.0, 0.05, Modifier.width(80.dp), onChange = { onVolume(it.toFloat()) })
            }
            Box(Modifier.onGloballyPositioned { gear = it.boundsOnScreen() }) {
                MediaButton(ProductIcon.Settings, "Playback settings") { settings = !settings }
                // The rate on the gear when it is not normal, as the web's badge.
                if (speed != 1f) BasicText(speedLabel(speed), Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 2.dp)
                    .testTag("media-speed-badge").background(colors.accent.color, RoundedCornerShape(3.dp)).padding(horizontal = 3.dp, vertical = 1.dp),
                    style = ppmText(9f, FontWeight.SemiBold).copy(color = colors.accentFg.color, fontFeatureSettings = "tnum"))
            }
            if (video) MediaButton(if (fullscreen) ProductIcon.Minimize else ProductIcon.Maximize,
                if (fullscreen) "Exit fullscreen" else "Fullscreen") { onAction(MediaAction.Fullscreen) }
        }
        // The list holds the volume slider only where the bar has no room for it.
        if (settings) MediaSettingsMenu(gear, fullscreen, video, speed, volume.takeIf { !showVolume }, transform,
            onSpeed, onVolume, onTransform, onDownload) { settings = false }
    }
}

private fun LayoutCoordinates.boundsOnScreen() = Rect(positionOnScreen(), size.toSize())
