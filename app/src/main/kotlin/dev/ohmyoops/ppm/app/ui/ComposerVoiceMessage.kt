package dev.ohmyoops.ppm.app.ui

import android.os.SystemClock
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.app.ChatVoiceMessage
import dev.ohmyoops.ppm.app.VoiceRecorder
import dev.ohmyoops.ppm.chat.VoiceAudioPlayer
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.cssSize
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.webTitle
import dev.ohmyoops.ppm.protocol.VoiceMessage
import dev.ohmyoops.ppm.protocol.VoiceTimings
import dev.ohmyoops.ppm.state.VoiceCompose
import dev.ohmyoops.ppm.state.VoiceCompose.TranscriptStatus
import dev.ohmyoops.ppm.state.VoiceCompose.UploadStatus
import dev.ohmyoops.ppm.state.VoiceDraft
import dev.ohmyoops.ppm.state.VoiceSendDecision
import kotlinx.coroutines.delay

/** The level bars' count (`BAR_COUNT`). */
private const val BAR_COUNT = 28

/**
 * The mic of a box whose project has voice messages on (`message-input.tsx`): "Record a voice
 * message", or, with a voice already in the box, why it does nothing, at half strength. The same
 * square as the dictation mic: 34 dp on a tablet, 32 on a phone.
 */
@Composable
internal fun VoiceMessageMicButton(blockedReason: String?, mobile: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val label = blockedReason ?: ChatVoiceMessage.RECORD_LABEL
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .alpha(if (blockedReason != null || !enabled) 0.5f else 1f)
            .cssSize(if (mobile) 32.dp else 34.dp)
            .clip(shape)
            .webTitle(label)
            .ppmClickable(
                enabled = enabled,
                hoverColor = if (mobile) Color.Transparent else tokens.surfaceHover.color,
                shape = shape,
                onClickLabel = label,
            ) { if (blockedReason == null) onClick() }
            .semantics { contentDescription = label }
            .testTag("voice-message-mic"),
        contentAlignment = Alignment.Center,
    ) {
        PpmIcon(ProductIcon.Mic, 16.dp, tokens.text.color)
    }
}

/**
 * The box's bottom bar while a voice message records (`VoiceRecordingBar`): Cancel, a pulsing dot,
 * the time against the 2:00 limit, live level bars and Stop, over a thin progress line. Without
 * [onStop] the bar leaves Stop to the composer's own primary button (the redesigned phone's).
 */
