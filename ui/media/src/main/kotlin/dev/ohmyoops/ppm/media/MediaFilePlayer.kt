package dev.ohmyoops.ppm.media

import android.view.KeyEvent as AndroidKey
import android.view.TextureView
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.*
import dev.ohmyoops.ppm.state.media.*
import kotlinx.coroutines.delay

/**
 * One visible file owner. No media is opened until visible AND the host lifecycle is started.
 * A file that cannot be played ([mediaFailure]) is drawn by [failure], given what Retry does: in
 * place of the player, or over the video's area for a transcode that stopped, the controls still
 * under it. A video being probed is a spinner alone, as the web shows it.
 *
 * [smooth] asks for the smooth copy (Original / Smooth, `MediaPlaybackController.setSmooth`), and
 * [toolbar] is a bar drawn above the player from its state (the File Explorer's toggle), never in full screen.
 * [onDownload], when given, is the gear menu's Download row.
 */
@Composable
fun MediaFilePlayer(
    api: ApiClient,
    source: MediaSource,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    smooth: Boolean = false,
    toolbar: (@Composable (MediaPlaybackState) -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    failure: @Composable (MediaFailure, onRetry: () -> Unit) -> Unit,
) {
    key(api, source) { MediaOwner(api, source, modifier, visible, smooth, toolbar, onDownload, failure) }
}

@Composable
private fun MediaOwner(
    api: ApiClient, source: MediaSource, modifier: Modifier, visible: Boolean, smooth: Boolean,
    toolbar: (@Composable (MediaPlaybackState) -> Unit)?, onDownload: (() -> Unit)?,
    failure: @Composable (MediaFailure, onRetry: () -> Unit) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val controller = remember { MediaPlaybackController(api, scope).apply { setSmooth(smooth); setSource(source) } }
    SideEffect { controller.setSmooth(smooth) }
    val native = remember { NativeMediaPlayer(context, api, controller, scope) }
    val state by controller.state.collectAsState()
    var speed by remember { mutableFloatStateOf(1f) }
    var volume by remember { mutableStateOf(MediaVolume()) }
    var transform by remember { mutableStateOf(VideoTransform()) }
    var fullscreen by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Double?>(null) }
    var resumeAfterScrub by remember { mutableStateOf(false) }
    val video = source.kind == MediaKind.VIDEO
    LaunchedEffect(state.mode) { transform = VideoTransform() }

    val visibilityOwner = remember { object : MediaVisibilityOwner {
        override fun foreground(value: Boolean) {
            if (!value) native.suspendPlayback()
            controller.setForeground(value)
        }
        override fun show() = controller.show()
        override fun hide() { native.suspendPlayback(); controller.hide() }
        override fun close() { native.close(); controller.close() }
    } }
    MediaVisibility(visibilityOwner, lifecycle, visible)
    LaunchedEffect(controller) { controller.state.collect { native.update(it) } }
    SideEffect { native.settings(speed, volume.effective) }
    // Leaving while dragging must not turn a temporary native scrub pause into the next tab's state.
    LaunchedEffect(state.active) {
        if (!state.active) {
            if (resumeAfterScrub) controller.setPlayWhenReady(true)
            resumeAfterScrub = false; scrub = null
        }
    }
    val action: (MediaAction) -> Unit = { command ->
        when (command) {
            MediaAction.Play -> {
                val current = controller.state.value
                if (!current.playWhenReady && current.durationSeconds?.let { current.positionSeconds >= it - 0.05 } == true) native.seek(0.0)
                controller.setPlayWhenReady(!current.playWhenReady)
            }
            MediaAction.Mute -> volume = volume.copy(muted = !volume.muted)
            MediaAction.Fullscreen -> if (video) fullscreen = !fullscreen
            is MediaAction.Seek -> native.seek(controller.state.value.positionSeconds + command.seconds)
            is MediaAction.Volume -> volume = volume.by(command.delta)
            is MediaAction.Speed -> speed = stepMediaSpeed(speed, command.direction)
            is MediaAction.Rotate -> if (video) transform = transform.rotate(command.direction)
        }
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
    val content: @Composable (Modifier) -> Unit = { area ->
        MediaContent(source, native, state, area, video, speed, volume, transform, fullscreen, scrub,
            action, { volume = volume.slider(it) }, { speed = it }, { transform = it }, onScrub, onSeek,
            { controller.retry() }, onDownload, failure)
    }
    val area: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            if (!fullscreen) content(Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().background(Color.Black))
        }
    }
    if (toolbar == null) area(modifier)
    else Column(modifier) {
        toolbar(state)
        area(Modifier.weight(1f).fillMaxWidth())
    }
    if (fullscreen) Dialog(onDismissRequest = { fullscreen = false },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            window?.let {
                if (Build.VERSION.SDK_INT >= 30) {
                    it.setDecorFitsSystemWindows(false)
                    it.insetsController?.apply {
                        systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(WindowInsets.Type.systemBars())
                    }
                } else {
                    @Suppress("DEPRECATION")
                    it.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                }
            }
            onDispose { }
        }
        content(Modifier.fillMaxSize())
    }
}

