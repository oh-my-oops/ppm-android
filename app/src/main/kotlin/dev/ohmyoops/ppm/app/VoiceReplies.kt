package dev.ohmyoops.ppm.app

import android.content.Context
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.speakAnswer
import dev.ohmyoops.ppm.client.ttsStatus
import dev.ohmyoops.ppm.client.uploadedFile
import dev.ohmyoops.ppm.client.voiceReplies
import dev.ohmyoops.ppm.protocol.TtsStatus
import dev.ohmyoops.ppm.protocol.VoiceMessage
import dev.ohmyoops.ppm.protocol.VoiceReplyConfig
import dev.ohmyoops.ppm.protocol.VoiceReplyEntry
import dev.ohmyoops.ppm.protocol.VoiceReplyKeys
import dev.ohmyoops.ppm.protocol.VoiceReplyReady
import dev.ohmyoops.ppm.state.AnswerListen
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.DeviceVoice
import dev.ohmyoops.ppm.state.DeviceVoices
import dev.ohmyoops.ppm.state.GlobalEvents
import dev.ohmyoops.ppm.state.ListenMode
import dev.ohmyoops.ppm.state.ListenPlayback
import dev.ohmyoops.ppm.state.SpokenText
import dev.ohmyoops.ppm.state.VoiceReplyAutoplay
import dev.ohmyoops.ppm.state.listenMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Reading answers aloud (ppm/156, `voice-reply-store.ts`, `browser-voice.ts`): Listen under an
 * answer and Auto-listen after a message this device sent. The phone's own voice (Android's
 * text-to-speech) reads sentence by sentence; the PPM voice on the host is asked for the answer's
 * reply and its file is played. One reading at a time, app-wide.
 *
 * Where the web follows a reply being made piece by piece (`voice-replies/stream`), this waits for
 * the stored file and plays it whole.
 */
@Stable
class VoiceReplies internal constructor(context: Context, private val model: AppModel) {
    private val context = context.applicationContext
    private val prefs by lazy { this.context.getSharedPreferences("ppm.voice-reply", Context.MODE_PRIVATE) }

    private val _playback = MutableStateFlow(ListenPlayback())
    val playback: StateFlow<ListenPlayback> = _playback

    /** The host's last answer about the PPM voice and the `voice_reply` row; null until read (or with no such route). */
    var status by mutableStateOf<TtsStatus?>(null)
        private set

    /** The phone's voices, once its text-to-speech has started. */
    var deviceVoices by mutableStateOf<List<DeviceVoice>>(emptyList())
        private set

    /** False once the phone's text-to-speech failed to start: Listen then needs the PPM voice. */
    var deviceSpeech by mutableStateOf(true)
        private set

    private val autoplay = VoiceReplyAutoplay()
    private var statusFor: ApiClient? = null
    private var boundEvents: GlobalEvents? = null
    private var unbind: (() -> Unit)? = null

    val settings: VoiceReplyConfig? get() = status?.settings

    fun mode(): ListenMode? = listenMode(status?.installed == true, status?.settings, deviceSpeech)

    /** Reads the status once per server, and hears replies made on the host. */
    fun ensure() {
        val events = model.events
        if (events !== boundEvents) {
            unbind?.invoke()
            boundEvents = events
            unbind = events?.onVoiceReply { type, frame -> if (type == "voice-reply:ready") VoiceReplyReady.from(frame)?.let(::replyReady) }
        }
        val api = model.api ?: return
        if (api === statusFor) return
        statusFor = api
        model.scope.launch { refresh(api) }
    }

    suspend fun refresh(api: ApiClient? = model.api) {
        api ?: return
        val next = try {
            api.ttsStatus()
        } catch (_: PpmError) {
            null
        }
        // An answer from a server left while it was out is not this server's.
        if (api === model.api) status = next
    }

