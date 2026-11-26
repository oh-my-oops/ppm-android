package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.protocol.StoredVoiceDraft
import dev.ohmyoops.ppm.protocol.StoredVoiceTranscript
import dev.ohmyoops.ppm.protocol.VoicePart
import dev.ohmyoops.ppm.protocol.VoiceTimings
import dev.ohmyoops.ppm.protocol.VoiceTranscript
import dev.ohmyoops.ppm.state.VoiceCompose.TranscriptStatus
import dev.ohmyoops.ppm.state.VoiceCompose.UploadStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** `voice-message-compose.ts`, `voice-message-timings.ts` and `use-voice-message-draft.ts`, as the composer uses them. */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceMessageComposeTest {
    private val path = "/home/u/.ppm/uploads/voice-20261126T101500.wav"

    @Test
    fun `the gate follows the transcript first, then the upload`() {
        assertEquals(VoiceGate.NONE, VoiceCompose.gate(null, null))
        assertEquals(VoiceGate.FAILED, VoiceCompose.gate(TranscriptStatus.READY, UploadStatus.ERROR))
        assertEquals(VoiceGate.TRANSCRIBING, VoiceCompose.gate(TranscriptStatus.PROCESSING, UploadStatus.DONE))
        assertEquals(VoiceGate.UPLOADING, VoiceCompose.gate(TranscriptStatus.READY, UploadStatus.UPLOADING))
        assertEquals(VoiceGate.READY, VoiceCompose.gate(TranscriptStatus.READY, UploadStatus.DONE))
    }

    @Test
    fun `Send while transcribing queues, an emptied transcript holds, a failure refuses`() {
        assertEquals(VoiceSendDecision.SEND, VoiceCompose.decideSend(VoiceGate.NONE, false))
        assertEquals(VoiceSendDecision.QUEUE, VoiceCompose.decideSend(VoiceGate.TRANSCRIBING, false))
        assertEquals(VoiceSendDecision.QUEUE, VoiceCompose.decideSend(VoiceGate.UPLOADING, false))
        assertEquals(VoiceSendDecision.HOLD, VoiceCompose.decideSend(VoiceGate.UPLOADING, true))
        assertEquals(VoiceSendDecision.HOLD, VoiceCompose.decideSend(VoiceGate.READY, true))
        assertEquals(VoiceSendDecision.SEND, VoiceCompose.decideSend(VoiceGate.READY, false))
        assertEquals(VoiceSendDecision.REFUSE, VoiceCompose.decideSend(VoiceGate.FAILED, false))
    }

    @Test
    fun `only a tidied ready draft with review off sends itself, once`() {
        assertTrue(VoiceCompose.shouldAutoSend(VoiceGate.READY, reviewBeforeSend = false, cleaned = true))
        assertFalse(VoiceCompose.shouldAutoSend(VoiceGate.READY, reviewBeforeSend = true, cleaned = true))
        assertFalse(VoiceCompose.shouldAutoSend(VoiceGate.READY, reviewBeforeSend = false, cleaned = false))
        assertEquals(VoiceAutoSendStep.SEND, VoiceCompose.autoSendStep(true, "a", null, queued = false, blocked = false))
        assertEquals(VoiceAutoSendStep.WAIT, VoiceCompose.autoSendStep(true, "a", null, queued = false, blocked = true))
        assertEquals(VoiceAutoSendStep.IDLE, VoiceCompose.autoSendStep(true, "a", "a", queued = false, blocked = false))
        assertEquals(VoiceAutoSendStep.IDLE, VoiceCompose.autoSendStep(true, "a", null, queued = true, blocked = false))
    }

    @Test
    fun `the voice part goes last, after what was typed`() {
        val part = VoicePart(path, 5, "hello")
        assertEquals("typed\n\n[Voice message (0:05)", VoiceCompose.content("  typed ", part).substringBefore(", transcribed"))
        assertTrue(VoiceCompose.content("", part).startsWith("[Voice message (0:05)"))
        assertEquals("typed", VoiceCompose.content("typed", null))
    }

    @Test
    fun `an edit is a change of words, not of spaces nor a return to Whisper's own text`() {
        assertTrue(VoiceCompose.transcriptWasEdited("mở BPM", "mở PPM"))
        assertFalse(VoiceCompose.transcriptWasEdited("mở  PPM ", "mở PPM"))
        assertFalse(VoiceCompose.transcriptWasEdited("mở PPM", "mở BPM", raw = "mở BPM"))
        assertFalse(VoiceCompose.transcriptWasEdited("x", ""))
    }

    @Test
    fun `file names, the footer and failures read as on the web`() {
        assertEquals("voice-20261126T101500.wav", VoiceCompose.fileName("audio/wav", Instant.parse("2026-11-26T10:15:00.123Z")))
        assertEquals("voice-20261126T101500.m4a", VoiceCompose.fileName("audio/mp4", Instant.parse("2026-11-26T10:15:00Z")))
        assertEquals("Transcribed 2.8s · tidied 1.1s · read it, then send", VoiceCompose.footer(2800.0, 1100.0, cleaned = true, reviewBeforeSend = true))
        assertEquals("Transcribed 2.8s · read it, then send", VoiceCompose.footer(2800.0, 0.0, cleaned = false, reviewBeforeSend = false))
        assertEquals(VoiceFailureAction.WHISPER_MISSING, VoiceCompose.failureAction("whisper_missing"))
        assertEquals(VoiceFailureAction.TURNED_OFF, VoiceCompose.failureAction("voice_messages_off"))
        assertEquals(VoiceFailureAction.FAILED, VoiceCompose.failureAction(null))
    }

    @Test
    fun `the timing line adds up each step`() {
        val t = VoiceTimings(browserConvertMs = 100.0, requestMs = 4200.0, serverMs = 4000.0, receiveMs = 300.0, transcribeMs = 2800.0, cleanupMs = 1100.0, cleaned = true)
        assertEquals(500.0, VoiceCompose.uploadMs(t), 0.0)
        assertEquals("4.3s · Whisper 2.8s · Haiku 1.1s", VoiceCompose.timingSummary(t))
        assertEquals("4.3s · Whisper 2.8s · as heard", VoiceCompose.timingSummary(t.copy(cleaned = false, cleanupSkipped = true)))
        val rows = VoiceCompose.timingRows(t.copy(serverMs = null))
        assertEquals("Upload and reply" to "0.3s", rows[1])
        assertEquals("Convert on the host" to "—", rows[2])
        assertEquals("Total" to "4.3s", rows.last())
        assertEquals("heard", VoiceCompose.originalToShow(cleaned = true, raw = " heard ", shown = "tidied"))
        assertNull(VoiceCompose.originalToShow(cleaned = false, raw = "heard", shown = "tidied"))
    }

    /** A server that answers each call when the test says so. */
    private class FakeBackend : VoiceMessageDraft.Backend {
        val upload = CompletableDeferred<String?>()
        var transcript = CompletableDeferred<VoiceTranscript>()
        val discarded = mutableListOf<String>()
        val typedSeen = mutableListOf<String?>()
        var typedNow = ""
        var fetched = 0

        override suspend fun upload(name: String, mimeType: String, bytes: ByteArray) = upload.await()

        override suspend fun discard(path: String) {
            discarded += path
        }

        override suspend fun transcribe(wav: ByteArray, typed: String?): VoiceTranscript {
            typedSeen += typed
            return transcript.await()
        }

        override suspend fun fetch(path: String): ByteArray {
            fetched++
            return byteArrayOf(1)
        }

        override fun now() = 1_000L

        override fun typed() = typedNow
    }

    private fun heard(text: String, cleaned: Boolean = true) =
        VoiceTranscript(raw = "raw $text", text = text, cleaned = cleaned, cleanupError = null, transcribeMs = 2800.0, cleanupMs = 1100.0, reviewBeforeSend = true, cleanupSkipped = false)

    private fun TestScope.newDraft(backend: FakeBackend, persisted: MutableList<StoredVoiceDraft?>, notices: MutableList<VoiceMessageDraft.Notice>) =
        VoiceMessageDraft(this, backend, onPersist = { persisted += it }, notify = { notices += it })

    @Test
    fun `upload and transcript run side by side, and the ready draft is a voice part the draft keeps`() = runTest {
        val backend = FakeBackend().apply { typedNow = " and this " }
        val persisted = mutableListOf<StoredVoiceDraft?>()
        val draft = newDraft(backend, persisted, mutableListOf())
        draft.begin(byteArrayOf(1, 2), 7)
        runCurrent()
        assertEquals(VoiceGate.TRANSCRIBING, draft.draft.value!!.gate)
        assertEquals(listOf<String?>("and this"), backend.typedSeen)
        assertNull(draft.voicePart())
        backend.upload.complete(path)
        runCurrent()
        assertEquals(StoredVoiceDraft(path, 7), persisted.last())
        backend.transcript.complete(heard("mở PPM"))
        runCurrent()
        assertEquals(VoiceGate.READY, draft.draft.value!!.gate)
        assertEquals(VoicePart(path, 7, "mở PPM"), draft.voicePart())
        assertEquals("mở PPM", persisted.last()!!.transcript!!.text)
        draft.setText("mở PPM nhé")
        assertEquals("mở PPM nhé", persisted.last()!!.transcript!!.text)
        assertEquals("raw mở PPM", persisted.last()!!.transcript!!.raw)
        // Sent: the message names the file, so it is kept and the draft is not saved again.
        val saves = persisted.size
        draft.sent()
        runCurrent()
        assertNull(draft.draft.value)
        assertEquals(saves, persisted.size)
        assertTrue(backend.discarded.isEmpty())
    }

    @Test
    fun `nothing heard drops the draft and its upload`() = runTest {
        val backend = FakeBackend()
        val notices = mutableListOf<VoiceMessageDraft.Notice>()
        val draft = newDraft(backend, mutableListOf(), notices)
        draft.begin(byteArrayOf(1), 2)
        backend.upload.complete(path)
        backend.transcript.complete(heard("  "))
        runCurrent()
        assertNull(draft.draft.value)
        assertEquals(listOf(VoiceMessageDraft.Notice.NOTHING_PICKED_UP), notices)
        assertEquals(listOf(path), backend.discarded)
    }

    @Test
    fun `no Whisper on the host drops the draft, a turned-off feature keeps it as a failure`() = runTest {
        val backend = FakeBackend()
        val notices = mutableListOf<VoiceMessageDraft.Notice>()
        val draft = newDraft(backend, mutableListOf(), notices)
        draft.begin(byteArrayOf(1), 2)
        backend.upload.complete(path)
        backend.transcript.completeExceptionally(PpmError.Server(409, "Whisper is not installed on this host", "whisper_missing"))
        runCurrent()
        assertNull(draft.draft.value)
        assertEquals(listOf(VoiceMessageDraft.Notice.WHISPER_MISSING), notices)

        val again = FakeBackend()
        val second = newDraft(again, mutableListOf(), notices)
        second.begin(byteArrayOf(1), 2)
        again.upload.complete(path)
        again.transcript.completeExceptionally(PpmError.Server(409, "Voice messages are turned off", "voice_messages_off"))
        runCurrent()
        assertEquals(TranscriptStatus.ERROR, second.draft.value!!.transcript.status)
        assertEquals("Voice messages are turned off", second.draft.value!!.transcript.error)
        assertEquals(VoiceMessageDraft.Notice.TURNED_OFF, notices.last())
        assertEquals(VoiceGate.FAILED, second.draft.value!!.gate)
        // Retry runs the same recording again.
        again.transcript = CompletableDeferred(heard("ok"))
        second.retry()
        runCurrent()
        assertEquals(TranscriptStatus.READY, second.draft.value!!.transcript.status)
    }

    @Test
    fun `an upload landing after the draft went is deleted`() = runTest {
        val backend = FakeBackend()
        val draft = newDraft(backend, mutableListOf(), mutableListOf())
        draft.begin(byteArrayOf(1), 2)
        runCurrent()
        draft.remove()
        backend.upload.complete(path)
        runCurrent()
        assertEquals(listOf(path), backend.discarded)
    }

    @Test
    fun `a restored draft waits to be read, and one without a transcript can be transcribed again`() = runTest {
        val backend = FakeBackend()
        val draft = newDraft(backend, mutableListOf(), mutableListOf())
        draft.restore(StoredVoiceDraft(path, 9, StoredVoiceTranscript(text = "edited", shown = "tidied", cleaned = true, transcribeMs = 1.0, cleanupMs = 1.0)))
        val restored = draft.draft.value!!
        assertEquals(true, restored.transcript.reviewBeforeSend)
        assertEquals("edited", restored.transcript.initialText)
        assertEquals("edited", draft.text)
        assertFalse(restored.local)
        // Let go of for another chat: the chat's draft still names the upload, so it stays.
        draft.detach()
        runCurrent()
        assertTrue(backend.discarded.isEmpty())

        draft.restore(StoredVoiceDraft(path, 9))
        assertTrue(draft.draft.value!!.transcript.interrupted)
        backend.transcript.complete(heard("again"))
        draft.retry()
        runCurrent()
        assertEquals(1, backend.fetched)
        assertEquals("again", draft.text)
        assertEquals(TranscriptStatus.READY, draft.draft.value!!.transcript.status)
    }

    @Test
    fun `an emptied transcript is blank, and closing keeps only an upload the chat's draft names`() = runTest {
        val backend = FakeBackend()
        val draft = newDraft(backend, mutableListOf(), mutableListOf())
        draft.begin(byteArrayOf(1), 2)
        runCurrent()
        // Closed before the upload saved: nothing names it, so it goes when it lands.
        draft.close()
        backend.upload.complete(path)
        runCurrent()
        assertEquals(listOf(path), backend.discarded)

        val kept = FakeBackend()
        val second = newDraft(kept, mutableListOf(), mutableListOf())
        second.begin(byteArrayOf(1), 2)
        kept.upload.complete(path)
        kept.transcript.complete(heard("hi"))
        runCurrent()
        second.setText("  ")
        assertTrue(second.blank.value)
        second.close()
        runCurrent()
        assertTrue(kept.discarded.isEmpty())
    }
}
