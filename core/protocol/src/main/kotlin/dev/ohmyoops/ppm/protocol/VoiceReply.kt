package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.text.Normalizer

/*
 * Voice replies (ppm/156, `voice-reply-settings.ts`, `voice-reply-events.ts`, `voice-reply-client.ts`):
 * an answer read aloud, by the phone's own voice or by the PPM voice installed on the host. An
 * older server has no `/api/speech/tts`: the phone's voice still reads.
 */

/** `VoiceReplyConfig`, normalized as `normalizeVoiceReplyConfig` does. [enabled] null = never chosen = off. */
data class VoiceReplyConfig(
    val enabled: Boolean? = null,
    /** `voice` (after a voice message) or `always`. */
    val `when`: String = "voice",
    /** `browser` (the phone's voice, the default) or `host` (the PPM voice). */
    val engine: String = "browser",
    val sid: Int = 0,
    val speed: Double = 1.0,
    /** `high` or `fast`. */
    val quality: String = "high",
) {
    companion object {
        const val SPEED_MIN = 0.8
        const val SPEED_MAX = 1.3

        fun from(json: JsonElement?, voices: Int = 10): VoiceReplyConfig {
            val sid = json["sid"].int?.takeIf { it in 0 until voices } ?: 0
            val speed = json["speed"].double?.takeIf { it.isFinite() }
                ?.let { Math.round(it.coerceIn(SPEED_MIN, SPEED_MAX) * 100) / 100.0 } ?: 1.0
            return VoiceReplyConfig(
                enabled = json["enabled"].bool,
                `when` = if (json["when"].string == "always") "always" else "voice",
                engine = if (json["engine"].string == "host") "host" else "browser",
                sid = sid,
                speed = speed,
                quality = if (json["quality"].string == "fast") "fast" else "high",
            )
        }
    }
}

/** One preset voice of the host's model. */
data class TtsVoice(val sid: Int, val name: String, val gender: String)

/** An install in progress, or the last one. */
data class TtsJob(val phase: String, val receivedBytes: Long, val totalBytes: Long, val done: Boolean, val error: String?)

/** `GET /api/speech/tts/status` (`TtsStatusView`). */
data class TtsStatus(
    val supported: Boolean = false,
    val installed: Boolean = false,
    val modelId: String = "",
    val downloadBytes: Long = 0,
    val licenseName: String = "",
    val licenseUrl: String = "",
    val job: TtsJob? = null,
    val missingTool: String? = null,
    val voices: List<TtsVoice> = emptyList(),
    val restrictions: List<String> = emptyList(),
    val ffmpeg: Boolean = false,
    val settings: VoiceReplyConfig = VoiceReplyConfig(),
) {
    /** An install still running: Settings follows it every second. */
    val running: Boolean get() = job != null && !job.done

    companion object {
        fun from(json: JsonElement?): TtsStatus? {
            if (json !is JsonObject) return null
            val voices = json["voices"].array.orEmpty().mapNotNull { v ->
                v["sid"].int?.let { TtsVoice(it, v["name"].string ?: "Voice $it", v["gender"].string ?: "female") }
            }
            val job = json["job"].takeIf { it is JsonObject }?.let { j ->
                TtsJob(j["phase"].string.orEmpty(), j["receivedBytes"].long ?: 0, j["totalBytes"].long ?: 0, j["done"].bool == true, j["error"].string)
            }
            return TtsStatus(
                supported = json["supported"].bool == true,
                installed = json["installed"].bool == true,
                modelId = json["modelId"].string.orEmpty(),
                downloadBytes = json["downloadBytes"].long ?: 0,
                licenseName = json["license"]["name"].string.orEmpty(),
                licenseUrl = json["license"]["url"].string.orEmpty(),
                job = job,
                missingTool = json["missingTool"].string,
                voices = voices,
                restrictions = json["restrictions"].array.orEmpty().mapNotNull { it.string },
                ffmpeg = json["ffmpeg"].bool == true,
                settings = VoiceReplyConfig.from(json["settings"], voices.size.takeIf { it > 0 } ?: 10),
            )
        }
    }
}

