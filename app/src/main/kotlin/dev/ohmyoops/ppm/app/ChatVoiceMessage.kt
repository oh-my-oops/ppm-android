package dev.ohmyoops.ppm.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.Upload
import dev.ohmyoops.ppm.client.deleteUpload
import dev.ohmyoops.ppm.client.upload
import dev.ohmyoops.ppm.client.uploadedFile
import dev.ohmyoops.ppm.client.voiceLearn
import dev.ohmyoops.ppm.client.voiceMessage
import dev.ohmyoops.ppm.protocol.StoredVoiceDraft
import dev.ohmyoops.ppm.protocol.VoiceMessage
import dev.ohmyoops.ppm.protocol.VoicePart
import dev.ohmyoops.ppm.protocol.VoiceSettingsView
import dev.ohmyoops.ppm.protocol.VoiceTranscript
import dev.ohmyoops.ppm.state.VoiceAutoSendStep
import dev.ohmyoops.ppm.state.VoiceCompose
import dev.ohmyoops.ppm.state.VoiceDraft
import dev.ohmyoops.ppm.state.VoiceGate
import dev.ohmyoops.ppm.state.VoiceMessageDraft
import dev.ohmyoops.ppm.state.VoiceSendDecision
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * One message box's voice message (`useVoiceMessageComposer`): the settings that say whether the
 * mic records one, the recorder, the draft the recording becomes, and the "Whisper is not
 * installed" dialog. With the feature off, or not read yet, [enabled] is false and the mic
 * dictates exactly as it did before.
 */
class ChatVoiceMessage(private val box: Box) {
    constructor(tab: ChatTab) : this(TabBox(tab))

    /**
     * The message box a voice goes into: a chat's composer ([TabBox]), or a field answering an
     * Assistant card (`CardVoiceMessage`), which keeps no draft and sends through its own route.
     */
    interface Box {
        val project: String
        val sessionId: String?
        val providerId: String

        /** What is typed in the box: the tidy-up reads it as context. */
        fun typed(): String

        /** Send was pressed while the voice was on its way: it goes once ready. */
        var pendingSend: Boolean

        fun sendIfQueued()

        fun submit()
    }

    private class TabBox(private val tab: ChatTab) : Box {
        override val project: String get() = tab.project
        override val sessionId: String? get() = tab.session?.id
        override val providerId: String get() = tab.providerId
        override fun typed(): String = tab.draft.text.toString()
        override var pendingSend: Boolean
            get() = tab.pendingSend
            set(value) { tab.pendingSend = value }
        override fun sendIfQueued() = tab.sendIfQueued()
        override fun submit() = tab.submit()
    }

    /** What the app lends every box: set on the tab by the model. */
    class Host(
        val context: Context,
        val settings: VoiceMessages,
        val toast: (ErrorToastMessage) -> Unit,
        val openVoiceSettings: () -> Unit,
    )

    var host: Host? = null

    private var api: ApiClient? = null
    private var scope: CoroutineScope? = null
    private var core: VoiceMessageDraft? = null
    private var mirror: Job? = null
    // State, so a box drawn before its first recording sees the recorder once it starts.
    private var recorder by mutableStateOf<VoiceRecorder?>(null)

    /** The voice waiting in the box, as the composer draws it. */
    var draft by mutableStateOf<VoiceDraft?>(null)
        private set

    /** The user emptied the transcript. */
    var blank by mutableStateOf(false)
        private set

    /** "Voice messages need Whisper on this PPM host" is up. */
    var whisperDialogOpen by mutableStateOf(false)

    /** The draft the auto-send last tried (`autoSentVoiceId`): once per recording. */
    var autoSentId by mutableStateOf<String?>(null)
        private set

    /** The microphone permission was asked for a voice message, not for dictation. */
    var asking = false
        private set

    /** The settings for this box's project, asked for once; null until they come. */
    val view: VoiceSettingsView?
        get() = box.project.takeIf { it.isNotEmpty() }?.let { host?.settings?.view(it) }

    /** The mic records a voice message rather than dictating. */
    val enabled: Boolean get() = view?.enabled == true

    val recording: Boolean get() = recorder?.recording == true

    /** The recorder in use, for the bar's clock and level; null while none is. */
    val activeRecorder: VoiceRecorder? get() = recorder?.takeIf { it.recording }

    /** The server's answer is fresher than the setting read when the box opened. */
    val reviewBeforeSend: Boolean get() = draft?.transcript?.reviewBeforeSend ?: (view?.reviewBeforeSend != false)

    private val cleaned: Boolean get() = draft?.cleanedForSend ?: false

    val gate: VoiceGate get() = draft?.gate ?: VoiceGate.NONE

    private val transcriptBlank: Boolean
        get() = draft?.transcript?.status == VoiceCompose.TranscriptStatus.READY && blank