@Composable
internal fun VoiceRecordingBar(recorder: VoiceRecorder, onCancel: () -> Unit, onStop: (() -> Unit)?, mobile: Boolean) {
    val tokens = LocalPpmTokens.current
    var elapsedMs by remember { mutableLongStateOf(0L) }
    val levels = remember { mutableStateListOf<Float>().apply { repeat(BAR_COUNT) { add(0f) } } }
    LaunchedEffect(recorder) {
        while (true) {
            elapsedMs = (SystemClock.elapsedRealtime() - recorder.startedAt).coerceAtLeast(0)
            levels.removeAt(0)
            levels.add(recorder.level)
            delay(75)
        }
    }
    val reduced = rememberPrefersReducedMotion()
    val pulse = if (reduced) {
        1f
    } else {
        rememberInfiniteTransition(label = "dot").animateFloat(1f, 0.5f, infiniteRepeatable(tween(1_000), RepeatMode.Reverse), label = "dot").value
    }
    val max = VoiceMessage.MAX_SECONDS
    Column(Modifier.fillMaxWidth().testTag("voice-recording")) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val button = if (mobile) 44.dp else 34.dp
            val cancelShape = RoundedCornerShape(10.dp)
            Box(
                Modifier
                    .size(button)
                    .clip(cancelShape)
                    .webTitle("Cancel recording (Esc)")
                    .ppmClickable(hoverColor = tokens.surfaceHover.color, shape = cancelShape, onClickLabel = "Cancel recording", onClick = onCancel)
                    .semantics { contentDescription = "Cancel recording" },
                contentAlignment = Alignment.Center,
            ) { PpmIcon(ProductIcon.X, 16.dp, tokens.text3.color) }
            Box(Modifier.size(9.dp).alpha(pulse).clip(CircleShape).background(tokens.error.color))
            Row(Modifier.semantics { contentDescription = "Recording time" }) {
                BasicText(
                    VoiceMessage.formatDuration((elapsedMs / 1000).toInt()),
                    style = ppmText(12f, kind = FontKind.MONO, lineHeight = 16f).copy(color = tokens.text.color),
                )
                BasicText(
                    " / ${VoiceMessage.formatDuration(max)}",
                    style = ppmText(12f, kind = FontKind.MONO, lineHeight = 16f).copy(color = tokens.text3.color),
                )
            }
            Row(
                Modifier.weight(1f).height(26.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
            ) {
                for (level in levels) {
                    val scale = if (reduced) 0.15f else maxOf(0.15f, level)
                    Box(
                        Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .graphicsLayer { scaleY = scale }
                            .clip(RoundedCornerShape(2.dp))
                            .background(tokens.error.color),
                    )
                }
            }
            if (onStop != null) {
                val stopShape = RoundedCornerShape(11.dp)
                Box(
                    Modifier
                        .size(if (mobile) 44.dp else 36.dp)
                        .clip(stopShape)
                        .background(tokens.error.color)
                        .webTitle("Stop recording")
                        .ppmClickable(pressedColor = Color.Black.copy(alpha = 0.1f), shape = stopShape, onClickLabel = "Stop recording", onClick = onStop)
                        .semantics { contentDescription = "Stop recording" }
                        .testTag("voice-stop"),
                    contentAlignment = Alignment.Center,
                ) { PpmIcon(ProductIcon.Square, 16.dp, Color.White) }
            }
        }
        // `mx-2.5 mb-2 h-[3px]`: how much of the 2:00 is used.
        Box(
            Modifier
                .padding(start = 10.dp, end = 10.dp, bottom = 8.dp)
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(tokens.borderSoft.color),
        ) {
            val fraction = (elapsedMs / 1000f / max).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(tokens.error.color))
        }
    }
}

/**
 * The voice waiting in the box, as a chip in the attachment row (`VoiceMessageChip`): play the
 * recording, its length, a spinner while it is worked on or a warning when something failed, and
 * × to drop it (the transcript block goes with it).
 */
