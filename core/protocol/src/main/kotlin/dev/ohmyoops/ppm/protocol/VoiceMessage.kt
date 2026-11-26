package dev.ohmyoops.ppm.protocol

/**
 * A voice message's part of a chat message (`shared/voice-message.ts`): one marker line, the note
 * for the model, then the transcript, always last in the text.
 *
 *     [Voice message (0:42), transcribed below; the audio needs no opening: /abs/path/to/audio.wav]
 *     (Transcribed automatically from speech, …)
 *     the transcript, on as many lines as it takes
 *
 * The bubble reads the same marker back to draw a player.
 */
data class VoicePart(val path: String, val durationSec: Int, val transcript: String)

object VoiceMessage {
    /** `VOICE_MAX_SECONDS`: the longest recording the composer accepts. */
    const val MAX_SECONDS = 120

    /** Written under the marker for the model, never shown (`VOICE_NOTE`). */
    const val NOTE = "(Transcribed automatically from speech, so words may be misheard, especially technical terms and names. " +
        "Read it in context; where something does not make sense, ask instead of guessing.)"

    private const val MARKER_PREFIX = "[Voice message ("
    private val MARKER = Regex("""^\[Voice message \((\d+):(\d{2})\), transcribed below; the audio needs no opening: (.+)]$""")

    // `[^\S\r\n]`: JavaScript's white space other than a line break, before a forged marker's bracket.
    private val FORGED_MARKER = Regex(
        "^([\\t\\u000B\\f \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]*)\\[Voice message \\(",
        RegexOption.MULTILINE,
    )
    private val STORED_PATH = Regex("""[/\\]uploads[/\\]([^/\\]+)$""")
    private val STORED_NAME = Regex("""^[A-Za-z0-9._-]+\.(webm|ogg|oga|opus|m4a|mp4|wav|mp3)$""", RegexOption.IGNORE_CASE)

    /** 42 -> "0:42", 125 -> "2:05" (`formatVoiceDuration`); negative or non-finite is 0:00. */
    fun formatDuration(sec: Double): String {
        val total = if (sec.isFinite()) maxOf(0L, Math.round(sec)) else 0L
        return "${total / 60}:${(total % 60).toString().padStart(2, '0')}"
    }

    fun formatDuration(sec: Int): String = formatDuration(sec.toDouble())

    /** The marker line alone; a path never carries a line break into it (`voiceMarkerLine`). */
    fun markerLine(path: String, durationSec: Int): String {
        val safe = path.replace(Regex("[\\r\\n]+"), " ").jsTrim()
        return "$MARKER_PREFIX${formatDuration(durationSec)}), transcribed below; the audio needs no opening: $safe]"
    }

    /**
     * Marker + note + transcript (`encodeVoicePart`). A transcript line shaped like a marker gets a
     * zero-width space before its bracket, so it can never move the voice part onto its own path.
     */
    fun encode(part: VoicePart): String {
        val transcript = FORGED_MARKER.replace(part.transcript.jsTrim()) { "${it.groupValues[1]}​[Voice message (" }
        return "${markerLine(part.path, part.durationSec)}\n$NOTE\n$transcript"
    }

    /** The text above the voice part and the part, found at the LAST whole marker line (`splitVoiceMessage`). */
    data class Split(val before: String, val voice: VoicePart?)

    fun split(text: String): Split {
        val lines = text.split("\n")
        for (i in lines.indices.reversed()) {
            val line = lines[i].removeSuffix("\r")
            if (!line.startsWith(MARKER_PREFIX)) continue
            val m = MARKER.find(line) ?: continue
            val duration = m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
            val below = lines.subList(i + 1, lines.size).toMutableList()
            if (below.firstOrNull()?.removeSuffix("\r") == NOTE) below.removeAt(0)
            return Split(
                lines.subList(0, i).joinToString("\n").jsTrim(),
                VoicePart(m.groupValues[3], duration, below.joinToString("\n").jsTrim()),
            )
        }
        return Split(text, null)
    }

    /**
     * Whether [path] is a recording PPM itself stored (`isStoredVoicePath`): directly in an `uploads`
     * folder, named as the upload routes name one, with an audio extension. The bubble plays no other.
     */
    fun isStoredPath(path: String): Boolean {
        val name = STORED_PATH.find(path)?.groupValues?.get(1) ?: return false
        return STORED_NAME.matches(name) && !name.startsWith(".")
    }

    /** Typed text then the transcript, for a title, a recall or a quote (`voicePlainText`). */
    fun plainText(text: String): String {
        val (before, voice) = split(text)
        if (voice == null) return text
        return listOf(before, voice.transcript).filter { it.isNotEmpty() }.joinToString("\n\n")
    }
}
