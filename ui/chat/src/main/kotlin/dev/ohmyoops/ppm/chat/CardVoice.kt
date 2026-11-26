package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.CardMicState
import dev.ohmyoops.ppm.protocol.HeldVoice
import dev.ohmyoops.ppm.protocol.cardMicState

/*
 * Answering a PPM Assistant card by voice (`use-card-voice-reply.ts`, `card-voice-reply-parts.tsx`):
 * the card side only. The recording itself is the chat composer's voice-message flow (Whisper on
 * the host, the tidy-up, "Read the transcript before sending"), which a card reaches through
 * [CardVoiceRecorder]. Until the app provides one ([LocalCardVoice]), no card field shows a mic and
 * every answer is typed, exactly as before.
 */

/** The card a spoken reply answers, as far as the voice flow needs it (`CardVoiceTarget`). */
data class CardVoiceTarget(
    val projectName: String?,
    /** The manager chat (or mirrored chat) that filed the card: the tidy-up reads its last messages. */
    val sessionId: String?,
    /** That chat's provider; a manager chat is a Claude chat. */
    val providerId: String = "claude",
)

/** What a card's answer field needs from the voice-message recorder, for one card. */
interface CardVoiceRecorder {
    /** Voice messages work here, for this card's chat. */
    val enabled: Boolean
    val recording: Boolean

    /** A recording was made and is not sent or removed (transcribing, failed, or ready). */
    val hasDraft: Boolean

    /**
     * The recording once its transcript (as the user left it, in [HeldVoice.shown]) and its upload
     * with the upload route's receipt are both in; null until then.
     */
    val ready: HeldVoice?

    /** "Read the transcript before sending" is off and the tidy-up is done: the words may go at once. */
    val autoSend: Boolean

    /** The mic: starts a recording, or stops the one under way. */
    fun toggle()

    /** Drops the recording, its upload with it. */
    fun remove()

    /** The words went: the draft is cleared and the upload kept, since the reply names it. */
    fun sent()

    /** The recording bar or the transcript block, under the field; [onSubmit] is its Send. */
    @Composable
    fun Area(onSubmit: () -> Unit)
}

/** Makes the recorder for one card. */
interface CardVoiceRecorders {
    /** Null when voice messages are not available to this card. */
    @Composable
    fun rememberFor(target: CardVoiceTarget): CardVoiceRecorder?
}

private object NoCardVoice : CardVoiceRecorders {
    @Composable
    override fun rememberFor(target: CardVoiceTarget): CardVoiceRecorder? = null
}

/** The voice recorders the cards use; none by default. */
val LocalCardVoice = staticCompositionLocalOf<CardVoiceRecorders> { NoCardVoice }

/** The recorder for [target], or null — always null for a card with no chat to send to. */
@Composable
fun rememberCardVoice(target: CardVoiceTarget?): CardVoiceRecorder? {
    if (target?.sessionId == null) return null
    return LocalCardVoice.current.rememberFor(target)?.takeIf { it.enabled || it.recording || it.hasDraft }
}

/**
 * `CardVoiceMicButton`: the mic beside a card's field, at the app's small icon-button size (24 dp,
 * 22 dp on a phone). Shown blocked (with the reason as its label) while words are typed or a
 * recording waits: a reply is typed or spoken, never both.
 */
@Composable
fun CardVoiceMic(voice: CardVoiceRecorder?, typed: String, hasImages: Boolean = false, enabled: Boolean = true, tag: String = "card-voice-mic") {
    val state = cardMicState(voice?.enabled == true, typed, voice?.hasDraft == true, voice?.recording == true, hasImages)
    if (voice == null || state is CardMicState.Hidden) return
    val tokens = LocalPpmTokens.current
    val (label, blocked, recording) = when (state) {
        is CardMicState.Ready -> Triple(state.label, false, false)
        is CardMicState.Recording -> Triple(state.label, false, true)
        is CardMicState.Blocked -> Triple(state.label, true, false)
        CardMicState.Hidden -> return
    }
    val shape = RoundedCornerShape(999.dp)
    Box(
        Modifier
            .size(if (LocalPpmMobile.current) 22.dp else 24.dp)
            .testTag(tag)
            .ppmClickable(enabled = enabled, shape = shape, onClickLabel = label) { if (!blocked) voice.toggle() }
            .then(if (recording) Modifier.background(tokens.error.color, shape) else Modifier)
            .semantics {
                contentDescription = label
                stateDescription = when {
                    recording -> "recording"
                    blocked -> "blocked"
                    else -> "ready"
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val tint = when {
            recording -> Color.White
            blocked || !enabled -> tokens.text2.opacity(0.4).color
            else -> tokens.text2.color
        }
        PpmIcon(ProductIcon.Mic, 14.dp, tint)
    }
}

/**
 * `HeldVoiceChip`: a spoken answer held in a field — its words are in the field — with a × that
 * keeps the words and drops the recording (they then go as typed words).
 */
@Composable
fun HeldVoiceChip(held: HeldVoice, onDrop: () -> Unit, enabled: Boolean = true) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .heightIn(min = if (LocalPpmMobile.current) 26.dp else 28.dp)
            .testTag("card-held-voice")
            .cssBorder(tokens.border.color, shape)
            .padding(start = 8.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(ProductIcon.Mic, 12.dp, tokens.accent.color)
        val secs = held.durationSec.toInt().coerceAtLeast(0)
        BasicText("Voice reply · ${secs / 60}:${(secs % 60).toString().padStart(2, '0')}", style = ppmText(12f).copy(color = tokens.text2.color))
        Box(
            Modifier
                .size(if (LocalPpmMobile.current) 22.dp else 24.dp)
                .ppmClickable(enabled = enabled, shape = RoundedCornerShape(999.dp), onClickLabel = "Send as typed words, without the recording") { onDrop() }
                .semantics { contentDescription = "Send as typed words, without the recording" },
            contentAlignment = Alignment.Center,
        ) { PpmIcon(ProductIcon.X, 12.dp, tokens.text2.color) }
    }
}
