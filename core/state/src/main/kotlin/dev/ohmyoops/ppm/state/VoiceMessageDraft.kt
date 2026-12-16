package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.protocol.StoredVoiceDraft
import dev.ohmyoops.ppm.protocol.StoredVoiceTranscript
import dev.ohmyoops.ppm.protocol.VoicePart
import dev.ohmyoops.ppm.protocol.VoiceTimings
import dev.ohmyoops.ppm.protocol.VoiceTranscript
import dev.ohmyoops.ppm.state.VoiceCompose.TranscriptStatus
import dev.ohmyoops.ppm.state.VoiceCompose.UploadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.util.UUID

/** The voice message waiting in a composer (`VoiceDraft` of `use-voice-message-draft.ts`). */
data class VoiceDraft(
    val id: String,
    val durationSec: Int,
    /** This device holds the recording; a draft restored from the chat's draft plays the uploaded copy. */
    val local: Boolean,
    val upload: UploadStatus,
    val uploadPath: String? = null,
    val transcript: Transcript,
) {
    data class Transcript(
        val status: TranscriptStatus,
        /** When the current run started, in epoch milliseconds, for "… 4s". */
        val startedAt: Long,
        /** The text PPM put in the box (tidied, or raw when the clean-up failed or was off). */
        val shown: String = "",
        /** Whisper's own text, never sent. */
        val raw: String? = null,
        val cleaned: Boolean = false,
        /** The clean-up is off by choice: the raw text is the intended one. */
        val cleanupSkipped: Boolean = false,
        val cleanupError: String? = null,
        val transcribeMs: Double = 0.0,
        val cleanupMs: Double = 0.0,
        val timings: VoiceTimings? = null,
        /** The server's setting when it answered: fresher than the composer's. */
        val reviewBeforeSend: Boolean? = null,
        /** What the box starts with when it is not [shown]: a restored draft's edited text. */
        val initialText: String? = null,
        /** The app went before the transcript came: offered as "Transcribe again". */
        val interrupted: Boolean = false,
        val error: String? = null,
    )

    val gate: VoiceGate get() = VoiceCompose.gate(transcript.status, upload)

    /** A transcript the user chose not to have tidied counts as tidied for sending; only a failed clean-up holds. */
    val cleanedForSend: Boolean get() = transcript.cleaned || transcript.cleanupSkipped
}

/**
 * One composer's voice draft (`useVoiceMessageDraft`). Upload and transcript start together the
 * moment recording stops; every late answer is checked against the draft's id, so a draft removed
 * meanwhile is never revived, and an upload that lands after the removal is deleted. The text the
 * user edits is kept here, read by the send.
 */