    /**
     * The app left its server (switched, signed out, reconnecting): nothing that server was asked
     * for plays, toasts or is remembered. Called before the next server's client is made.
     */
    fun serverClosed() {
        epoch++
        pressSeq++
        stop()
        _playback.value = ListenPlayback()
        autoplay.clear()
        status = null
        statusFor = null
        unbind?.invoke()
        unbind = null
        boundEvents = null
    }

    /** Bumped by [serverClosed]: a job started under an older one has nothing left to do. */
    private var epoch = 0

    /** Settings read or saved the status: every Listen reads aloud the new way at once. */
    fun noteStatus(next: TtsStatus) {
        status = next
    }

    fun noteSettings(next: VoiceReplyConfig) {
        status = (status ?: TtsStatus()).copy(settings = next)
    }

    // Auto-listen

    /** A message this device sent into [sessionId]: its answer may be read here by itself. */
    fun sent(sessionId: String?, content: String) {
        if (sessionId == null) return
        ensure()
        autoplay.noteSent(sessionId, VoiceMessage.split(content).voice != null)
    }

    /** A turn of [chat] ended: with the phone's voice, Auto-listen reads its answer when it ended as it should. */
    fun turnDone(chat: ChatTab, ok: Boolean) {
        val sessionId = chat.controller?.sessionId ?: chat.session?.id ?: return
        if (!ok) {
            autoplay.take(sessionId)
            return
        }
        if (!autoplay.deviceDue(sessionId, settings, mode()) || !model.windowVisible) return
        val items = chat.controller?.state?.value?.items ?: return
        val answer = lastAnswerText(items)
        if (answer.isNotBlank()) speakOnDevice(idOf(sessionId, answer), answer)
    }

    /** A reply the host made: the device that sent the message plays it, unless Listen asked for it somewhere. */
    private fun replyReady(event: VoiceReplyReady) {
        if (event.requested || mode() != ListenMode.HOST || settings?.enabled != true) return
        if (autoplay.take(event.sessionId) == null || !model.windowVisible) return
        val textKey = event.keys.firstOrNull { it.startsWith("text:") } ?: return
        val project = model.chatTabs().firstOrNull { (it.controller?.sessionId ?: it.session?.id) == event.sessionId }?.project ?: return
        val api = model.api ?: return
        val id = "${event.sessionId}|$textKey"
        val seq = ++pressSeq
        val e = epoch
        model.scope.launch { playEntry(api, project, id, event.entry, seq, e) }
    }

    // Listen

    fun listenFor(sessionId: String?, project: String): AnswerListen? {
        sessionId ?: return null
        if (mode() == null) return null
        return object : AnswerListen {
            override val playback get() = this@VoiceReplies.playback
            override fun idOf(text: String) = idOf(sessionId, text)
            override fun press(text: String) = press(sessionId, project, text)
            override fun pause() = this@VoiceReplies.pause()
            override fun resume() = this@VoiceReplies.resume()
        }
    }

    private fun idOf(sessionId: String, text: String) = sessionId + "|" + VoiceReplyKeys.forText(text)

    private var pressSeq = 0

    fun press(sessionId: String, project: String, text: String) {
        val id = idOf(sessionId, text)
        val now = _playback.value
        if (now.playing == id) {
            stop()
            return
        }
        if (id in now.making) return
        val seq = ++pressSeq
        if (mode() != ListenMode.HOST) {
            speakOnDevice(id, text)
            return
        }
        val api = model.api ?: return
        val e = epoch
        _playback.update { it.copy(making = it.making + id) }
        model.scope.launch {
            try {
                val made = api.speakAnswer(sessionId, text)
                if (e != epoch) return@launch
                val entry = made.entry ?: waitForReply(api, sessionId, made.keys.ifEmpty { listOf(VoiceReplyKeys.forText(text)) }, e)
                if (entry == null) {
                    failed("The reply was not ready in time.", e)
                } else {
                    playEntry(api, project, id, entry, seq, e)
                }
            } catch (error: PpmError) {
                failed(error.message, e)
            } finally {
                if (e == epoch) _playback.update { it.copy(making = it.making - id) }
            }
        }
    }

