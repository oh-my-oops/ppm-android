package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.VoiceTranscript
import dev.ohmyoops.ppm.state.VoiceCompose.TranscriptStatus
import dev.ohmyoops.ppm.state.VoiceCompose.UploadStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit

/**
 * The upload and the transcript answering at the same moment on two threads: neither result may be
 * lost (a lost transcript left the voice message with no text, waiting forever).
 */
class VoiceMessageDraftRaceTest {
    private class Backend : VoiceMessageDraft.Backend {
        val together = CyclicBarrier(2)

        override suspend fun upload(name: String, mimeType: String, bytes: ByteArray): String? {
            together.await(5, TimeUnit.SECONDS)
            return "/uploads/$name"
        }

        override suspend fun discard(path: String) {}

        override suspend fun transcribe(wav: ByteArray, typed: String?): VoiceTranscript {
            together.await(5, TimeUnit.SECONDS)
            return VoiceTranscript(raw = "hi", text = "hi", cleaned = false, cleanupError = null, transcribeMs = 1.0, cleanupMs = 0.0, reviewBeforeSend = true, cleanupSkipped = false)
        }

        override suspend fun fetch(path: String): ByteArray = ByteArray(0)
    }

    @Test
    fun `an upload and a transcript landing together both stay`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            repeat(1_000) { i ->
                val draft = VoiceMessageDraft(scope, Backend())
                draft.begin(byteArrayOf(1, 2), 2)
                val until = System.currentTimeMillis() + 5_000
                while (draft.draft.value.let { it?.upload == UploadStatus.UPLOADING || it?.transcript?.status == TranscriptStatus.PROCESSING } &&
                    System.currentTimeMillis() < until
                ) {
                    Thread.yield()
                }
                val d = draft.draft.value
                assertEquals("round $i: the upload", UploadStatus.DONE, d?.upload)
                assertEquals("round $i: the transcript", TranscriptStatus.READY, d?.transcript?.status)
            }
        } finally {
            scope.cancel()
        }
    }
}
