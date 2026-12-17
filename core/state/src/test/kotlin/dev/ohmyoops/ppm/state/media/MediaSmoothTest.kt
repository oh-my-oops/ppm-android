package dev.ohmyoops.ppm.state.media

import dev.ohmyoops.ppm.protocol.MediaProbeInfo
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Original / Smooth (web 5f345b46d): which copy the player asks for. A project or host video the
 * device plays itself moves to `transcode?quality=smooth` once the server is known to make it; a
 * report card's video switches between its two stored copies; both carry on where they were.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MediaSmoothTest {
    private class Backend : MediaBackend {
        val probes = mutableListOf<MediaSource>()
        val raw = mutableListOf<Pair<MediaSource, Boolean>>()
        val streams = mutableListOf<Pair<Double, Boolean>>()
        val stops = mutableListOf<String>()
        var probing: suspend () -> MediaProbeInfo = { MediaProbeInfo(true, duration = 100.0) }
        override fun raw(source: MediaSource) = error("the smooth-aware form is the one called")
        override fun raw(source: MediaSource, smooth: Boolean) =
            ("https://example.test/raw" + if (smooth) "?variant=smooth" else "").toHttpUrl().also { raw += source to smooth }
        override fun transcode(source: MediaSource, start: Double, sid: String) = error("the smooth-aware form is the one called")
        override fun transcode(source: MediaSource, start: Double, sid: String, smooth: Boolean) =
            "https://example.test/transcode".toHttpUrl().also { streams += start to smooth }
        override suspend fun probe(source: MediaSource): MediaProbeInfo { probes += source; return probing() }
        override suspend fun stop(source: MediaSource, sid: String) { stops += sid }
    }

    private fun kotlinx.coroutines.test.TestScope.controller(backend: Backend): MediaPlaybackController {
        var id = 0
        return MediaPlaybackController(backend, backgroundScope) { "s_" + ++id }
    }

    @Test fun `opened on Smooth, a playable video waits for the probe and then plays the held stream`() = runTest {
        val backend = Backend()
        val gate = CompletableDeferred<MediaProbeInfo>()
        backend.probing = { gate.await() }
        val media = controller(backend)
        media.setSmooth(true)
        media.setSource(MediaSource("p", "clip.mp4"))
        media.show(); runCurrent()
        // Nothing of the original is fetched while the answer is out: the link Smooth is for cannot spare it.
        assertTrue(backend.raw.isEmpty())
        assertEquals(SmoothProbe.PENDING, media.state.value.smoothProbe)
        assertEquals(QualityToggleState(VideoQuality.SMOOTH, smoothPending = true), explorerQualityToggle(media.state.value))
        gate.complete(MediaProbeInfo(true, duration = 60.0)); runCurrent()
        assertEquals(MediaMode.TRANSCODE, media.state.value.mode)
        assertEquals(listOf(0.0 to true), backend.streams)
        assertEquals(60.0, media.state.value.durationSeconds!!, 0.0)
        assertEquals(QualityToggleState(VideoQuality.SMOOTH, smoothPending = false), explorerQualityToggle(media.state.value))
        // Back to Original where it was, the server's job stopped.
        media.onProgress(media.state.value.playback!!.id, 12.0)
        media.setSmooth(false); runCurrent()
        assertEquals(MediaMode.NATIVE, media.state.value.mode)
        assertEquals(12.0, media.state.value.playback!!.initialPositionSeconds, 0.0)
        assertEquals(listOf(MediaSource("p", "clip.mp4") to false), backend.raw)
        assertEquals(listOf("s_1"), backend.stops)
        // And Smooth again: the server is known to make it, so no second probe.
        media.onProgress(media.state.value.playback!!.id, 20.0)
        media.setSmooth(true); runCurrent()
        assertEquals(1, backend.probes.size)
        assertEquals(20.0 to true, backend.streams.last())
        media.close(); runCurrent()
    }

    @Test fun `a switch to Smooth mid-play keeps the original going until the answer`() = runTest {
        val backend = Backend()
        val gate = CompletableDeferred<MediaProbeInfo>()
        backend.probing = { gate.await() }
        val media = controller(backend)
        media.setSource(MediaSource(null, "/home/u/clip.mov")); media.show()
        val native = media.state.value.playback!!
        assertEquals(QualityToggleState(VideoQuality.ORIGINAL, smoothPending = false), explorerQualityToggle(media.state.value))
        media.onProgress(native.id, 7.5, 30.0, playing = true)
        media.setSmooth(true); runCurrent()
        assertEquals(native, media.state.value.playback)
        assertEquals(QualityToggleState(VideoQuality.SMOOTH, smoothPending = true), explorerQualityToggle(media.state.value))
        gate.complete(MediaProbeInfo(true, duration = 30.0)); runCurrent()
        assertEquals(MediaMode.TRANSCODE, media.state.value.mode)
        assertEquals(listOf(7.5 to true), backend.streams)
        media.close(); runCurrent()
    }

    @Test fun `a server that cannot make Smooth hides the choice and plays the original`() = runTest {
        val backend = Backend()
        backend.probing = { MediaProbeInfo(false) }
        val media = controller(backend)
        media.setSmooth(true)
        media.setSource(MediaSource("p", "clip.webm")); media.show(); runCurrent()
        assertEquals(SmoothProbe.UNAVAILABLE, media.state.value.smoothProbe)
        assertEquals(MediaMode.NATIVE, media.state.value.mode)
        assertEquals(listOf(MediaSource("p", "clip.webm") to false), backend.raw)
        assertNull(explorerQualityToggle(media.state.value))
        assertTrue(backend.streams.isEmpty())
        // A probe that fails (an older server, a dropped link) is the same: no choice, the original.
        val failing = Backend().apply { probing = { throw java.io.IOException("gone") } }
        val other = controller(failing)
        other.setSmooth(true)
        other.setSource(MediaSource("p", "clip.mp4")); other.show(); runCurrent()
        assertNull(explorerQualityToggle(other.state.value))
        assertEquals(MediaMode.NATIVE, other.state.value.mode)
        media.close(); other.close(); runCurrent()
    }

    @Test fun `a file that needs ffmpeg anyway plays the ordinary stream with no choice`() = runTest {
        val backend = Backend()
        val media = controller(backend)
        media.setSmooth(true)
        media.setSource(MediaSource("p", "old.avi")); media.show(); runCurrent()
        assertEquals(listOf(0.0 to false), backend.streams)
        assertNull(explorerQualityToggle(media.state.value))
        // HEVC in a .mov: the native player fails, the ordinary stream takes over, and the choice goes.
        val mov = controller(backend)
        mov.setSource(MediaSource("p", "hevc.mov")); mov.show()
        mov.onPlayerError(mov.state.value.playback!!.id); runCurrent()
        assertTrue(mov.state.value.nativeFallback)
        mov.setSmooth(true); runCurrent()
        assertEquals(0.0 to false, backend.streams.last())
        assertNull(explorerQualityToggle(mov.state.value))
        assertNull(explorerQualityToggle(MediaPlaybackState(source = MediaSource(null, "/a.mp3", MediaKind.AUDIO))))
        media.close(); mov.close(); runCurrent()
    }

    @Test fun `a card's video switches between its stored copies where it was, never probed`() = runTest {
        val backend = Backend()
        val media = controller(backend)
        val source = MediaSource.cardFile("0123456789abcdef0123456789abcdef", "clip.mp4")
        media.setSource(source); media.show()
        assertEquals(MediaMode.NATIVE, media.state.value.mode)
        val original = media.state.value.playback!!
        media.onProgress(original.id, 31.0, 90.0, playing = true)
        media.setSmooth(true)
        val smooth = media.state.value.playback!!
        assertEquals(31.0, smooth.initialPositionSeconds, 0.0)
        assertTrue(media.state.value.playWhenReady)
        assertEquals(listOf(source to false, source to true), backend.raw)
        // A card file is not the File Explorer's: its toggle comes from the viewer.
        assertNull(explorerQualityToggle(media.state.value))
        // A copy the device cannot decode says so, with no probe and no transcode.
        media.onPlayerError(smooth.id); runCurrent()
        assertEquals(MediaMode.UNSUPPORTED, media.state.value.mode)
        assertEquals(CARD_VIDEO_FAILURE_LINE, media.state.value.error!!.message)
        media.retry()
        assertEquals(MediaMode.NATIVE, media.state.value.mode)
        assertTrue(backend.probes.isEmpty()); assertTrue(backend.streams.isEmpty())
        assertFalse(media.state.value.nativeFallback)
        media.close(); runCurrent()
    }

    @Test fun `a card's audio plays natively with no autoplay, never asks for smooth, and reports audio failure`() = runTest {
        val backend = Backend()
        val media = controller(backend)
        val source = MediaSource.cardFile("0123456789abcdef0123456789abcdef", "take-3.wav", MediaKind.AUDIO)
        media.setSmooth(true)
        media.setSource(source); media.show()
        assertEquals(MediaMode.NATIVE, media.state.value.mode)
        assertFalse("card audio never autoplays", media.state.value.playWhenReady)
        assertEquals(listOf(source to false), backend.raw)
        val playback = media.state.value.playback!!
        media.onPlayerError(playback.id, 404); runCurrent()
        assertEquals(MediaMode.UNSUPPORTED, media.state.value.mode)
        assertEquals(CARD_AUDIO_FAILURE_LINE, media.state.value.error!!.message)
        assertEquals(MediaFailure.Audio, mediaFailure(media.state.value))
        media.retry()
        assertEquals(MediaMode.NATIVE, media.state.value.mode)
        assertEquals(listOf(source to false, source to false), backend.raw)
        assertTrue(backend.probes.isEmpty()); assertTrue(backend.streams.isEmpty())
        media.close(); runCurrent()
    }

    @Test fun `hidden and shown again, a smooth stream comes back smooth where it was`() = runTest {
        val backend = Backend()
        val media = controller(backend)
        media.setSmooth(true)
        media.setSource(MediaSource("p", "clip.mp4")); media.show(); runCurrent()
        media.onProgress(media.state.value.playback!!.id, 4.0)
        media.hide(); runCurrent()
        media.show(); runCurrent()
        assertEquals(listOf(0.0 to true, 4.0 to true), backend.streams)
        assertEquals(1, backend.probes.size)
        media.close(); runCurrent()
    }
}
