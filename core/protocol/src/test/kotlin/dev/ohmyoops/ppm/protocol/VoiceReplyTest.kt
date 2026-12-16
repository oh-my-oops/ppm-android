package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceReplyTest {
    @Test
    fun `the text hash is the server's cyrb53, whitespace ignored`() {
        // From `answerTextHash` in ppm-rs voice-reply-events.ts (ac3a32d5), run under bun.
        assertEquals("1d5c3927105594", VoiceReplyKeys.answerTextHash("Xin chào anh"))
        assertEquals("fb5c4d0a150a7", VoiceReplyKeys.answerTextHash("Hello world.\n\nSecond  line"))
        assertEquals("1a76ac7e2a11d1", VoiceReplyKeys.answerTextHash("Dạ, em đã xem xong rồi ạ."))
        assertEquals("bdcb81aee8d83", VoiceReplyKeys.answerTextHash(""))
        assertEquals("11f9f91ac18c8d", VoiceReplyKeys.answerTextHash("a b\tc"))
        assertEquals(VoiceReplyKeys.answerTextHash("Hello world.\n\nSecond  line"), VoiceReplyKeys.answerTextHash("Helloworld.Secondline"))
    }

    @Test
    fun `an answer's keys go most specific first, and a blank text has no text key`() {
        assertEquals(
            listOf("voice:uploads/a.webm", "turn:t1", "text:1d5c3927105594"),
            VoiceReplyKeys.of("Xin chào anh", turnId = "t1", voicePath = "uploads/a.webm"),
        )
        assertEquals(emptyList<String>(), VoiceReplyKeys.of("  "))
    }

    @Test
    fun `the settings row is normalized as the server does`() {
        val c = VoiceReplyConfig.from(WireJson.parse("""{"enabled":true,"when":"always","engine":"host","sid":3,"speed":1.27,"quality":"fast"}"""))
        assertEquals(VoiceReplyConfig(true, "always", "host", 3, 1.27, "fast"), c)
        val odd = VoiceReplyConfig.from(WireJson.parse("""{"when":"x","engine":"cloud","sid":42,"speed":9,"quality":"ultra"}"""))
        assertEquals(VoiceReplyConfig(null, "voice", "browser", 0, 1.3, "high"), odd)
        assertEquals(VoiceReplyConfig(), VoiceReplyConfig.from(null))
    }

    @Test
    fun `the status reads the license, the install job and the voices`() {
        val s = TtsStatus.from(
            WireJson.parse(
                """{"supported":true,"installed":false,"modelId":"supertonic-3","downloadBytes":412000000,
                "license":{"id":"openrail-m","name":"OpenRAIL-M","url":"https://x"},"licenseAccepted":null,
                "job":{"phase":"model","receivedBytes":10,"totalBytes":40,"done":false,"error":null},
                "missingTool":null,"voices":[{"sid":0,"name":"F1","gender":"female"},{"sid":1,"name":"M1","gender":"male"}],
                "restrictions":["Harm minors"],"ffmpeg":true,"settings":{"engine":"host","sid":1}}""",
            ),
        )!!
        assertTrue(s.supported)
        assertFalse(s.installed)
        assertEquals("OpenRAIL-M", s.licenseName)
        assertTrue(s.running)
        assertEquals(listOf(TtsVoice(0, "F1", "female"), TtsVoice(1, "M1", "male")), s.voices)
        assertEquals("host", s.settings.engine)
        assertEquals(1, s.settings.sid)
        assertNull(TtsStatus.from(WireJson.parse("[]")))
    }

    @Test
    fun `speak answers the stored reply or the stream, and ready names its session`() {
        val stored = SpeakAnswer.from(WireJson.parse("""{"entry":{"path":"voice-replies/a.ogg","durationSec":3.5,"lang":"vi","sid":0,"createdAt":"x"},"keys":["text:1"]}"""))
        assertEquals(VoiceReplyEntry("voice-replies/a.ogg", 3.5, "vi", 0), stored.entry)
        assertNull(stored.streamId)
        val streaming = SpeakAnswer.from(WireJson.parse("""{"streamId":"s1","keys":["text:1"]}"""))
        assertNull(streaming.entry)
        assertEquals("s1", streaming.streamId)
        val ready = VoiceReplyReady.from(WireJson.parse("""{"type":"voice-reply:ready","sessionId":"abc","keys":["text:1"],"path":"p.ogg","durationSec":2,"lang":"en","sid":1,"requested":true}"""))!!
        assertEquals("abc", ready.sessionId)
        assertTrue(ready.requested)
        assertEquals("p.ogg", ready.entry.path)
    }

    @Test
    fun `a patch carries only the fields set`() {
        assertEquals("""{"enabled":true,"speed":1.1}""", voiceReplyPatch(enabled = true, speed = 1.1).toString())
    }

    @Test
    fun `done carries the result kind Auto-listen checks`() {
        val done = ChatEvent.from(WireJson.parse("""{"type":"done","resultSubtype":"error_max_turns"}""")) as ChatEvent.Done
        assertEquals("error_max_turns", done.resultSubtype)
        assertNull((ChatEvent.from(WireJson.parse("""{"type":"done"}""")) as ChatEvent.Done).resultSubtype)
    }
}
