package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where a voice message was recorded (`VoiceSurface`): PPM's chat box, or the Assistant's Telegram bot. */
enum class VoiceSurface(val wire: String) {
    COMPOSER("composer"),
    TELEGRAM("telegram"),
}

/** What happens to Whisper's text before it is sent (`VoiceTranscriptFix`). */
enum class VoiceTranscriptFix(val wire: String) {
    /** Tidied by Claude Haiku first. */
    HAIKU("haiku"),

    /** Sent as heard, with hints the server attaches. */
    HINTS("hints"),
    ;

    companion object {
        fun of(wire: String?): VoiceTranscriptFix? = entries.firstOrNull { it.wire == wire }
    }
}

/** A correction learned for a project (`LearnedWord`): [from] was heard, [word] was meant. */
data class LearnedWord(
    val word: String,
    val from: String,
    val at: String,
    /** `edit`, `cleanup` or `chat`; null for an entry from before self-learning (an edit). */
    val source: String? = null,
    val hits: Int? = null,
    /** `term` or `phrase`. */
    val kind: String? = null,
    val lastUsedAt: String? = null,
) {
    companion object {
        fun from(value: JsonElement?): LearnedWord? {
            val word = value["word"].string ?: return null
            val from = value["from"].string ?: return null
            return LearnedWord(word, from, value["at"].string.orEmpty(), value["source"].string, value["hits"].int, value["kind"].string, value["lastUsedAt"].string)
        }
    }
}

/** A learned word the user undid (`BlockedWord`); [stillLearning] when it was stopped while still being counted. */
data class BlockedWord(val word: String, val from: String, val at: String, val stillLearning: Boolean = false) {
    companion object {
        fun from(value: JsonElement?): BlockedWord? {
            val word = value["word"].string ?: return null
            val at = value["at"].string ?: return null
            return BlockedWord(word, value["from"].string.orEmpty(), at, value["learning"].array?.isNotEmpty() == true)
        }
    }
}

/** A pair still being counted (`LearningPair`). */
data class LearningPair(val from: String, val to: String, val hits: Int, val at: String, val source: String, val chats: Int) {
    companion object {
        fun from(value: JsonElement?): LearningPair? {
            val to = value["to"].string ?: return null
            val from = value["from"].string ?: return null
            val hits = value["hits"].double ?: return null
            val at = value["at"].string ?: return null
            return LearningPair(from, to, hits.toInt(), at, if (value["source"].string == "chat") "chat" else "cleanup", value["chats"].int ?: 0)
        }
    }
}

/** One word of Whisper's prompt and where it came from (`PromptWord`): `typed`, `learned` or `picked`. */
data class PromptWord(val word: String, val source: String) {
    companion object {
        private val SOURCES = setOf("typed", "learned", "picked")

        fun from(value: JsonElement?): PromptWord? {
            val word = value["word"].string ?: return null
            val source = value["source"].string?.takeIf { it in SOURCES } ?: return null
            return PromptWord(word, source)
        }
    }
}

/**
 * `GET /api/speech/voice-settings?project=` (`VoiceSettingsView`), with anything missing read as off
 * or empty (`parseVoiceSettings`).
 */