/** A stored voice reply (`VoiceReplyEntry`): [path] plays through the uploads route. */
data class VoiceReplyEntry(val path: String, val durationSec: Double, val lang: String, val sid: Int) {
    companion object {
        fun from(json: JsonElement?): VoiceReplyEntry? {
            val path = json["path"].string?.takeIf { it.isNotEmpty() } ?: return null
            return VoiceReplyEntry(path, json["durationSec"].double ?: 0.0, json["lang"].string.orEmpty(), json["sid"].int ?: 0)
        }
    }
}

/** `POST /api/speech/voice-replies/speak`: the stored reply, or the stream it is now being read into. */
data class SpeakAnswer(val entry: VoiceReplyEntry?, val streamId: String?, val keys: List<String>) {
    companion object {
        fun from(json: JsonElement?) = SpeakAnswer(
            VoiceReplyEntry.from(json["entry"]),
            json["streamId"].string,
            json["keys"].array.orEmpty().mapNotNull { it.string },
        )
    }
}

/** `voice-reply:ready` on `/ws/global`: a reply was made and stored under [keys]. */
data class VoiceReplyReady(val sessionId: String, val keys: List<String>, val entry: VoiceReplyEntry, val requested: Boolean) {
    companion object {
        fun from(json: JsonElement?): VoiceReplyReady? {
            val session = json["sessionId"].string?.takeIf { it.isNotEmpty() } ?: return null
            val entry = VoiceReplyEntry.from(json) ?: return null
            return VoiceReplyReady(session, json["keys"].array.orEmpty().mapNotNull { it.string }, entry, json["requested"].bool == true)
        }
    }
}

/** How a chat finds the reply of an answer (`voice-reply-events.ts`). */
object VoiceReplyKeys {
    fun forVoice(path: String) = "voice:$path"
    fun forTurn(turnId: String) = "turn:$turnId"
    fun forText(text: String) = "text:" + answerTextHash(text)

    /** Every key an answer may find its reply under, most specific first (`voiceReplyKeysOf`). */
    fun of(text: String, turnId: String? = null, voicePath: String? = null): List<String> = buildList {
        if (!voicePath.isNullOrEmpty()) add(forVoice(voicePath))
        if (!turnId.isNullOrEmpty()) add(forTurn(turnId))
        if (text.isNotBlank()) add(forText(text))
    }

    /**
     * cyrb53 of the text with every whitespace removed, NFC (`answerTextHash`), as the server keys
     * it: 32-bit `Math.imul` is Kotlin's Int multiplication, `>>>` is `ushr`.
     */
    fun answerTextHash(text: String): String {
        val s = Normalizer.normalize(text, Normalizer.Form.NFC).replace(JS_SPACE, "")
        var h1 = 0xdeadbeef.toInt()
        var h2 = 0x41c6ce57
        for (ch in s) {
            h1 = (h1 xor ch.code) * 2654435761L.toInt()
            h2 = (h2 xor ch.code) * 1597334677
        }
        h1 = ((h1 xor (h1 ushr 16)) * 2246822507L.toInt()) xor ((h2 xor (h2 ushr 13)) * 3266489909L.toInt())
        h2 = ((h2 xor (h2 ushr 16)) * 2246822507L.toInt()) xor ((h1 xor (h1 ushr 13)) * 3266489909L.toInt())
        val value = 4294967296L * (2097151L and h2.toLong()) + (h1.toLong() and 0xffffffffL)
        return value.toString(16)
    }

    /** JavaScript's `\s`: Unicode spaces and line ends, plus BOM. */
    private val JS_SPACE = Regex("[\\s\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000\\ufeff]+")
}

/** What a settings save sends (`VoiceReplyPatch`): only the fields set. */
fun voiceReplyPatch(
    enabled: Boolean? = null,
    `when`: String? = null,
    engine: String? = null,
    sid: Int? = null,
    speed: Double? = null,
    quality: String? = null,
): JsonObject = JsonObject(
    buildMap {
        enabled?.let { put("enabled", JsonPrimitive(it)) }
        `when`?.let { put("when", JsonPrimitive(it)) }
        engine?.let { put("engine", JsonPrimitive(it)) }
        sid?.let { put("sid", JsonPrimitive(it)) }
        speed?.let { put("speed", JsonPrimitive(it)) }
        quality?.let { put("quality", JsonPrimitive(it)) }
    },
)
