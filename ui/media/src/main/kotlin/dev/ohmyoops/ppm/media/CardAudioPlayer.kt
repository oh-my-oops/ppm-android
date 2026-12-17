package dev.ohmyoops.ppm.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.media.CARD_AUDIO_FAILURE_LINE
import dev.ohmyoops.ppm.state.media.MediaKind
import dev.ohmyoops.ppm.state.media.MediaMode
import dev.ohmyoops.ppm.state.media.MediaPlaybackController
import dev.ohmyoops.ppm.state.media.MediaSource

/**
 * Inline audio player for a report card's audio file (`card-files.tsx`, `<audio controls preload="metadata">`,
 * ppm/187): reads `/api/card-files/<id>` through the app's media transport (header auth, HTTP Range,
 * metadata-only preload until Play is pressed, never autoplays). Shows play/pause, elapsed/total clock
 * and a seek bar across the card's width, and releases its ExoPlayer when hidden or disposed.
 */
@Composable
fun CardAudioPlayer(
    api: ApiClient,
    id: String,
    name: String,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
) {
    key(api, id) { CardAudioOwner(api, id, name, modifier, visible) }
}

@Composable
private fun CardAudioOwner(
    api: ApiClient,
    id: String,
    name: String,
    modifier: Modifier,
    visible: Boolean,
) {
    val tokens = LocalPpmTokens.current
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val source = remember(id, name) { MediaSource.cardFile(id, name, MediaKind.AUDIO) }
    val controller = remember { MediaPlaybackController(api, scope).apply { setSource(source) } }
    val native = remember { NativeMediaPlayer(context, api, controller, scope) }
    val state by controller.state.collectAsState()
    var scrub by remember { mutableStateOf<Double?>(null) }
    var resumeAfterScrub by remember { mutableStateOf(false) }

    val visibilityOwner = remember {
        object : MediaVisibilityOwner {
            override fun foreground(value: Boolean) {
                if (!value) native.suspendPlayback()
                controller.setForeground(value)
            }
            override fun show() = controller.show()
            override fun hide() {
                native.suspendPlayback()
                controller.hide()
            }
            override fun close() {
                native.close()
                controller.close()
            }
        }
    }
    MediaVisibility(visibilityOwner, lifecycle, visible)
    LaunchedEffect(controller) { controller.state.collect { native.update(it) } }
    LaunchedEffect(state.active) {
        if (!state.active) {
            if (resumeAfterScrub) controller.setPlayWhenReady(true)
            resumeAfterScrub = false
            scrub = null
        }
    }

    val onToggle: () -> Unit = {
        val current = controller.state.value
        if (!current.playWhenReady && current.durationSeconds?.let { current.positionSeconds >= it - 0.05 } == true) {
            native.seek(0.0)
        }
        controller.setPlayWhenReady(!current.playWhenReady)
    }
    val onScrub: (Double) -> Unit = { position ->
        if (scrub == null && state.mode == MediaMode.NATIVE) {
            resumeAfterScrub = controller.state.value.playWhenReady
            controller.setPlayWhenReady(false)
            native.update(controller.state.value)
        }
        scrub = position
        if (state.mode == MediaMode.NATIVE) native.seek(position)
    }
    val onSeek: () -> Unit = {
        scrub?.let(native::seek)
        scrub = null
        if (resumeAfterScrub) controller.setPlayWhenReady(true)
        resumeAfterScrub = false
    }

    if (state.error != null) {
        Row(
            modifier
                .fillMaxWidth()
                .background(tokens.bgSolid.color)
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("card-file-audio-error"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                state.error?.message ?: CARD_AUDIO_FAILURE_LINE,
                Modifier.weight(1f),
                style = ppmText(12f).copy(color = tokens.text3.color),
            )
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .ppmClickable(shape = RoundedCornerShape(6.dp), onClickLabel = "Retry", onClick = { controller.retry() })
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("card-file-audio-retry"),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("Retry", style = ppmText(12f, FontWeight.Medium).copy(color = tokens.accent.color), maxLines = 1)
            }
        }
        return
    }

    val shownPosition = scrub ?: state.positionSeconds
    val duration = state.durationSeconds
    val clockText = mediaClock(shownPosition) + (duration?.let { " / ${mediaClock(it)}" } ?: "")
    val toggleLabel = if (state.playWhenReady) "Pause $name" else "Play $name"
    val playable = state.playback != null

    Row(
        modifier
            .fillMaxWidth()
            .background(tokens.bgSolid.color)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .semantics { contentDescription = "Play $name" }
            .testTag("card-file-audio-player"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(34.dp)
                .alpha(if (playable) 1f else 0.5f)
                .clip(CircleShape)
                .background(tokens.accent.color)
                .ppmClickable(
                    enabled = playable,
                    pressedColor = tokens.accent.opacity(0.9).color,
                    shape = CircleShape,
                    onClickLabel = toggleLabel,
                    onClick = onToggle,
                )
                .semantics { contentDescription = toggleLabel }
                .testTag("card-file-audio-toggle"),
            contentAlignment = Alignment.Center,
        ) {
            PpmIcon(
                if (state.playWhenReady) ProductIcon.Pause else ProductIcon.Play,
                16.dp,
                tokens.accentFg.color,
            )
        }
        BasicText(
            clockText,
            Modifier.testTag("card-file-audio-time"),
            style = ppmText(12f).copy(color = tokens.text2.color, fontFeatureSettings = "tnum"),
            maxLines = 1,
        )
        if (duration != null && duration > 0) {
            MediaSlider(
                label = "Seek $name",
                value = mediaSeekBar(shownPosition, duration),
                maximum = duration,
                step = 0.1,
                modifier = Modifier.weight(1f).testTag("card-file-audio-seek"),
                buffered = state.bufferedSeconds,
                enabled = playable,
                onChange = onScrub,
                onCommit = onSeek,
            )
        } else {
            Box(
                Modifier.weight(1f).height(44.dp).testTag("card-file-audio-seek-placeholder"),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(tokens.border.color),
                )
            }
        }
    }
}