    /** The reply being read into a stream on the host, once it is stored (every 1.5 s, up to 3 minutes). */
    private suspend fun waitForReply(api: ApiClient, sessionId: String, keys: List<String>, e: Int): VoiceReplyEntry? {
        repeat(120) {
            delay(1_500)
            if (e != epoch) return null
            val stored = try {
                api.voiceReplies(sessionId)
            } catch (_: PpmError) {
                emptyMap()
            }
            keys.firstNotNullOfOrNull { stored[it] }?.let { return it }
        }
        return null
    }

    private fun failed(description: String?, e: Int = epoch) {
        if (e != epoch) return
        model.toast(ErrorToastMessage("Could not read this answer aloud", description))
    }

    // Playing a stored reply

    private var player: MediaPlayer? = null

    /** The file [player] reads, deleted when it stops. Each reply gets its own, so two never write one file. */
    private var playerFile: File? = null

    private suspend fun playEntry(api: ApiClient, project: String, id: String, entry: VoiceReplyEntry, seq: Int, e: Int) {
        val bytes = try {
            api.uploadedFile(project, entry.path)
        } catch (error: PpmError) {
            failed(error.message, e)
            return
        }
        if (seq != pressSeq || e != epoch) return
        stop()
        val file = try {
            withContext(Dispatchers.IO) { cacheReply(bytes, entry.path.substringAfterLast('.', "ogg")) }
        } catch (error: IOException) {
            // A full disk, or the cache folder gone: say so rather than crash.
            failed("This device could not store the reply: " + error.message, e)
            return
        }
        if (seq != pressSeq || e != epoch) {
            file.delete()
            return
        }
        val mp = MediaPlayer()
        try {
            mp.setDataSource(file.path)
            mp.setOnCompletionListener { if (player === mp) stop() }
            mp.setOnErrorListener { _, _, _ ->
                if (player === mp) stop()
                true
            }
            mp.prepare()
            mp.start()
        } catch (error: Exception) {
            mp.release()
            file.delete()
            failed(error.message, e)
            return
        }
        player = mp
        playerFile = file
        _playback.update { it.copy(playing = id, paused = false, pausable = true) }
    }

    /** [bytes] in a cache file of their own; a write that fails leaves no file behind. */
    private fun cacheReply(bytes: ByteArray, extension: String): File {
        val file = File.createTempFile("voice-reply-", ".$extension", context.cacheDir)
        try {
            file.writeBytes(bytes)
        } catch (error: IOException) {
            file.delete()
            throw error
        }
        return file
    }

    // The phone's voice

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val afterReady = ArrayList<() -> Unit>()

    /** Starts the phone's text-to-speech, then runs [then]; a failed start says so. */
    fun withDeviceSpeech(then: () -> Unit) {
        if (ttsReady) {
            then()
            return
        }
        afterReady += then
        if (tts != null) return
        tts = TextToSpeech(context) { code ->
            model.scope.launch {
                if (code != TextToSpeech.SUCCESS) {
                    deviceSpeech = false
                    afterReady.clear()
                    tts = null
                    stop()
                    failed("This device has no text-to-speech engine.")
                    return@launch
                }
                ttsReady = true
                tts?.setOnUtteranceProgressListener(progress)
                deviceVoices = readVoices()
                afterReady.toList().also { afterReady.clear() }.forEach { it() }
            }
        }
    }

