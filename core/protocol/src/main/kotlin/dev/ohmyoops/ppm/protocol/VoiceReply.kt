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
    /** The voice model chosen to read; null = Supertonic 3, as is a server with only that one. */
    val model: String? = null,
) {
    companion object {
        const val SPEED_MIN = 0.8
        const val SPEED_MAX = 1.3

        fun from(json: JsonElement?, voices: Int = 10): VoiceReplyConfig {
            val model = json["model"].string?.takeIf { it.isNotEmpty() && it != TtsStatus.DEFAULT_MODEL }
            // Another model has its own voice list, which this row does not carry.
            val sid = json["sid"].int?.takeIf { it >= 0 && (model != null || it < voices) } ?: 0
            val speed = json["speed"].double?.takeIf { it.isFinite() }
                ?.let { Math.round(it.coerceIn(SPEED_MIN, SPEED_MAX) * 100) / 100.0 } ?: 1.0
            return VoiceReplyConfig(
                enabled = json["enabled"].bool,
                `when` = if (json["when"].string == "always") "always" else "voice",
                engine = if (json["engine"].string == "host") "host" else "browser",
                sid = sid,
                speed = speed,
                quality = if (json["quality"].string == "fast") "fast" else "high",
                model = model,
            )
        }
    }
}

/** One preset voice of the host's model. */
data class TtsVoice(val sid: Int, val name: String, val gender: String)

/** An install in progress, or the last one. */
data class TtsJob(
    val phase: String,
    val receivedBytes: Long,
    val totalBytes: Long,
    val done: Boolean,
    val error: String?,
    /** The model being installed; null from a server with only one. */
    val modelId: String? = null,
)

/** A voice model's license (`kind`: `openRail`, `apache2`, `mit`). */
data class TtsLicense(
    val name: String,
    val url: String,
    val kind: String,
    val notice: String,
    val caveats: List<String>,
    val restrictions: List<String>,
)

/** One voice model the host can install. [int8Supported] false: this host's CPU cannot run it. */
data class TtsModel(
    val id: String,
    val name: String,
    val engine: String,
    val langs: List<String>,
    val voices: List<TtsVoice>,
    val defaultVoice: Int,
    val license: TtsLicense,
    val installed: Boolean,
    val downloadBytes: Long,
    val cpuNote: String,
    val int8Supported: Boolean,
) {
    /** Speed and quality apply to the Supertonic engine only; the others read at their own pace. */
    val tunable: Boolean get() = engine == "supertonic"
}

/** The model and voice replies are read with now. */
data class TtsReads(val model: String, val sid: Int)

private fun ttsVoices(json: JsonElement?): List<TtsVoice> = json.array.orEmpty().mapNotNull { v ->
    v["sid"].int?.let { TtsVoice(it, v["name"].string?.takeIf(String::isNotEmpty) ?: "Voice $it", v["gender"].string ?: "female") }
}

private fun strings(json: JsonElement?): List<String> = json.array.orEmpty().mapNotNull { it.string }

private fun ttsModel(json: JsonElement): TtsModel? {
    val id = json["id"].string?.takeIf { it.isNotEmpty() } ?: return null
    val license = json["license"]
    return TtsModel(
        id = id,
        name = json["name"].string ?: id,
        engine = json["engine"].string.orEmpty(),
        langs = strings(json["langs"]),
        voices = ttsVoices(json["voices"]),
        defaultVoice = json["defaultVoice"].int ?: 0,
        license = TtsLicense(
            license["name"].string.orEmpty(),
            license["url"].string.orEmpty(),
            license["kind"].string.orEmpty(),
            license["notice"].string.orEmpty(),
            strings(license["caveats"]),
            strings(license["restrictions"]),
        ),
        installed = json["installed"].bool == true,
        downloadBytes = json["downloadBytes"].long ?: 0,
        cpuNote = json["cpuNote"].string.orEmpty(),
        int8Supported = json["int8Supported"].bool != false,
    )
}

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
    /** Empty from a server with Supertonic 3 only. */
    val models: List<TtsModel> = emptyList(),
    val reads: TtsReads? = null,
) {
    /** An install still running: Settings follows it every second. */
    val running: Boolean get() = job != null && !job.done

    /** The model the settings ask for. */
    val chosenId: String get() = settings.model ?: DEFAULT_MODEL
    val chosen: TtsModel? get() = models.find { it.id == chosenId }

    /** The installed models this host can run. */
    val usable: List<TtsModel> get() = models.filter { it.installed && it.int8Supported }
    val readsModel: TtsModel? get() = models.find { it.id == reads?.model }

    /** The model the voice and quality rows are about. */
    val shown: TtsModel? get() = usable.find { it.id == chosenId } ?: readsModel

    /**
     * What picking [id] to read with saves; null when it is the one shown already or cannot run.
     * The voice stays only between models with the same voices.
     */
    fun pickPatch(id: String): JsonObject? {
        val next = usable.find { it.id == id } ?: return null
        val from = shown
        if (next.id == from?.id) return null
        val same = from != null && from.voices.map { it.name } == next.voices.map { it.name }
        return voiceReplyPatch(model = next.id, sid = if (same) settings.sid else next.defaultVoice)
    }

    companion object {
        const val DEFAULT_MODEL = "supertonic-3"

        fun from(json: JsonElement?): TtsStatus? {
            if (json !is JsonObject) return null
            val voices = ttsVoices(json["voices"])
            val job = json["job"].takeIf { it is JsonObject }?.let { j ->
                TtsJob(j["phase"].string.orEmpty(), j["receivedBytes"].long ?: 0, j["totalBytes"].long ?: 0, j["done"].bool == true, j["error"].string, j["modelId"].string)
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
                restrictions = strings(json["restrictions"]),
                ffmpeg = json["ffmpeg"].bool == true,
                settings = VoiceReplyConfig.from(json["settings"], voices.size.takeIf { it > 0 } ?: 10),
                models = json["models"].array.orEmpty().mapNotNull(::ttsModel),
                reads = json["reads"]["model"].string?.let { TtsReads(it, json["reads"]["sid"].int ?: 0) },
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
    model: String? = null,
): JsonObject = JsonObject(
    buildMap {
        model?.let { put("model", JsonPrimitive(it)) }
        enabled?.let { put("enabled", JsonPrimitive(it)) }
        `when`?.let { put("when", JsonPrimitive(it)) }
        engine?.let { put("engine", JsonPrimitive(it)) }
        sid?.let { put("sid", JsonPrimitive(it)) }
        speed?.let { put("speed", JsonPrimitive(it)) }
        quality?.let { put("quality", JsonPrimitive(it)) }
    },
)