class VoiceMessageDraft(
    private val scope: CoroutineScope,
    private val backend: Backend,
    /** The voice as the chat's draft should keep it changed (null: none); not called for a send. */
    private val onPersist: ((StoredVoiceDraft?) -> Unit)? = null,
    private val notify: (Notice) -> Unit = {},
) {
    /** What the server is asked: the upload, its removal, the transcript, the stored copy back. */
    interface Backend {
        /** Where the server saved the file, or null when it would not. */
        suspend fun upload(name: String, mimeType: String, bytes: ByteArray): String?

        suspend fun discard(path: String)

        /** [typed]: what is in the box now, for the clean-up's context. */
        suspend fun transcribe(wav: ByteArray, typed: String?): VoiceTranscript

        /** A stored recording's bytes, for "Transcribe again" on a draft restored from storage. */
        suspend fun fetch(path: String): ByteArray

        fun now(): Long = System.currentTimeMillis()

        /** A clock for step timings, in milliseconds. */
        fun monotonic(): Double = System.nanoTime() / 1e6

        /** What is typed in the composer right now. */
        fun typed(): String = ""
    }

    /** What the composer says out loud about a draft. */
    enum class Notice {
        /** "Nothing was picked up": the draft went. */
        NOTHING_PICKED_UP,

        /** The host has no Whisper: the draft went, and the install is offered. */
        WHISPER_MISSING,

        /** Voice messages were turned off elsewhere mid-transcript. */
        TURNED_OFF,
    }

    private val _draft = MutableStateFlow<VoiceDraft?>(null)
    val draft: StateFlow<VoiceDraft?> = _draft

    /** The user emptied the transcript: the send button follows it. */
    private val _blank = MutableStateFlow(false)
    val blank: StateFlow<Boolean> = _blank

    /** The transcript as the box holds it now. */
    var text: String = ""
        private set

    /** The recording this device holds for the current draft. */
    private var held: Pair<String, ByteArray>? = null
    private var transcribing: Job? = null

    /** What was last handed to [onPersist], so an unchanged voice is not saved again, and the upload it names is kept. */
    private var persisted: StoredVoiceDraft? = null
    private var persistedAny = false

    private fun commit(next: VoiceDraft?, silent: Boolean = false) {
        _draft.value = next
        if (!silent) persist()
    }

    private fun persist() {
        val stored = stored()
        if (persistedAny && stored == persisted) return
        persisted = stored
        persistedAny = true
        onPersist?.invoke(stored)
    }

    private fun patch(id: String, change: (VoiceDraft) -> VoiceDraft) {
        // The upload and the transcript can land at once on two threads (a scope that is not the main
        // one): a compare-and-set keeps one from writing back the other's older draft.
        while (true) {
            val current = _draft.value ?: return
            if (current.id != id) return
            if (_draft.compareAndSet(current, change(current))) break
        }
        persist()
    }

    /** What the chat's draft keeps of the voice now (`voiceDraftToStored`): nothing until the upload landed. */
    fun stored(): StoredVoiceDraft? {
        val d = _draft.value ?: return null
        val path = d.uploadPath
        if (d.upload != UploadStatus.DONE || path == null) return null
        val t = d.transcript
        if (t.status != TranscriptStatus.READY) return StoredVoiceDraft(path, d.durationSec)
        return StoredVoiceDraft(
            path,
            d.durationSec,
            StoredVoiceTranscript(
                text = text, shown = t.shown, raw = t.raw, cleaned = t.cleaned, cleanupSkipped = t.cleanupSkipped,
                cleanupError = t.cleanupError, transcribeMs = t.transcribeMs, cleanupMs = t.cleanupMs, timings = t.timings,
            ),
        )
    }

    private fun keptByChatDraft(d: VoiceDraft): Boolean =
        onPersist != null && d.uploadPath != null && d.uploadPath == persisted?.path

    private fun clear(mode: String) {
        val current = _draft.value ?: return
        transcribing?.cancel()
        transcribing = null
        val keep = mode == "send" || (mode == "detach" && keptByChatDraft(current))
        current.uploadPath?.takeIf { !keep }?.let { path -> scope.launch { runCatching { backend.discard(path) } } }
        held = null
        text = ""
        _blank.value = false
        commit(null, silent = mode != "remove")
        if (mode != "remove") {
            persisted = null
            persistedAny = false
        }
    }

    /** ×, or nothing picked up: the upload is deleted and the chat's draft forgets the voice. */
    fun remove() = clear("remove")

    /** The message carrying it went: the message names the file now. */
    fun sent() = clear("send")

    /** Another chat, or an edit cancelled: let go without touching the chat's draft, whose voice still names the upload. */
    fun detach() = clear("detach")

    /** A finished recording becomes the draft (a 16 kHz WAV); a second one while a draft exists is ignored. */
    fun begin(wav: ByteArray, durationSec: Int, mimeType: String = "audio/wav") {
        if (_draft.value != null) return
        val id = UUID.randomUUID().toString()
        held = id to wav
        text = ""
        _blank.value = false
        commit(
            VoiceDraft(
                id, durationSec, local = true, upload = UploadStatus.UPLOADING,
                transcript = VoiceDraft.Transcript(TranscriptStatus.PROCESSING, backend.now()),
            ),
        )
        runUpload(id, wav, mimeType)
        runTranscript(id, wav)
    }

    private fun runUpload(id: String, bytes: ByteArray, mimeType: String) {
        scope.launch {
            val path = try {
                backend.upload(VoiceCompose.fileName(mimeType), mimeType, bytes)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (_draft.value?.id != id) {
                if (path != null) runCatching { backend.discard(path) }
                return@launch
            }
            patch(id) { it.copy(upload = if (path != null) UploadStatus.DONE else UploadStatus.ERROR, uploadPath = path) }
        }
    }

    private fun runTranscript(id: String, wav: ByteArray, convertMs: Double = 0.0) {
        transcribing?.cancel()
        patch(id) { it.copy(transcript = it.transcript.copy(status = TranscriptStatus.PROCESSING, startedAt = backend.now(), error = null, interrupted = false)) }
        transcribing = scope.launch {
            val started = backend.monotonic()
            val result = try {
                backend.transcribe(wav, backend.typed().trim().ifEmpty { null })
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (_draft.value?.id != id) return@launch
                failed(id, error)
                return@launch
            }
            val timings = VoiceTimings(
                browserConvertMs = convertMs, requestMs = backend.monotonic() - started,
                serverMs = result.serverMs, receiveMs = result.receiveMs, convertMs = result.convertMs,
                transcribeMs = result.transcribeMs, cleanupMs = result.cleanupMs, cleaned = result.cleaned, cleanupSkipped = result.cleanupSkipped,
            )
            if (_draft.value?.id != id) return@launch
            if (result.text.isBlank()) {
                clear("remove")
                notify(Notice.NOTHING_PICKED_UP)
                return@launch
            }
            text = result.text
            _blank.value = false
            patch(id) {
                it.copy(
                    transcript = VoiceDraft.Transcript(
                        TranscriptStatus.READY, it.transcript.startedAt, shown = result.text, raw = result.raw, cleaned = result.cleaned,
                        cleanupSkipped = result.cleanupSkipped, cleanupError = result.cleanupError, transcribeMs = result.transcribeMs,
                        cleanupMs = result.cleanupMs, timings = timings, reviewBeforeSend = result.reviewBeforeSend,
                    ),
                )
            }
        }
    }

    private fun failed(id: String, error: Exception) {
        when (VoiceCompose.failureAction((error as? PpmError.Server)?.code)) {
            VoiceFailureAction.WHISPER_MISSING -> {
                clear("remove")
                notify(Notice.WHISPER_MISSING)
                return
            }
            VoiceFailureAction.TURNED_OFF -> notify(Notice.TURNED_OFF)
            VoiceFailureAction.FAILED -> Unit
        }
        val message = error.message ?: error.toString()
        patch(id) { it.copy(transcript = it.transcript.copy(status = TranscriptStatus.ERROR, error = message)) }
    }

    /**
     * The voice the chat's draft kept, back in the composer (`restore`). Ignored while a voice is
     * already here. Never sends itself: it waits to be read, whatever the review setting says.
     */
    fun restore(stored: StoredVoiceDraft) {
        if (_draft.value != null) return
        val id = UUID.randomUUID().toString()
        val t = stored.transcript
        val now = backend.now()
        val transcript = if (t == null) {
            text = ""
            VoiceDraft.Transcript(TranscriptStatus.ERROR, now, interrupted = true, error = INTERRUPTED)
        } else {
            text = t.text
            VoiceDraft.Transcript(
                TranscriptStatus.READY, now, shown = t.shown, raw = t.raw, cleaned = t.cleaned, cleanupSkipped = t.cleanupSkipped,
                cleanupError = t.cleanupError, transcribeMs = t.transcribeMs, cleanupMs = t.cleanupMs, timings = t.timings,
                initialText = t.text, reviewBeforeSend = true,
            )
        }
        held = null
        _blank.value = t != null && text.isBlank()
        commit(VoiceDraft(id, stored.durationSec, local = false, upload = UploadStatus.DONE, uploadPath = stored.path, transcript = transcript), silent = true)
        persisted = stored()
        persistedAny = true
    }

    /** Run again whatever failed: the transcript, the upload, or both (`retry`). */
    fun retry() {
        val current = _draft.value ?: return
        val recording = held?.takeIf { it.first == current.id }?.second
        if (recording == null) {
            if (current.transcript.status == TranscriptStatus.ERROR) transcribeUploaded(current)
            return
        }
        if (current.upload == UploadStatus.ERROR) {
            patch(current.id) { it.copy(upload = UploadStatus.UPLOADING) }
            runUpload(current.id, recording, "audio/wav")
        }
        if (current.transcript.status == TranscriptStatus.ERROR) runTranscript(current.id, recording)
    }

    /** "Transcribe again" on a restored draft: the uploaded copy fetched and sent through the same request. */
    private fun transcribeUploaded(current: VoiceDraft) {
        val path = current.uploadPath ?: return
        val id = current.id
        patch(id) { it.copy(transcript = it.transcript.copy(status = TranscriptStatus.PROCESSING, startedAt = backend.now(), error = null, interrupted = false)) }
        transcribing?.cancel()
        transcribing = scope.launch {
            val bytes = try {
                backend.fetch(path)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (_draft.value?.id != id) return@launch
                val message = "the recording could not be read back (${error.message ?: error})"
                patch(id) { it.copy(transcript = it.transcript.copy(status = TranscriptStatus.ERROR, error = message)) }
                return@launch
            }
            if (_draft.value?.id != id) return@launch
            held = id to bytes
            runTranscript(id, bytes)
        }
    }

    /** The transcript edited: saved like typed text. */
    fun setText(next: String) {
        text = next
        _blank.value = next.isBlank()
        persist()
    }

    /** The voice part to send, or null without a ready draft whose upload landed. */
    fun voicePart(): VoicePart? {
        val d = _draft.value ?: return null
        val path = d.uploadPath ?: return null
        if (d.transcript.status != TranscriptStatus.READY) return null
        return VoicePart(path, d.durationSec, text)
    }

    /**
     * The composer went with a voice still in it: one the chat's draft keeps stays for it to bring
     * back; any other goes, and one still on its way is deleted when it lands.
     */
    fun close() {
        val current = _draft.value ?: return
        transcribing?.cancel()
        _draft.value = null
        val path = current.uploadPath
        if (path != null && !keptByChatDraft(current)) scope.launch { runCatching { backend.discard(path) } }
    }

    companion object {
        /** `VOICE_INTERRUPTED_MESSAGE`, in the app's words. */
        const val INTERRUPTED = "The app was closed before this was transcribed."
    }
}
