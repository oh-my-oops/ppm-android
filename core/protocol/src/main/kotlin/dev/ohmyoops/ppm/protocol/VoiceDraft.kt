package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Each step's milliseconds, as the line under the transcript shows them (`StoredVoiceTimings`). */
data class VoiceTimings(
    /** Turning the recording into 16 kHz WAV on this device (the web's `browserConvertMs`). */
    val browserConvertMs: Double,
    val requestMs: Double,
    val serverMs: Double? = null,
    val receiveMs: Double? = null,
    val convertMs: Double? = null,
    val transcribeMs: Double,
    val cleanupMs: Double,
    val cleaned: Boolean,
    val cleanupSkipped: Boolean = false,
) {
    fun toJson(): JsonObject = buildJsonObject {
        putMs("browserConvertMs", browserConvertMs)
        putMs("requestMs", requestMs)
        serverMs?.let { putMs("serverMs", it) }
        receiveMs?.let { putMs("receiveMs", it) }
        convertMs?.let { putMs("convertMs", it) }
        putMs("transcribeMs", transcribeMs)
        putMs("cleanupMs", cleanupMs)
        put("cleaned", cleaned)
        if (cleanupSkipped) put("cleanupSkipped", true)
    }

    companion object {
        /** `parseTimings`: the four required figures and `cleaned`, the server's own optional ones dropped alone when wrong. */
        fun from(value: JsonElement?): VoiceTimings? {
            if (value !is JsonObject) return null
            return VoiceTimings(
                browserConvertMs = ms(value["browserConvertMs"]) ?: return null,
                requestMs = ms(value["requestMs"]) ?: return null,
                serverMs = ms(value["serverMs"]),
                receiveMs = ms(value["receiveMs"]),
                convertMs = ms(value["convertMs"]),
                transcribeMs = ms(value["transcribeMs"]) ?: return null,
                cleanupMs = ms(value["cleanupMs"]) ?: return null,
                cleaned = value["cleaned"].bool ?: return null,
                cleanupSkipped = value["cleanupSkipped"].bool == true,
            )
        }
    }
}

/** The transcript as it stood (`StoredVoiceTranscript`): present once Whisper (and the clean-up) answered. */
data class StoredVoiceTranscript(
    /** What is in the box now, edited or not. */
    val text: String,
    /** What PPM put in the box. */
    val shown: String,
    /** Whisper's own text, before the clean-up. */
    val raw: String? = null,
    val cleaned: Boolean,
    val cleanupSkipped: Boolean = false,
    val cleanupError: String? = null,
    val transcribeMs: Double,
    val cleanupMs: Double,
    val timings: VoiceTimings? = null,
)

/**
 * The composer's voice message as a chat draft keeps it (`StoredVoiceDraft` in
 * `shared/voice-draft.ts`), in `chat_drafts.voice`: the uploaded recording and, once it came, the
 * transcript. Checked on the way in, as user data every device of the user loads.
 */
data class StoredVoiceDraft(val path: String, val durationSec: Int, val transcript: StoredVoiceTranscript? = null) {
    fun toJson(): JsonObject = buildJsonObject {
        put("path", path)
        put("durationSec", durationSec)
        val t = transcript ?: return@buildJsonObject
        put(
            "transcript",
            buildJsonObject {
                put("text", t.text)
                put("shown", t.shown)
                put("cleaned", t.cleaned)
                putMs("transcribeMs", t.transcribeMs)
                putMs("cleanupMs", t.cleanupMs)
                t.raw?.let { put("raw", it) }
                if (t.cleanupSkipped) put("cleanupSkipped", true)
                t.cleanupError?.takeIf { it.isNotEmpty() }?.let { put("cleanupError", it) }
                t.timings?.let { put("timings", it.toJson()) }
            },
        )
    }

    companion object {
        /** `VOICE_DRAFT_MAX_TEXT`: longer text is cut, like typed text. */
        const val MAX_TEXT = 20_000
        private const val MAX_ERROR = 2_000
        private const val MAX_PATH = 4_096
        private const val MAX_DURATION_SEC = 3_600.0

        private fun text(value: JsonElement?, max: Int): String? = value.string?.let { if (it.length > max) it.substring(0, max) else it }

        private fun transcript(value: JsonElement?): StoredVoiceTranscript? {
            if (value !is JsonObject) return null
            val raw = text(value["raw"], MAX_TEXT)
            return StoredVoiceTranscript(
                text = text(value["text"], MAX_TEXT) ?: return null,
                shown = text(value["shown"], MAX_TEXT) ?: return null,
                raw = raw,
                cleaned = value["cleaned"].bool ?: return null,
                cleanupSkipped = value["cleanupSkipped"].bool == true,
                cleanupError = text(value["cleanupError"], MAX_ERROR)?.takeIf { it.isNotEmpty() },
                transcribeMs = ms(value["transcribeMs"]) ?: return null,
                cleanupMs = ms(value["cleanupMs"]) ?: return null,
                timings = VoiceTimings.from(value["timings"]),
            )
        }

        /**
         * The voice draft in [value], or null when there is none or it is not one PPM wrote
         * (`parseStoredVoiceDraft`). A transcript that does not parse is dropped alone, so the chip
         * still comes back with "Transcribe again".
         */
        fun from(value: JsonElement?): StoredVoiceDraft? {
            if (value !is JsonObject) return null
            val path = value["path"].string ?: return null
            if (path.length > MAX_PATH || !VoiceMessage.isStoredPath(path)) return null
            val duration = value["durationSec"].double ?: return null
            if (!duration.isFinite() || duration < 0 || duration > MAX_DURATION_SEC) return null
            return StoredVoiceDraft(path, Math.round(duration).toInt(), transcript(value["transcript"]))
        }
    }
}

/** A figure of milliseconds: a finite number from 0 to a day. */
internal fun ms(value: JsonElement?): Double? = value.double?.takeIf { it.isFinite() && it >= 0 && it <= 86_400_000.0 }

/** Whole milliseconds as an integer, as JavaScript prints them; anything else as it is. */
internal fun JsonObjectBuilder.putMs(key: String, value: Double) {
    if (value == Math.floor(value) && value < 9e15) put(key, value.toLong()) else put(key, value)
}
