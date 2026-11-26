package dev.ohmyoops.ppm.app.ui.webbrowser

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserFrame
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Pages' sound, played on this device (`pcm-audio-player.ts`): signed 16-bit PCM from the host,
 * written to an [AudioTrack] on a thread of its own, so neither the socket's reader nor the UI
 * thread ever waits on the speaker. A backlog past [MAX_QUEUED] chunks is dropped rather than
 * played late, as the web's player skips ahead when its schedule falls behind.
 */
internal class WebBrowserAudio {
    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "ppm-browser-audio").apply { isDaemon = true } }
    private val queued = AtomicInteger(0)
    private var track: AudioTrack? = null
    private var rate = 0
    private var channels = 0

    @Volatile
    private var closed = false

    fun push(frame: WebBrowserFrame.Sound) {
        if (closed || frame.length <= 0 || frame.sampleRate <= 0 || frame.channels !in 1..2) return
        if (queued.incrementAndGet() > MAX_QUEUED) {
            queued.decrementAndGet()
            return
        }
        val pcm = frame.payload.copyOfRange(frame.offset, frame.offset + frame.length)
        writer.execute {
            try {
                if (!closed) trackFor(frame.sampleRate, frame.channels)?.write(pcm, 0, pcm.size)
            } catch (_: RuntimeException) {
                // A device with no output, or one taken away mid-write: the page plays on, silent.
            } finally {
                queued.decrementAndGet()
            }
        }
    }

    private fun trackFor(sampleRate: Int, count: Int): AudioTrack? {
        val current = track
        if (current != null && rate == sampleRate && channels == count) return current
        current?.release()
        val mask = if (count == 2) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val min = AudioTrack.getMinBufferSize(sampleRate, mask, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return null
        val made = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_UNKNOWN).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(sampleRate).setChannelMask(mask).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(min, sampleRate * count * 2 / 4))
            .build()
        made.play()
        track = made
        rate = sampleRate
        channels = count
        return made
    }

    fun close() {
        closed = true
        writer.execute {
            track?.let { runCatching { it.pause(); it.flush(); it.release() } }
            track = null
        }
        writer.shutdown()
    }

    private companion object {
        /** About a second of 24 kHz sound in the host's chunks. */
        const val MAX_QUEUED = 24
    }
}
