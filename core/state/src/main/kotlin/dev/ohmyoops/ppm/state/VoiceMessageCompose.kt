package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.VoiceMessage
import dev.ohmyoops.ppm.protocol.VoicePart
import dev.ohmyoops.ppm.protocol.VoiceTimings
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One state the send button can be in because of the voice draft (`VoiceGate`). */
enum class VoiceGate { NONE, TRANSCRIBING, UPLOADING, READY, FAILED }

/** What a press of Send does about the voice draft (`decideVoiceSend`). */
enum class VoiceSendDecision {
    /** Go now. */
    SEND,

    /** Remember the press and go once the draft is ready. */
    QUEUE,

    /** Do nothing: the transcript was emptied. */
    HOLD,

    /** The draft failed: a voice whose upload or transcript failed is never sent. */
    REFUSE,
}

/** What the auto-send does for one draft (`autoSendStep`). */
enum class VoiceAutoSendStep { SEND, WAIT, IDLE }

/** How to answer a failed transcript request, by the server's code (`transcriptFailureAction`). */
enum class VoiceFailureAction {
    /** Drop the draft and offer to install Whisper. */
    WHISPER_MISSING,

    /** Turned off elsewhere: say so, and keep the draft as a failure. */
    TURNED_OFF,

    /** Shown on the block with Retry and Remove. */
    FAILED,
}

/**
 * The composer's voice-message decisions (`voice-message-compose.ts`, `voice-message-timings.ts`),
 * apart from the UI so they can be tested.
 */
object VoiceCompose {
    /** Where one recording is: transcript and upload run side by side. */
    fun gate(transcript: TranscriptStatus?, upload: UploadStatus?): VoiceGate {
        if (transcript == null || upload == null) return VoiceGate.NONE
        if (transcript == TranscriptStatus.ERROR || upload == UploadStatus.ERROR) return VoiceGate.FAILED
        if (transcript == TranscriptStatus.PROCESSING) return VoiceGate.TRANSCRIBING
        if (upload == UploadStatus.UPLOADING) return VoiceGate.UPLOADING
        return VoiceGate.READY
    }

    enum class TranscriptStatus { PROCESSING, READY, ERROR }

    enum class UploadStatus { UPLOADING, DONE, ERROR }

    /**
     * What pressing Send does (`decideVoiceSend`). Pressing it while the voice is still being
     * transcribed is the choice to send without reading, even with review on.
     */
    fun decideSend(gate: VoiceGate, transcriptBlank: Boolean): VoiceSendDecision = when (gate) {
        VoiceGate.NONE -> VoiceSendDecision.SEND
        VoiceGate.FAILED -> VoiceSendDecision.REFUSE
        VoiceGate.UPLOADING -> if (transcriptBlank) VoiceSendDecision.HOLD else VoiceSendDecision.QUEUE
        VoiceGate.TRANSCRIBING -> VoiceSendDecision.QUEUE
        VoiceGate.READY -> if (transcriptBlank) VoiceSendDecision.HOLD else VoiceSendDecision.SEND
    }

    /** With review off, a ready draft that was tidied sends the whole message by itself (`shouldAutoSend`). */
    fun shouldAutoSend(gate: VoiceGate, reviewBeforeSend: Boolean, cleaned: Boolean): Boolean =
        gate == VoiceGate.READY && !reviewBeforeSend && cleaned

    /** The auto-send's next step for one draft (`autoSendStep`). */
    fun autoSendStep(ready: Boolean, draftId: String?, attemptedId: String?, queued: Boolean, blocked: Boolean): VoiceAutoSendStep {
        if (draftId == null || !ready || attemptedId == draftId || queued) return VoiceAutoSendStep.IDLE
        return if (blocked) VoiceAutoSendStep.WAIT else VoiceAutoSendStep.SEND
    }

    /** The message text: what was typed, then the voice part, always last (`composeVoiceContent`). */
    fun content(typed: String, voice: VoicePart?): String {
        if (voice == null) return typed
        val part = VoiceMessage.encode(voice)
        val head = typed.trim()
        return if (head.isNotEmpty()) "$head\n\n$part" else part
    }

    private val SPACES = Regex("\\s+")

