package dev.ohmyoops.ppm.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import dev.ohmyoops.ppm.protocol.VoiceWav
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/** A finished recording: a 16 kHz mono WAV, which the host's Whisper reads as it is, and its whole seconds. */
class VoiceRecording(val wav: ByteArray, val durationSec: Int)

/**
 * Records one voice message (`useVoiceMessageRecorder`): the microphone as 16 kHz mono PCM, which
 * is both the file uploaded and the WAV Whisper reads, so nothing is converted afterwards. Stops by
 * itself at [maxSeconds]. Stopping lets the microphone go at once and hands the recording to
 * [onFinished]; cancelling lets it go and hands over nothing. Driven from the main thread.
 */
class VoiceRecorder(
    context: Context,
    private val scope: CoroutineScope,
    private val maxSeconds: Int,
    private val onFinished: (VoiceRecording) -> Unit,
) {
    private val context = context.applicationContext

    /** A recording is under way: the composer's bar shows instead of its buttons. */
    var recording by mutableStateOf(false)
        private set

    /** When it started, on [SystemClock.elapsedRealtime], for the bar's clock. */
    var startedAt by mutableLongStateOf(0L)
        private set

    /** The last tenth of a second's loudness, 0…1, for the level bars. */
    var level by mutableFloatStateOf(0f)
        private set

    @Volatile private var running = false
    private var cancelled = false
    private var reader: Job? = null

    val permitted: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Opens the microphone (the permission already held); false when it cannot be opened. */
    fun start(): Boolean {
        if (recording) return true
        val record = openPcmMicrophone() ?: return false
        val pcm = ByteArrayOutputStream()
        val limit = VoiceWav.SAMPLE_RATE * 2 * maxSeconds
        cancelled = false
        running = true
        recording = true
        level = 0f
        startedAt = SystemClock.elapsedRealtime()
        reader = scope.launch {
            withContext(Dispatchers.IO) {
                val chunk = ByteArray(VoiceWav.SAMPLE_RATE / 10 * 2)
                try {
                    while (running && pcm.size() < limit) {
                        val read = record.read(chunk, 0, minOf(chunk.size, limit - pcm.size()))
                        if (read < 0) break
                        pcm.write(chunk, 0, read)
                        val rms = rms(chunk, read)
                        withContext(Dispatchers.Main) { level = rms }
                    }
                } finally {
                    record.stop()
                    record.release()
                }
            }
            running = false
            recording = false
            level = 0f
            if (cancelled || pcm.size() == 0) return@launch
            val samples = pcm.size() / 2
            val seconds = (samples + VoiceWav.SAMPLE_RATE / 2) / VoiceWav.SAMPLE_RATE
            onFinished(VoiceRecording(VoiceWav.fromPcm16(pcm.toByteArray()), seconds.coerceIn(1, maxSeconds)))
        }
        return true
    }

    /** Finish: the microphone goes, the recording is handed over. */
    fun stop() {
        running = false
    }

    /** Drop it: the microphone goes, nothing is handed over. */
    fun cancel() {
        cancelled = true
        running = false
    }

    private fun rms(pcm: ByteArray, length: Int): Float {
        var sum = 0.0
        val count = length / 2
        if (count == 0) return 0f
        for (i in 0 until count) {
            val sample = (pcm[2 * i].toInt() and 0xff) or (pcm[2 * i + 1].toInt() shl 8)
            sum += sample.toDouble() * sample
        }
        // Speech sits well under full scale: a gain so a normal voice fills most of a bar.
        return (sqrt(sum / count) / 32768.0 * 6).coerceIn(0.0, 1.0).toFloat()
    }
}