    /** What pressing Send does about the voice (`decide`). */
    fun decide(): VoiceSendDecision = VoiceCompose.decideSend(gate, transcriptBlank)

    /** With review off, a ready, tidied voice sends the message by itself. */
    val autoSendReady: Boolean get() = VoiceCompose.shouldAutoSend(gate, reviewBeforeSend, cleaned)

    /** The auto-send tried and the message is still here: the block says to read it and press Send. */
    val autoSendStalled: Boolean get() = draft != null && autoSentId == draft?.id && !box.pendingSend

    /** One voice per message: the mic says why it does nothing. */
    val micBlockedReason: String? get() = if (draft != null) MIC_BLOCKED else null

    /** The box's draft is in [api]: the recording's upload and transcript go through it, and every change to the voice is saved with [persist]. */
    internal fun attach(api: ApiClient, scope: CoroutineScope, persist: (() -> Unit)?) {
        if (core != null) return
        this.api = api
        this.scope = scope
        val next = VoiceMessageDraft(scope, Backend(api), onPersist = persist?.let { p -> { _ -> p() } }, notify = ::notice)
        core = next
        mirror = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            launch(start = CoroutineStart.UNDISPATCHED) { next.blank.collect { blank = it } }
            next.draft.collect { value ->
                draft = value
                if (value == null) recordingBytes = null
                box.sendIfQueued()
            }
        }
    }

    private inner class Backend(private val api: ApiClient) : VoiceMessageDraft.Backend {
        override suspend fun upload(name: String, mimeType: String, bytes: ByteArray): String? =
            api.upload(box.project, listOf(Upload(name, mimeType, bytes))).firstOrNull()?.let { file ->
                file.voiceReceipt?.let { receipts[file.path] = it }
                file.path
            }

        override suspend fun discard(path: String) = api.deleteUpload(box.project, path)

        override suspend fun transcribe(wav: ByteArray, typed: String?): VoiceTranscript =
            api.voiceMessage(wav, box.project, box.sessionId, box.providerId, typed)

        override suspend fun fetch(path: String): ByteArray = api.uploadedFile(box.project, path)

        override fun typed(): String = box.typed()
    }

    private fun notice(notice: VoiceMessageDraft.Notice) {
        when (notice) {
            VoiceMessageDraft.Notice.NOTHING_PICKED_UP -> host?.toast?.invoke(
                ErrorToastMessage("Nothing was picked up", "Speak closer to the mic, or check which input device is selected.", kind = ErrorToastMessage.Kind.INFO),
            )
            VoiceMessageDraft.Notice.WHISPER_MISSING -> whisperDialogOpen = true
            VoiceMessageDraft.Notice.TURNED_OFF -> {
                host?.toast?.invoke(ErrorToastMessage("Voice messages are turned off", "Turn them on again in Settings → Voice.", kind = ErrorToastMessage.Kind.INFO))
                host?.settings?.changed()
            }
        }
    }

    /**
     * The mic pressed (`toggle`): the recording in progress finished, or one started — once the
     * microphone is allowed ([ask] shows the system's dialog, answered in [permitted]) and Whisper
     * is on the host, read again in case it was installed since.
     */
    fun toggle(ask: () -> Unit) {
        if (recording) {
            recorder?.stop()
            return
        }
        if (draft != null) return
        val host = host ?: return
        val scope = scope ?: return
        scope.launch {
            val current = view?.takeIf { it.whisperReady } ?: host.settings.refresh(box.project)
            if (current?.whisperReady != true) {
                whisperDialogOpen = true
                return@launch
            }
            if (!recorderFor(host, scope).permitted) {
                asking = true
                ask()
                return@launch
            }
            start()
        }
    }

    /** The permission dialog's answer, for a voice message. */
    fun permitted(granted: Boolean) {
        asking = false
        if (granted) start() else unavailable()
    }

    private fun recorderFor(host: Host, scope: CoroutineScope): VoiceRecorder =
        recorder ?: VoiceRecorder(host.context, scope, VoiceMessage.MAX_SECONDS) { done -> recorded(done.wav, done.durationSec) }.also { recorder = it }

    /** A finished recording (a 16 kHz WAV) becomes the draft: uploaded and transcribed. */
    internal fun recorded(wav: ByteArray, durationSec: Int) {
        if (draft == null) recordingBytes = wav
        core?.begin(wav, durationSec)
    }

    /** The recording this device made for the current draft; a restored draft has only the uploaded copy. */
    private var recordingBytes: ByteArray? = null

    /** What the upload route answered for each recording it took (`voiceReceipt`): a card's spoken reply carries it. */
    private val receipts = HashMap<String, String>()

    /** The upload route's receipt for the recording at [path], if it gave one. */
    fun receipt(path: String): String? = receipts[path]

    /** The draft's recording, for its chip's player: this device's own, else the uploaded copy fetched with the token. */
    suspend fun audio(): ByteArray? {
        val current = draft ?: return null
        recordingBytes?.takeIf { current.local }?.let { return it }
        val path = current.uploadPath ?: return null
        return api?.uploadedFile(box.project, path)
    }

    private fun start() {
        val host = host ?: return
        val scope = scope ?: return
        if (draft != null) return
        if (!recorderFor(host, scope).start()) unavailable()
    }

    private fun unavailable() {
        host?.toast?.invoke(ErrorToastMessage("Microphone unavailable", "Allow microphone access for this app."))
    }

    /** Stop: the recording becomes the draft. */
    fun stopRecording() {
        recorder?.stop()
    }

    /** Cancel: the recording is dropped. */
    fun cancelRecording() {
        recorder?.cancel()
    }

    fun remove() = core?.remove()

    fun retry() = core?.retry()

    fun setText(text: String) = core?.setText(text)

    /** The transcript as the box holds it now. */
    val text: String get() = core?.text.orEmpty()

    /** What the chat's draft keeps of the voice. */
    fun stored(): StoredVoiceDraft? = core?.stored()

    /** The chat's draft came back with a voice in it. */
    fun restore(stored: StoredVoiceDraft) {
        core?.restore(stored)
    }

    /** The voice part to send, or null without a ready draft whose upload landed. */
    fun voicePart(): VoicePart? = core?.voicePart()

    /** Let go without touching the chat's draft. */
    fun detach() {
        recorder?.cancel()
        core?.detach()
    }

    /**
     * Send pressed (`handleSend`): true when the message may go now. A recording is finished
     * first; a failed voice says so; an emptied transcript waits; one still on its way queues.
     */
    internal fun allowsSend(): Boolean {
        if (recording) return false
        return when (decide()) {
            VoiceSendDecision.SEND -> true
            VoiceSendDecision.HOLD -> false
            VoiceSendDecision.REFUSE -> {
                refused()
                false
            }
            VoiceSendDecision.QUEUE -> {
                box.pendingSend = true
                false
            }
        }
    }

    /** A queued send's turn: true when it goes now; one that cannot go any more is unqueued. */
    internal fun queuedMayGo(): Boolean = when (decide()) {
        VoiceSendDecision.SEND -> true
        VoiceSendDecision.QUEUE -> false
        VoiceSendDecision.HOLD -> {
            box.pendingSend = false
            false
        }
        VoiceSendDecision.REFUSE -> {
            box.pendingSend = false
            refused()
            false
        }
    }

    private fun refused() {
        host?.toast?.invoke(ErrorToastMessage("The voice message cannot be sent yet", "Retry it or remove it in the box below the message."))
    }

    /**
     * The auto-send's step for the draft as it is now (`autoSendStep`), with [blocked] whether the
     * box cannot send at the moment; it tries once per recording.
     */
    fun autoSend(blocked: Boolean) {
        val id = draft?.id
        val step = VoiceCompose.autoSendStep(autoSendReady, id, autoSentId, box.pendingSend, blocked || recording)
        if (step != VoiceAutoSendStep.SEND) return
        autoSentId = id
        box.submit()
    }

    /** The message carrying the voice went: the draft goes, its upload stays, and an edited transcript teaches the project its words. */
    internal fun sent() {
        val current = draft ?: return
        val shown = current.transcript.shown
        val final = core?.voicePart()?.transcript.orEmpty()
        core?.sent()
        learn(shown, final, current.transcript.raw)
    }

    /** `learnFromSentTranscript`: a failure costs the user nothing they sent. */
    private fun learn(shown: String, sent: String, raw: String?) {
        val project = box.project.takeIf { it.isNotEmpty() } ?: return
        if (!VoiceCompose.transcriptWasEdited(shown, sent, raw)) return
        val api = api ?: return
        val host = host ?: return
        scope?.launch {
            val learned = try {
                api.voiceLearn(project, shown, sent)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return@launch
            }
            if (learned.isEmpty()) return@launch
            host.toast(
                ErrorToastMessage(
                    "Learned: " + learned.joinToString(", ") { it.word },
                    action = ErrorToastMessage.Action("Manage", host.openVoiceSettings),
                    kind = ErrorToastMessage.Kind.SUCCESS,
                ),
            )
        }
    }

    /** The tab went: the microphone goes, and a voice the chat's draft does not keep is deleted. */
    internal fun close() {
        recorder?.cancel()
        mirror?.cancel()
        mirror = null
        core?.close()
        core = null
        draft = null
    }

    companion object {
        const val MIC_BLOCKED = "One voice message per message. Remove this one to record another."
        const val RECORD_LABEL = "Record a voice message"

        /** What "Message not sent" adds when the message had a voice part: it comes back as its words. */
        fun backNote(content: String): String =
            if (VoiceMessage.split(content).voice != null) "; the voice message came back as its transcript, without the recording" else ""
    }
}