@Composable
private fun MediaContent(
    source: MediaSource, native: NativeMediaPlayer, state: MediaPlaybackState, modifier: Modifier,
    video: Boolean, speed: Float, volume: MediaVolume, transform: VideoTransform, fullscreen: Boolean, scrub: Double?,
    onAction: (MediaAction) -> Unit, onVolume: (Float) -> Unit, onSpeed: (Float) -> Unit, onTransform: (VideoTransform) -> Unit,
    onScrub: (Double) -> Unit, onSeek: () -> Unit, onRetry: () -> Unit, onDownload: (() -> Unit)?,
    failure: @Composable (MediaFailure, onRetry: () -> Unit) -> Unit,
) {
    val colors = LocalPpmTokens.current
    val failed = mediaFailure(state)
    // The web draws a transcode that stopped over the picture, the controls under it; the others replace the player.
    if (failed != null && failed !is MediaFailure.TranscodeStopped) { failure(failed, onRetry); return }
    // `<Loader2 className="size-5 animate-spin text-text-subtle" />` alone, at once, where the player will be.
    if (state.mode == MediaMode.PROBING) {
        Box(modifier.background(colors.bgSolid.color), Alignment.Center) { PpmIcon(ProductIcon.Loader2, 20.dp, colors.text3.color, spinning = true) }
        return
    }
    val focus = remember { FocusRequester() }
    val action by rememberUpdatedState(onAction)
    var waiting by remember { mutableStateOf(false) }
    LaunchedEffect(state.waiting) { waiting = false; if (state.waiting) { delay(300); waiting = true } }
    Column(modifier.background(if (video) Color.Black else colors.panel.color).clipToBounds()
        .focusRequester(focus).onKeyEvent { event ->
            val command = keyAction(event)
            if (command == null || event.type != KeyEventType.KeyDown) false else { action(command); true }
        }.focusable()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
            if (video) {
                val (w, h) = transform.fittedSize(maxWidth.value, maxHeight.value, native.aspect)
                AndroidView(factory = { TextureView(it).apply { native.attach(this) } },
                    modifier = Modifier.requiredSize(w.dp, h.dp).graphicsLayer {
                        rotationZ = transform.rotation.toFloat()
                        scaleX = if (transform.flipH) -1f else 1f
                        scaleY = if (transform.flipV) -1f else 1f
                    }, update = { native.attach(it) }, onRelease = { native.detach(it) })
                // A mouse click on the picture plays or pauses and a double click goes full screen; a tap does
                // neither (video-player.tsx: on a touch screen the control bar's buttons do it).
                var lastPointer by remember { mutableStateOf(PointerType.Mouse) }
                Box(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            event.changes.firstOrNull { it.pressed && !it.previousPressed }?.let { lastPointer = it.type }
                        }
                    }
                }.pointerInput(Unit) {
                    detectTapGestures(onTap = { focus.requestFocus(); if (lastPointer == PointerType.Mouse) action(MediaAction.Play) },
                        onDoubleTap = { focus.requestFocus(); if (lastPointer == PointerType.Mouse) action(MediaAction.Fullscreen) })
                })
            } else Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // audio-preview.tsx: `flex flex-col items-center gap-4 p-4`, a `size-16 text-text-subtle` note over the file's name, never its tags.
                PpmIcon(ProductIcon.Music, 64.dp, colors.text3.color)
                BasicText(source.path.substringAfterLast('/').substringAfterLast('\\'), Modifier.widthIn(max = 320.dp),
                    style = ppmText(14f, lineHeight = 20f).copy(color = colors.text2.color), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            }
            // A video has the web's spinner, which times its own fade; audio, which the web leaves to the browser's controls, the app's after 300 ms.
            if (video) { if (state.waiting && state.error == null) VideoWaitingSpinner() }
            else if (waiting && state.error == null) PpmIcon(ProductIcon.Loader2, 28.dp, colors.text2.color, spinning = true)
            if (failed is MediaFailure.TranscodeStopped) failure(failed, onRetry)
        }
        MediaPlayerControls(state, scrub ?: state.positionSeconds, video, speed, volume, transform, fullscreen,
            onAction, onVolume, onSpeed, onTransform, onScrub, onSeek, onDownload)
    }
}

private fun keyAction(event: KeyEvent): MediaAction? {
    val native = event.nativeKeyEvent
    val key = when (native.keyCode) {
        AndroidKey.KEYCODE_DPAD_LEFT -> "ArrowLeft"
        AndroidKey.KEYCODE_DPAD_RIGHT -> "ArrowRight"
        AndroidKey.KEYCODE_DPAD_UP -> "ArrowUp"
        AndroidKey.KEYCODE_DPAD_DOWN -> "ArrowDown"
        else -> native.unicodeChar.takeIf { it != 0 }?.toChar()?.toString() ?: ""
    }
    return mediaShortcut(key, native.isShiftPressed, native.isCtrlPressed || native.isAltPressed || native.isMetaPressed)
}
