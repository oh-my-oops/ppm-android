package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.VoiceReplyConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpokenTextTest {
    @Test
    fun `strips what a voice would misread, as stripForSpeech does`() {
        // Expected text from ppm-rs `stripForSpeech` (ac3a32d5), run under bun.
        val md = "Hiểu là: BPM → PPM\n# Title\nSee **this** and `src/app.ts` [the docs](https://x.y/z).\n\n```js\ncode()\n```\n" +
            "| a | b |\n|---|---|\n- item one\n> quote https://example.com here\n🔧 Bash\n---\n" +
            "Path ~/x/y.txt and <ppm-card>hidden</ppm-card> done_ok _em_"
        assertEquals("Title\nSee this and the docs.\n\nitem one\nquote here\nPath and done_ok em", SpokenText.strip(md))
    }

    @Test
    fun `cuts the answer into sentences and long ones at a comma or a space`() {
        assertEquals(
            listOf("First one.", "Second one!", "Third…", "fourth。fifth", "bullet ok"),
            SpokenText.sentences("First one. Second one!\nThird… fourth。fifth\n\n---\n- bullet ok"),
        )
        val long = "Một hai ba, " + "chữ ".repeat(70) + "cuối cùng. Câu thứ hai! Và ba? ```x``` 42"
        val pieces = SpokenText.sentences(long)
        assertEquals(listOf(52, 18, 0, 0, 0), pieces.map { Regex("chữ").findAll(it).count() })
        assertEquals(listOf("Câu thứ hai!", "Và ba?", "42"), pieces.drop(2))
        assertTrue(pieces.all { it.length <= SpokenText.MAX_SENTENCE_CHARS })
    }

    @Test
    fun `reads Vietnamese when the answer has its letters`() {
        assertEquals("vi", SpokenText.language("Đúng rồi"))
        assertEquals("vi", SpokenText.language("ĐÚNG RỒI"))
        assertEquals("en", SpokenText.language("Hello"))
    }

    private val voices = listOf(
        DeviceVoice("a", "vi-vn-x-gft-local", "vi-VN"),
        DeviceVoice("b", "Google tiếng Việt", "vi-VN"),
        DeviceVoice("c", "Microsoft An Online (Natural)", "vi-VN"),
        DeviceVoice("d", "eSpeak vi", "vi", isDefault = true),
        DeviceVoice("e", "en-us-x-tpf-network", "en-US"),
        DeviceVoice("f", "en-gb-x-gba-local", "en_GB"),
    )

    @Test
    fun `picks the best voice, the locale's region, or the device's pick`() {
        // The same answers as `pickVoice` in browser-voice.ts.
        assertEquals("c", DeviceVoices.pick(voices, "vi")?.id)
        assertEquals("f", DeviceVoices.pick(voices, "en", "en-GB")?.id)
        assertEquals("e", DeviceVoices.pick(voices, "en")?.id)
        assertEquals("b", DeviceVoices.pick(voices, "vi", picked = "b")?.id)
        assertEquals("c", DeviceVoices.pick(voices, "vi", picked = "e")?.id)
        assertEquals(listOf("c", "b", "a", "d"), DeviceVoices.forLanguage(voices, "vi").map { it.id })
        assertNull(DeviceVoices.pick(voices, "fr"))
    }

    @Test
    fun `listen mode prefers the chosen PPM voice only once installed`() {
        val host = VoiceReplyConfig(engine = "host")
        assertEquals(ListenMode.HOST, listenMode(installed = true, settings = host, device = true))
        assertEquals(ListenMode.DEVICE, listenMode(installed = false, settings = host, device = true))
        assertEquals(ListenMode.DEVICE, listenMode(installed = true, settings = VoiceReplyConfig(), device = true))
        assertEquals(ListenMode.HOST, listenMode(installed = true, settings = null, device = false))
        assertNull(listenMode(installed = false, settings = null, device = false))
    }

    @Test
    fun `auto-listen reads once, after a spoken message unless every message counts`() {
        var now = 0L
        val autoplay = VoiceReplyAutoplay { now }
        val on = VoiceReplyConfig(enabled = true)
        autoplay.noteSent("s", voice = false)
        assertFalse(autoplay.deviceDue("s", on, ListenMode.DEVICE))
        autoplay.noteSent("s", voice = true)
        assertTrue(autoplay.deviceDue("s", on, ListenMode.DEVICE))
        assertFalse("spent", autoplay.deviceDue("s", on, ListenMode.DEVICE))
        autoplay.noteSent("s", voice = false)
        assertTrue(autoplay.deviceDue("s", on.copy(`when` = "always"), ListenMode.DEVICE))
        autoplay.noteSent("s", voice = true)
        now += VoiceReplyAutoplay.WINDOW_MS + 1
        assertFalse("too late", autoplay.deviceDue("s", on, ListenMode.DEVICE))
        autoplay.noteSent("s", voice = true)
        assertFalse("off", autoplay.deviceDue("s", VoiceReplyConfig(), ListenMode.DEVICE))
        autoplay.noteSent("s", voice = true)
        assertFalse("the host reads it", autoplay.deviceDue("s", on, ListenMode.HOST))
    }
}
