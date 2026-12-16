package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.SpeakAnswer
import dev.ohmyoops.ppm.protocol.TtsStatus
import dev.ohmyoops.ppm.protocol.VoiceReplyConfig
import dev.ohmyoops.ppm.protocol.VoiceReplyEntry
import dev.ohmyoops.ppm.protocol.obj
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/* Voice replies (ppm/156, `voice-reply-client.ts`). */

/** `GET /api/speech/tts/status`: the PPM voice on the host, its install, and the `voice_reply` settings. */
suspend fun ApiClient.ttsStatus(): TtsStatus =
    TtsStatus.from(call("GET", "/api/speech/tts/status")) ?: throw PpmError.BadResponse(ApiClient.NOT_PPM)

/** `POST /api/speech/tts/install {acceptLicense}`: starts the download, which [ttsStatus] then follows. */
suspend fun ApiClient.installTts(acceptLicense: Boolean): TtsStatus? =
    TtsStatus.from(call("POST", "/api/speech/tts/install", body = buildJsonObject { put("acceptLicense", acceptLicense) }))

/** `POST /api/speech/tts/uninstall`. */
suspend fun ApiClient.uninstallTts(): TtsStatus? =
    TtsStatus.from(call("POST", "/api/speech/tts/uninstall", body = JsonObject(emptyMap())))

/** `PUT /api/speech/voice-reply-settings` with a [dev.ohmyoops.ppm.protocol.voiceReplyPatch]: the row as saved. */
suspend fun ApiClient.putVoiceReplySettings(patch: JsonObject): VoiceReplyConfig =
    VoiceReplyConfig.from(call("PUT", "/api/speech/voice-reply-settings", body = patch))

/** `GET /api/speech/voice-replies?session=`: the session's stored replies by key. */
suspend fun ApiClient.voiceReplies(sessionId: String): Map<String, VoiceReplyEntry> =
    call("GET", "/api/speech/voice-replies", listOf("session" to sessionId)).obj.orEmpty()
        .mapNotNull { (key, value) -> VoiceReplyEntry.from(value)?.let { key to it } }.toMap()

/** `POST /api/speech/voice-replies/speak`: the answer's reply if it exists, else the stream it is now read into. */
suspend fun ApiClient.speakAnswer(sessionId: String, text: String, turnId: String? = null): SpeakAnswer =
    SpeakAnswer.from(
        call(
            "POST",
            "/api/speech/voice-replies/speak",
            body = buildJsonObject {
                put("session", sessionId)
                put("text", text)
                if (turnId != null) put("turnId", turnId)
            },
        ),
    )

/** `POST /api/speech/tts/preview`: the fixed sample read in this voice, as audio bytes. */
suspend fun ApiClient.previewTts(sid: Int, speed: Double, quality: String, lang: String): ByteArray {
    val body = buildJsonObject {
        put("sid", sid)
        put("speed", speed)
        put("quality", quality)
        put("lang", lang)
    }.toString().toRequestBody("application/json".toMediaType())
    return bytes(request("POST", "/api/speech/tts/preview", body = body))
}