    private fun readVoices(): List<DeviceVoice> {
        val engine = tts ?: return emptyList()
        val default = runCatching { engine.defaultVoice?.name }.getOrNull()
        return runCatching { engine.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .map { DeviceVoice(it.name, it.name, it.locale.toLanguageTag(), it.name == default) }
            .sortedBy { it.name }
    }

    /** This device's pick for [lang] (a voice's name), or null for the best one. */
    fun pickedVoice(lang: String): String? = prefs.getString("voice.$lang", null)

    fun pickVoice(lang: String, id: String?) {
        prefs.edit().apply { if (id == null) remove("voice.$lang") else putString("voice.$lang", id) }.apply()
    }

    private fun locale(): String = Locale.getDefault().toLanguageTag()

    private class Reading(val id: String, val sentences: List<String>, val lang: String, var at: Int = 0)

    private var reading: Reading? = null
    private var generation = 0

    private val progress = object : UtteranceProgressListener() {
        override fun onStart(utteranceId: String?) {}

        override fun onDone(utteranceId: String?) {
            model.scope.launch { advance(utteranceId) }
        }

        @Deprecated("Deprecated in Java")
        override fun onError(utteranceId: String?) {
            model.scope.launch { advance(utteranceId) }
        }

        override fun onStop(utteranceId: String?, interrupted: Boolean) {}
    }

    private fun advance(utteranceId: String?) {
        val r = reading ?: return
        if (utteranceId != "ppm-$generation-${r.at}") return
        r.at++
        speakNext()
    }

    private fun speakOnDevice(id: String, answer: String) {
        val sentences = SpokenText.sentences(answer)
        if (sentences.isEmpty()) return
        stop()
        val r = Reading(id, sentences, SpokenText.language(answer))
        reading = r
        _playback.update { it.copy(playing = id, paused = false, pausable = true) }
        withDeviceSpeech { if (reading === r) speakNext() }
    }

    /** One sentence; the next goes when it is done. Pausing stops, and resuming reads that sentence again. */
    private fun speakNext() {
        val r = reading ?: return
        val engine = tts ?: return
        if (_playback.value.paused) return
        if (r.at >= r.sentences.size) {
            stop()
            return
        }
        val voice = DeviceVoices.pick(deviceVoices, r.lang, locale(), pickedVoice(r.lang))
        val native: Voice? = voice?.let { v -> runCatching { engine.voices.orEmpty().firstOrNull { it.name == v.id } }.getOrNull() }
        if (native != null) engine.voice = native else engine.language = Locale.forLanguageTag(SpokenText.languageTag(r.lang))
        engine.setSpeechRate((settings?.speed ?: 1.0).toFloat())
        engine.speak(r.sentences[r.at], TextToSpeech.QUEUE_FLUSH, Bundle(), "ppm-$generation-${r.at}")
    }

    /** Settings' Test: [sample] in [lang]'s voice (picked or best), at the saved speed. */
    fun testVoice(lang: String, sample: String) {
        val id = "test|$lang"
        if (_playback.value.playing == id) {
            stop()
            return
        }
        stop()
        val r = Reading(id, listOf(sample), lang)
        reading = r
        _playback.update { it.copy(playing = id, paused = false, pausable = false) }
        withDeviceSpeech { if (reading === r) speakNext() }
    }

    fun pause() {
        val now = _playback.value
        if (now.playing == null || now.paused) return
        player?.pause()
        if (reading != null) {
            generation++
            tts?.stop()
        }
        _playback.update { it.copy(paused = true) }
    }

    fun resume() {
        if (!_playback.value.paused) return
        _playback.update { it.copy(paused = false) }
        player?.start()
        if (reading != null) speakNext()
    }

    /** Stops whatever plays. A reply still being made on the host goes on being made and stored. */
    fun stop() {
        generation++
        reading = null
        tts?.stop()
        player?.let {
            player = null
            runCatching { it.stop() }
            it.release()
        }
        playerFile?.let {
            playerFile = null
            it.delete()
        }
        _playback.update { it.copy(playing = null, paused = false, pausable = false) }
    }

    companion object {
        /** The turn's whole text, as Copy takes it: every answer with text since the last other message. */
        fun lastAnswerText(items: List<ChatItem>): String {
            val texts = ArrayList<String>()
            for (item in items.asReversed()) {
                if (item.role != ChatItem.Role.ASSISTANT) break
                if (item.text.isNotEmpty()) texts += item.text
            }
            return texts.asReversed().joinToString("\n\n")
        }
    }
}