data class VoiceSettingsView(
    val enabled: Boolean = false,
    val reviewBeforeSend: Boolean = true,
    val transcriptFix: Map<VoiceSurface, VoiceTranscriptFix> = DEFAULT_TRANSCRIPT_FIX,
    val selfLearning: Boolean = false,
    val learnAutoVocabulary: Boolean = true,
    val learnFromCleanup: Boolean = true,
    val learnFromChat: Boolean = true,
    val weeklySummary: Boolean = true,
    val vietnameseFixes: Boolean = true,
    val words: List<String> = emptyList(),
    val projectWords: List<String> = emptyList(),
    val projectLearned: List<LearnedWord> = emptyList(),
    val projectBlocked: List<BlockedWord> = emptyList(),
    val projectLearning: List<LearningPair> = emptyList(),
    val whisperPrompt: List<PromptWord> = emptyList(),
    val whisperPromptMaxChars: Int = 600,
    val whisperReady: Boolean = false,
) {
    /** Either surface tidies with Haiku. */
    val haikuInUse: Boolean get() = transcriptFix.values.any { it == VoiceTranscriptFix.HAIKU }

    companion object {
        /** `DEFAULT_TRANSCRIPT_FIX`: both surfaces send as heard. */
        val DEFAULT_TRANSCRIPT_FIX = mapOf(VoiceSurface.COMPOSER to VoiceTranscriptFix.HINTS, VoiceSurface.TELEGRAM to VoiceTranscriptFix.HINTS)

        private fun strings(value: JsonElement?) = value.array.orEmpty().mapNotNull { it.string }

        fun from(value: JsonElement?): VoiceSettingsView {
            val fix = VoiceSurface.entries.associateWith { surface ->
                VoiceTranscriptFix.of(value["transcriptFix"][surface.wire].string) ?: DEFAULT_TRANSCRIPT_FIX.getValue(surface)
            }
            return VoiceSettingsView(
                enabled = value["enabled"].bool == true,
                reviewBeforeSend = value["reviewBeforeSend"].bool != false,
                transcriptFix = fix,
                selfLearning = value["selfLearning"].bool == true,
                learnAutoVocabulary = value["learnAutoVocabulary"].bool != false,
                learnFromCleanup = value["learnFromCleanup"].bool != false,
                learnFromChat = value["learnFromChat"].bool != false,
                weeklySummary = value["weeklySummary"].bool != false,
                vietnameseFixes = value["vietnameseFixes"].bool != false,
                words = strings(value["words"]),
                projectWords = strings(value["projectWords"]),
                projectLearned = value["projectLearned"].array.orEmpty().mapNotNull(LearnedWord::from),
                projectBlocked = value["projectBlocked"].array.orEmpty().mapNotNull(BlockedWord::from),
                projectLearning = value["projectLearning"].array.orEmpty().mapNotNull(LearningPair::from),
                whisperPrompt = value["whisperPrompt"].array.orEmpty().mapNotNull(PromptWord::from),
                whisperPromptMaxChars = value["whisperPromptMaxChars"].int ?: 600,
                whisperReady = value["whisperReady"].bool == true,
            )
        }
    }
}

/** A change to the voice settings (`VoiceSettingsPatch`): only what is set goes in the PUT. */
data class VoiceSettingsPatch(
    val enabled: Boolean? = null,
    val reviewBeforeSend: Boolean? = null,
    val transcriptFix: Map<VoiceSurface, VoiceTranscriptFix>? = null,
    val selfLearning: Boolean? = null,
    val learnAutoVocabulary: Boolean? = null,
    val learnFromCleanup: Boolean? = null,
    val learnFromChat: Boolean? = null,
    val weeklySummary: Boolean? = null,
    val vietnameseFixes: Boolean? = null,
    val words: List<String>? = null,
    val project: String? = null,
    val projectWords: List<String>? = null,
    val removeLearned: List<String>? = null,
    val restoreBlocked: List<String>? = null,
    val skipLearning: List<String>? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        project?.let { put("project", it) }
        enabled?.let { put("enabled", it) }
        reviewBeforeSend?.let { put("reviewBeforeSend", it) }
        transcriptFix?.let { fix -> put("transcriptFix", JsonObject(fix.entries.associate { it.key.wire to JsonPrimitive(it.value.wire) })) }
        selfLearning?.let { put("selfLearning", it) }
        learnAutoVocabulary?.let { put("learnAutoVocabulary", it) }
        learnFromCleanup?.let { put("learnFromCleanup", it) }
        learnFromChat?.let { put("learnFromChat", it) }
        weeklySummary?.let { put("weeklySummary", it) }
        vietnameseFixes?.let { put("vietnameseFixes", it) }
        fun list(key: String, value: List<String>?) = value?.let { put(key, JsonArray(it.map(::JsonPrimitive))) }
        list("words", words)
        list("projectWords", projectWords)
        list("removeLearned", removeLearned)
        list("restoreBlocked", restoreBlocked)
        list("skipLearning", skipLearning)
    }
}

