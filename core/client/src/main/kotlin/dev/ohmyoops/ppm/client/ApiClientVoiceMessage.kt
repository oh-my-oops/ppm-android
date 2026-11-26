package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.LearnedWord
import dev.ohmyoops.ppm.protocol.SpeechStatus
import dev.ohmyoops.ppm.protocol.VoiceSettingsPatch
import dev.ohmyoops.ppm.protocol.VoiceSettingsView
import dev.ohmyoops.ppm.protocol.VoiceTranscript
import dev.ohmyoops.ppm.protocol.WhisperTestResult
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.get
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

/** `GET /api/speech/voice-settings?project=`: the voice-message settings and the project's word lists. */
suspend fun ApiClient.voiceSettings(project: String?): VoiceSettingsView =
    VoiceSettingsView.from(call("GET", "/api/speech/voice-settings", project?.takeIf { it.isNotEmpty() }?.let { listOf("project" to it) }.orEmpty()))

/** `PUT /api/speech/voice-settings`: the change, answered with the whole state. */
suspend fun ApiClient.putVoiceSettings(patch: VoiceSettingsPatch): VoiceSettingsView =
    VoiceSettingsView.from(call("PUT", "/api/speech/voice-settings", body = patch.toJson()))

/**
 * `POST /api/speech/voice-message`, multipart as `postVoiceMessage` sends it: the recording as a
 * 16 kHz WAV under `audio`, the project, the session, the provider, what is typed and the language.
 * A failure is a [PpmError.Server] whose `code` says which (`whisper_missing`, `voice_messages_off`…).
 */
suspend fun ApiClient.voiceMessage(
    wav: ByteArray,
    project: String,
    sessionId: String? = null,
    providerId: String? = null,
    typed: String? = null,
    language: String = "vi",
): VoiceTranscript {
    val body = MultipartBody.Builder()
        .setType(MultipartBody.FORM)
        .addFormDataPart("audio", "voice.wav", wav.toRequestBody("audio/wav".toMediaType()))
        .addFormDataPart("project", project)
        .apply {
            sessionId?.takeIf { it.isNotEmpty() }?.let { addFormDataPart("sessionId", it) }
            providerId?.takeIf { it.isNotEmpty() }?.let { addFormDataPart("providerId", it) }
            typed?.takeIf { it.isNotEmpty() }?.let { addFormDataPart("typed", it) }
        }
        .addFormDataPart("lang", language)
        .build()
    return VoiceTranscript.from(send(PpmHttp.client, request("POST", "/api/speech/voice-message", body = body)))
}

/** `POST /api/speech/voice-learn`: the corrections PPM learned from an edited transcript, only the new ones. */
suspend fun ApiClient.voiceLearn(project: String, before: String, after: String): List<LearnedWord> {
    val body = buildJsonObject {
        put("project", project)
        put("before", before)
        put("after", after)
    }
    return call("POST", "/api/speech/voice-learn", body = body)["learned"].array.orEmpty().mapNotNull(LearnedWord::from)
}

/**
 * `POST /api/speech/test?lang=&device=default|cpu`: Settings' Try it, a WAV transcribed once on the
 * host and answered with the text, the time and what it ran on.
 */
suspend fun ApiClient.whisperTest(wav: ByteArray, language: String, cpu: Boolean): WhisperTestResult {
    val request = request("POST", "/api/speech/test", listOf("lang" to language, "device" to if (cpu) "cpu" else "default"), wav.toRequestBody("audio/wav".toMediaType()))
    return WhisperTestResult.from(send(PpmHttp.client, request)) ?: throw PpmError.BadResponse(ApiClient.NOT_PPM)
}

/** `POST /api/speech/install {model, build}`: [build] is `cpu` or `cuda`, left out to keep what the host has. */
suspend fun ApiClient.installSpeech(model: String, build: String?) {
    call(
        "POST",
        "/api/speech/install",
        body = buildJsonObject {
            put("model", model)
            build?.let { put("build", it) }
        },
    )
}

/** `POST /api/speech/gpu {useGpu}`: Settings' "Use GPU", answered with the status. */
suspend fun ApiClient.setWhisperGpu(useGpu: Boolean): SpeechStatus? =
    SpeechStatus.from(call("POST", "/api/speech/gpu", body = buildJsonObject { put("useGpu", useGpu) }))

/** `POST /api/speech/gpu/check`: ask the installed whisper-cli again which backend it runs on. */
suspend fun ApiClient.checkWhisperGpu(): SpeechStatus? = SpeechStatus.from(call("POST", "/api/speech/gpu/check"))