@Composable
internal fun VoiceMessageChip(draft: VoiceDraft, load: suspend () -> ByteArray?, onRemove: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val busy = draft.transcript.status == TranscriptStatus.PROCESSING || draft.upload == UploadStatus.UPLOADING
    val failed = draft.transcript.status == TranscriptStatus.ERROR || draft.upload == UploadStatus.ERROR
    val shape = RoundedCornerShape(6.dp)
    val border = when {
        failed -> tokens.warning.opacity(0.5)
        busy -> tokens.accentWashBorder
        else -> tokens.border
    }
    Row(
        Modifier
            .width(208.dp)
            .clip(shape)
            .background(tokens.panel.color)
            .cssBorder(border.color, shape)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("voice-chip"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        VoiceAudioPlayer(load = load, durationSec = draft.durationSec, bars = 12, small = true, seed = draft.id, modifier = Modifier.weight(1f))
        when {
            failed -> PpmIcon(ProductIcon.AlertTriangle, 12.dp, tokens.warning.color, Modifier.semantics { contentDescription = "Something failed, see below" })
            busy -> PpmIcon(ProductIcon.Loader2, 12.dp, tokens.text3.color, Modifier.semantics { contentDescription = "Working on it" }, spinning = true)
        }
        val remove = RoundedCornerShape(4.dp)
        Box(
            Modifier
                .size(24.dp)
                .clip(remove)
                .webTitle("Remove voice message")
                .ppmClickable(hoverColor = tokens.border.opacity(0.5).color, shape = remove, onClickLabel = "Remove voice message", onClick = onRemove)
                .semantics { contentDescription = "Remove voice message" },
            contentAlignment = Alignment.Center,
        ) { PpmIcon(ProductIcon.X, 12.dp, tokens.text2.color) }
    }
}

/**
 * The voice's transcript (`VoiceTranscriptBlock`): its own block under the typed text, a left
 * accent bar and "Voice". While Whisper and the clean-up run it says so; then it is a text box
 * the user reads and edits; a failure says what failed and offers Retry and Remove.
 */
@Composable
internal fun VoiceTranscriptBlock(
    draft: VoiceDraft,
    reviewBeforeSend: Boolean,
    queued: Boolean,
    enabled: Boolean,
    onTextChange: (String) -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val transcript = draft.transcript
    // "Use the original" puts Whisper's text in the box: a new key seeds the editor again.
    var seed by remember(draft.id) { mutableStateOf<Pair<Int, String>?>(null) }
    val original = VoiceCompose.originalToShow(transcript.cleaned, transcript.raw, transcript.shown)
    // `border-l-[3px] border-primary pl-2.5`.
    Row(modifier.fillMaxWidth().cssBorder(tokens.accent.color, width = 3.dp, sides = CssSides.Start).testTag("voice-transcript")) {
        Column(Modifier.weight(1f).padding(start = 13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val processing = transcript.status == TranscriptStatus.PROCESSING
                PpmIcon(if (processing) ProductIcon.Loader2 else ProductIcon.Mic, 12.dp, tokens.accent.color, spinning = processing)
                BasicText("Voice", style = ppmText(10.5f, FontWeight.SemiBold, lineHeight = 14f).copy(color = tokens.accent.color))
                if (processing) ProcessingLabel(transcript.startedAt)
            }
            when (transcript.status) {
                TranscriptStatus.PROCESSING -> {
                    if (queued) {
                        BasicText(
                            "Sending when ready, without waiting to be read · press Send again to cancel",
                            Modifier.testTag("voice-queued"),
                            style = ppmText(11f, FontWeight.Medium, lineHeight = 15f).copy(color = tokens.accent.color),
                        )
                    }
                    Column(Modifier.padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SkeletonLine(0.94f)
                        SkeletonLine(0.55f)
                    }
                }
                TranscriptStatus.ERROR -> if (transcript.interrupted) {
                    FailureNotice(transcript.error ?: "Not transcribed yet.", "Transcribe again", onRetry, onRemove)
                } else {
                    FailureNotice("Couldn't transcribe: ${transcript.error ?: "unknown error"}", "Retry", onRetry, onRemove)
                }
                TranscriptStatus.READY -> {
                    if (!transcript.cleaned && transcript.cleanupError != null) {
                        Notice { NoticeText("Couldn't tidy up: ${transcript.cleanupError}. This is the raw transcript.") }
                    }
                    if (draft.upload == UploadStatus.ERROR) {
                        FailureNotice("The recording could not be uploaded, so it cannot be sent yet.", "Retry", onRetry, onRemove)
                    }
                    val initial = seed?.second ?: transcript.initialText ?: transcript.shown
                    androidx.compose.runtime.key(draft.id, seed?.first ?: 0) {
                        TranscriptEditor(initial, enabled, onTextChange, onSubmit)
                    }
                    val sendsItself = !reviewBeforeSend && (transcript.cleaned || transcript.cleanupSkipped)
                    VoiceTimingLine(
                        timings = transcript.timings,
                        next = if (sendsItself) "sending when ready" else "read it, then send",
                        fallback = VoiceCompose.footer(transcript.transcribeMs, transcript.cleanupMs, transcript.cleaned, reviewBeforeSend),
                        original = original,
                        onUseOriginal = original?.let { text ->
                            {
                                seed = ((seed?.first ?: 0) + 1) to text
                                onTextChange(text)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SkeletonLine(fraction: Float) {
    val tokens = LocalPpmTokens.current
    val pulse = if (rememberPrefersReducedMotion()) {
        1f
    } else {
        rememberInfiniteTransition(label = "skeleton").animateFloat(1f, 0.5f, infiniteRepeatable(tween(1_000), RepeatMode.Reverse), label = "skeleton").value
    }
    Box(Modifier.fillMaxWidth(fraction).height(10.dp).alpha(pulse).clip(RoundedCornerShape(4.dp)).background(tokens.accentWashBorder.color))
}

/** "· Transcribing on this machine, then tidying up… 4s", counted here so the box does not redraw. */
@Composable
private fun ProcessingLabel(startedAt: Long) {
    val tokens = LocalPpmTokens.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    val seconds = maxOf(0L, (now - startedAt) / 1000)
    BasicText(
        "· Transcribing on this machine, then tidying up… ${seconds}s",
        Modifier.padding(start = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        style = ppmText(10.5f, lineHeight = 14f).copy(color = tokens.text2.color),
    )
}

/** The transcript's text box: Return sends, as in the message box above; an emptied one says it will not be sent. */
@Composable
private fun TranscriptEditor(initial: String, enabled: Boolean, onChange: (String) -> Unit, onSubmit: () -> Unit) {
    val tokens = LocalPpmTokens.current
    var value by remember { mutableStateOf(initial) }
    BasicTextField(
        value = value,
        onValueChange = {
            value = it
            onChange(it)
        },
        enabled = enabled,
        textStyle = ppmText(14f, lineHeight = 14f * 1.625f).copy(color = tokens.text.color),
        cursorBrush = SolidColor(tokens.accent.color),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 160.dp)
            .padding(vertical = 2.dp)
            .semantics { contentDescription = "Voice message transcript" }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Enter && !event.isShiftPressed) {
                    onSubmit()
                    true
                } else {
                    false
                }
            }
            .testTag("voice-transcript-text"),
    )
    if (value.isBlank()) {
        BasicText(
            "Write something or remove the voice.",
            Modifier.testTag("voice-blank").semantics { liveRegion = LiveRegionMode.Polite },
            style = ppmText(11f, lineHeight = 15f).copy(color = tokens.warning.color),
        )
    }
}

@Composable
private fun Notice(content: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.warning.opacity(0.1).color)
            .cssBorder(tokens.warning.opacity(0.35).color, shape)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.AlertTriangle, 14.dp, tokens.warning.color, Modifier.padding(top = 1.dp))
        Column(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun NoticeText(text: String) {
    val tokens = LocalPpmTokens.current
    BasicText(text, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text.color))
}

@Composable
private fun FailureNotice(message: String, retryLabel: String, onRetry: () -> Unit, onRemove: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = dev.ohmyoops.ppm.design.LocalPpmMobile.current
    Notice {
        NoticeText(message)
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NoticeButton(retryLabel, ProductIcon.RotateCw, tokens.accent.color, FontWeight.Medium, mobile, onRetry)
            NoticeButton("Remove", ProductIcon.Trash2, tokens.text2.color, FontWeight.Normal, mobile, onRemove)
        }
    }
}

@Composable
private fun NoticeButton(label: String, icon: ProductIcon, color: Color, weight: FontWeight, mobile: Boolean, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .heightIn(min = if (mobile) 44.dp else 32.dp)
            .clip(shape)
            .ppmClickable(hoverColor = tokens.surfaceHover.color, shape = shape, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PpmIcon(icon, 14.dp, color)
        BasicText(label, style = ppmText(12f, weight, lineHeight = 16f).copy(color = color))
    }
}

/**
 * The line under a transcript (`VoiceTimingLine`): a short total that opens into every step with
 * its seconds, what happens next, and Whisper's own text when the tidy-up changed it.
 */
@Composable
internal fun VoiceTimingLine(timings: VoiceTimings?, next: String, fallback: String, original: String?, onUseOriginal: (() -> Unit)?) {
    val tokens = LocalPpmTokens.current
    val small = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color)
    // A transcript from before step timings existed still says what it can.
    if (timings == null) {
        BasicText(fallback, style = small)
        return
    }
    var open by remember { mutableStateOf(false) }
    var showOriginal by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (timings.cleaned) PpmIcon(ProductIcon.Sparkles, 12.dp, tokens.accent2.color)
            val label = if (open) "Hide the time each step took" else "Show the time each step took"
            Row(
                Modifier
                    .weight(1f, fill = false)
                    .heightIn(min = 32.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .ppmClickable(onClickLabel = label) { open = !open }
                    .semantics { contentDescription = label }
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                BasicText(VoiceCompose.timingSummary(timings), style = small, maxLines = 1)
                val turn by animateFloatAsState(if (open) 180f else 0f, label = "timing-chevron")
                PpmIcon(ProductIcon.ChevronDown, 12.dp, tokens.text3.color, Modifier.rotate(turn))
            }
            if (!dev.ohmyoops.ppm.design.LocalPpmMobile.current) BasicText("· $next", style = small, maxLines = 1)
        }
        if (open) {
            val shape = RoundedCornerShape(6.dp)
            Column(
                Modifier
                    .padding(top = 4.dp)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(tokens.panel2.color)
                    .cssBorder(tokens.borderSoft.color, shape)
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .testTag("voice-timings"),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for ((label, value) in VoiceCompose.timingRows(timings)) {
                    val total = label == "Total"
                    val style = if (total) small.copy(color = tokens.text2.color, fontWeight = FontWeight.Medium) else small
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BasicText(label, Modifier.weight(1f), style = style)
                        BasicText(value, style = style)
                    }
                }
                if (dev.ohmyoops.ppm.design.LocalPpmMobile.current) BasicText(next, Modifier.padding(top = 2.dp), style = small)
                if (original != null) {
                    Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(1.dp).background(tokens.borderSoft.color))
                    Row(
                        Modifier
                            .heightIn(min = 32.dp)
                            .ppmClickable(onClickLabel = "Whisper's original (before the tidy-up)") { showOriginal = !showOriginal },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val turn by animateFloatAsState(if (showOriginal) 180f else 0f, label = "original-chevron")
                        PpmIcon(ProductIcon.ChevronDown, 12.dp, tokens.text2.color, Modifier.rotate(turn))
                        BasicText("Whisper's original (before the tidy-up)", style = small.copy(color = tokens.text2.color))
                    }
                    if (showOriginal) {
                        val box = RoundedCornerShape(4.dp)
                        SelectionContainer {
                            BasicText(
                                original,
                                Modifier
                                    .fillMaxWidth()
                                    .clip(box)
                                    .background(tokens.panel.color)
                                    .cssBorder(tokens.borderSoft.color, box)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                style = ppmText(12f, lineHeight = 19.5f).copy(color = tokens.text2.color),
                            )
                        }
                        if (onUseOriginal != null) {
                            val shape2 = RoundedCornerShape(6.dp)
                            Box(
                                Modifier
                                    .padding(top = 6.dp)
                                    .heightIn(min = 32.dp)
                                    .clip(shape2)
                                    .cssBorder(tokens.border.color, shape2)
                                    .ppmClickable(hoverColor = tokens.surfaceHover.color, shape = shape2, onClickLabel = "Use the original", onClick = onUseOriginal)
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                BasicText("Use the original", style = ppmText(11.5f, FontWeight.Medium, lineHeight = 15f).copy(color = tokens.text2.color))
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val WHISPER_TITLE = "Voice messages need Whisper on this PPM host"
private const val WHISPER_BODY =
    "Whisper turns your recording into text on the machine PPM runs on; nothing is sent anywhere else. Install it once in Settings → Voice Input, then press the mic again."

/**
 * Shown when the mic is pressed for a voice message on a host without Whisper
 * (`VoiceWhisperMissingDialog`): nothing is recorded, and the install is one tap away. A bottom
 * sheet on a phone, a dialog on a tablet.
 */
@Composable
internal fun VoiceWhisperMissingDialog(mobile: Boolean, onOpenSettings: () -> Unit, onClose: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val open = {
        onClose()
        onOpenSettings()
    }
    val dark = isSystemInDarkTheme()
    if (mobile) {
        BottomSheet(onDismiss = onClose) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp).testTag("whisper-missing"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PpmIcon(ProductIcon.Mic, 16.dp, tokens.accent.color)
                    BasicText(WHISPER_TITLE, style = ppmText(16f, FontWeight.SemiBold, lineHeight = 24f).copy(color = tokens.text.color))
                }
                BasicText(WHISPER_BODY, style = ppmText(14f, lineHeight = 22.75f).copy(color = tokens.text2.color))
                Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialogButton("Open Settings → Voice Input", primary = true, dark, enabled = true, Modifier.fillMaxWidth(), onClick = open)
                    DialogButton("Not now", primary = false, dark, enabled = true, Modifier.fillMaxWidth(), onClick = onClose)
                }
            }
        }
        return
    }
    WebDialog(title = WHISPER_TITLE, onDismiss = onClose, widest = 448.dp, description = WHISPER_BODY) {
        Row(Modifier.fillMaxWidth().testTag("whisper-missing"), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            DialogButton("Not now", primary = false, dark, enabled = true, Modifier, height = 36.dp, onClick = onClose)
            DialogButton("Open Settings → Voice Input", primary = true, dark, enabled = true, Modifier, height = 36.dp, onClick = open)
        }
    }
}

/**
 * What a box shows of its voice message apart from its buttons: the Whisper dialog, and the
 * auto-send — with review off, a ready, tidied voice sends the message by itself, once, as soon
 * as the box can send ([blocked] false).
 */
@Composable
internal fun VoiceMessageEffects(tab: ChatTab, mobile: Boolean, blocked: Boolean, onOpenSettings: () -> Unit) {
    val voice = tab.voiceMessage
    val ready = voice.autoSendReady
    val id = voice.draft?.id
    LaunchedEffect(tab, ready, id, tab.pendingSend, blocked, voice.recording) {
        voice.autoSend(blocked)
    }
    if (voice.whisperDialogOpen) {
        VoiceWhisperMissingDialog(mobile, onOpenSettings) { voice.whisperDialogOpen = false }
    }
}

/** The transcript block for [tab]'s voice, when it has one. */
@Composable
internal fun ComposerVoiceTranscript(tab: ChatTab, enabled: Boolean, modifier: Modifier = Modifier) {
    val voice = tab.voiceMessage
    val draft = voice.draft ?: return
    VoiceTranscriptBlock(
        draft,
        reviewBeforeSend = voice.reviewBeforeSend || voice.autoSendStalled,
        queued = tab.pendingSend,
        enabled = enabled,
        onTextChange = voice::setText,
        onRetry = { voice.retry() },
        onRemove = { voice.remove() },
        onSubmit = { tab.submit() },
        modifier = modifier,
    )
}

/** The chip for [tab]'s voice, when it has one. */
@Composable
internal fun ComposerVoiceChip(tab: ChatTab) {
    val voice = tab.voiceMessage
    val draft = voice.draft ?: return
    VoiceMessageChip(draft, load = { voice.audio() }, onRemove = { voice.remove() })
}

/** Review on and the transcript emptied: nothing to send (`voiceHolds`). */
internal val ChatTab.voiceHolds: Boolean get() = voiceMessage.decide() == VoiceSendDecision.HOLD