/** What `POST /api/speech/voice-message` answers (`VoiceTranscript`). */
data class VoiceTranscript(
    val raw: String,
    val text: String,
    val cleaned: Boolean,
    val cleanupError: String?,
    val transcribeMs: Double,
    val cleanupMs: Double,
    val reviewBeforeSend: Boolean,
    /** Sent as heard by choice, not a failed clean-up. */
    val cleanupSkipped: Boolean,
    val convertMs: Double? = null,
    val receiveMs: Double? = null,
    val serverMs: Double? = null,
) {
    companion object {
        fun from(value: JsonElement?): VoiceTranscript = VoiceTranscript(
            raw = value["raw"].string.orEmpty(),
            text = value["text"].string.orEmpty(),
            cleaned = value["cleaned"].bool == true,
            cleanupError = value["cleanupError"].string,
            transcribeMs = value["transcribeMs"].double ?: 0.0,
            cleanupMs = value["cleanupMs"].double ?: 0.0,
            reviewBeforeSend = value["reviewBeforeSend"].bool != false,
            cleanupSkipped = value["cleanupSkipped"].bool == true,
            convertMs = value["convertMs"].double,
            receiveMs = value["receiveMs"].double,
            serverMs = value["serverMs"].double,
        )
    }
}

/** What `POST /api/speech/test` answers (`WhisperTestResult`). */
data class WhisperTestResult(
    val text: String,
    val ms: Double,
    /** `gpu` or `cpu`. */
    val ranOn: String?,
    /** `cuda`, `metal`, `gpu`, `none`. */
    val backend: String?,
    val fellBack: Boolean,
    val model: String,
    val device: String?,
) {
    /** "GPU — NVIDIA GeForce RTX 4070 (CUDA) · Large v3 Turbo" (`ranOnText`). */
    val ranOnText: String
        get() {
            val kind = when (backend) {
                "cuda" -> "CUDA"
                "metal" -> "Metal"
                else -> null
            }
            val where = when {
                ranOn == "gpu" -> "GPU" + (device?.let { " — $it" } ?: "") + (kind?.let { " ($it)" } ?: "")
                fellBack -> "CPU (the GPU failed, so it ran again on the CPU)"
                else -> "CPU"
            }
            return "$where · $model"
        }

    companion object {
        fun from(value: JsonElement?): WhisperTestResult? {
            if (value !is JsonObject) return null
            return WhisperTestResult(
                text = value["text"].string.orEmpty(),
                ms = value["ms"].double ?: 0.0,
                ranOn = value["ranOn"].string,
                backend = value["backend"].string,
                fellBack = value["fellBack"].bool == true,
                model = value["model"].string.orEmpty(),
                device = value["device"].string,
            )
        }

        /** "0.84 s", "5.3 s", "12 s" (`formatSeconds`). */
        fun formatSeconds(ms: Double): String {
            val s = ms / 1000
            return when {
                s < 1 -> "%.2f s".format(java.util.Locale.ROOT, s)
                s < 10 -> "%.1f s".format(java.util.Locale.ROOT, s)
                else -> "${Math.round(s)} s"
            }
        }

        /** "6.4× faster on the GPU", or null when the GPU was not faster (`speedup`). */
        fun speedup(gpuMs: Double, cpuMs: Double): String? {
            if (gpuMs <= 0 || cpuMs <= gpuMs) return null
            val x = cpuMs / gpuMs
            return (if (x < 10) "%.1f".format(java.util.Locale.ROOT, x) else Math.round(x).toString()) + "× faster on the GPU"
        }
    }
}