    /** Whether the user changed the transcript before sending; whitespace alone, or Whisper's own text, is no change (`transcriptWasEdited`). */
    fun transcriptWasEdited(shown: String, sent: String, raw: String? = null): Boolean {
        fun norm(text: String) = text.replace(SPACES, " ").trim()
        val a = norm(shown)
        val b = norm(sent)
        if (raw != null && norm(raw) == b) return false
        return a.isNotEmpty() && b.isNotEmpty() && a != b
    }

    private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss").withZone(ZoneOffset.UTC)

    /** `voice-<timestamp>.<ext>`, the extension from the recorder's type (`voiceFileName`). */
    fun fileName(mimeType: String, now: Instant = Instant.now()): String {
        val type = mimeType.lowercase(Locale.ROOT)
        val ext = when {
            "webm" in type -> "webm"
            "ogg" in type -> "ogg"
            "mp4" in type || "aac" in type || "m4a" in type -> "m4a"
            "wav" in type -> "wav"
            else -> "webm"
        }
        return "voice-${STAMP.format(now)}.$ext"
    }

    private fun secs(ms: Double) = "%.1fs".format(Locale.ROOT, maxOf(0.0, ms) / 1000)

    /** "Transcribed 2.8s · tidied 1.1s · read it, then send" (`transcriptFooter`). */
    fun footer(transcribeMs: Double, cleanupMs: Double, cleaned: Boolean, reviewBeforeSend: Boolean): String {
        val parts = mutableListOf("Transcribed ${secs(transcribeMs)}")
        if (cleaned) parts += "tidied ${secs(cleanupMs)}"
        parts += if (reviewBeforeSend || !cleaned) "read it, then send" else "sending when ready"
        return parts.joinToString(" · ")
    }

    /** By the server's code, never by the status alone: a 409 is also "turned off". */
    fun failureAction(code: String?): VoiceFailureAction = when (code) {
        "whisper_missing" -> VoiceFailureAction.WHISPER_MISSING
        "voice_messages_off" -> VoiceFailureAction.TURNED_OFF
        else -> VoiceFailureAction.FAILED
    }

    /** Upload and the reply's way back: the round trip less the server's work after reading the body (`uploadMs`). */
    fun uploadMs(t: VoiceTimings): Double {
        val server = t.serverMs ?: return maxOf(0.0, t.requestMs - t.transcribeMs - t.cleanupMs - (t.convertMs ?: 0.0))
        return maxOf(0.0, t.requestMs - (server - (t.receiveMs ?: 0.0)))
    }

    /** From the moment recording stopped until the transcript was there (`totalMs`). */
    fun totalMs(t: VoiceTimings): Double = t.browserConvertMs + t.requestMs

    /** "4.2s · Whisper 2.8s · Haiku 1.1s", or "as heard" (`timingSummary`). */
    fun timingSummary(t: VoiceTimings): String {
        val haiku = when {
            t.cleaned -> "Haiku ${secs(t.cleanupMs)}"
            t.cleanupSkipped -> "as heard"
            else -> "Haiku didn't tidy"
        }
        return "${secs(totalMs(t))} · Whisper ${secs(t.transcribeMs)} · $haiku"
    }

    /** Every step with its seconds (`timingRows`); the first is this device's conversion, the web's "in the browser". */
    fun timingRows(t: VoiceTimings): List<Pair<String, String>> = listOf(
        "Convert on this device" to secs(t.browserConvertMs),
        "Upload and reply" to secs(uploadMs(t)),
        "Convert on the host" to (t.convertMs?.let(::secs) ?: "—"),
        "Whisper (speech to text)" to secs(t.transcribeMs),
        "Claude Haiku (tidy-up)" to when {
            t.cleaned -> secs(t.cleanupMs)
            t.cleanupSkipped -> "not used: sent as heard, with hints"
            else -> "didn't tidy after ${secs(t.cleanupMs)}"
        },
        "Total" to secs(totalMs(t)),
    )

    /** Whisper's own text when the clean-up changed it, for the details; null when there is nothing to compare (`originalToShow`). */
    fun originalToShow(cleaned: Boolean, raw: String?, shown: String): String? {
        val r = raw?.trim()
        return if (cleaned && !r.isNullOrEmpty() && r != shown.trim()) r else null
    }
}
