package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.ChatDraft
import dev.ohmyoops.ppm.protocol.StoredVoiceDraft
import dev.ohmyoops.ppm.protocol.VoiceSettingsPatch
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** The voice-message half of `/api/speech` (routes/speech-voice-message.ts) and Settings' Try it, as the app calls them. */
class VoiceMessageApiTest {
    private fun <T> withServer(vararg responses: MockResponse, block: suspend (MockWebServer, ApiClient) -> T): T = runBlocking {
        val server = MockWebServer()
        responses.forEach(server::enqueue)
        server.start()
        try {
            block(server, ApiClient(server.url("/"), "t"))
        } finally {
            server.close()
        }
    }

    private fun ok(data: String) = MockResponse.Builder().body("""{"ok":true,"data":$data}""").build()

    @Test
    fun `settings are read for a project and a change answers with the whole state`() = withServer(
        ok("""{"enabled":true,"reviewBeforeSend":true,"whisperReady":false}"""),
        ok("""{"enabled":true,"reviewBeforeSend":false,"whisperReady":true}"""),
    ) { server, api ->
        val view = api.voiceSettings("my app")
        assertTrue(view.enabled)
        assertFalse(view.whisperReady)
        assertEquals("GET /api/speech/voice-settings?project=my%20app", server.takeRequest().let { "${it.method} ${it.target}" })
        val next = api.putVoiceSettings(VoiceSettingsPatch(project = "my app", reviewBeforeSend = false))
        assertFalse(next.reviewBeforeSend)
        val put = server.takeRequest()
        assertEquals("PUT /api/speech/voice-settings", "${put.method} ${put.target}")
        assertEquals("""{"project":"my app","reviewBeforeSend":false}""", put.body?.utf8())
    }

    @Test
    fun `a recording goes as multipart with the context, and the transcript comes back`() = withServer(
        ok("""{"raw":"mở bê pê em","text":"mở PPM","cleaned":true,"transcribeMs":2800,"cleanupMs":1100,"reviewBeforeSend":true,"cleanupSkipped":false,"receiveMs":12,"serverMs":3950}"""),
    ) { server, api ->
        val transcript = api.voiceMessage(byteArrayOf(82, 73, 70, 70), "web", sessionId = "s-1", providerId = "claude", typed = "and")
        assertEquals("mở PPM", transcript.text)
        assertEquals("mở bê pê em", transcript.raw)
        assertTrue(transcript.cleaned)
        assertEquals(3950.0, transcript.serverMs)
        val post = server.takeRequest()
        assertEquals("POST /api/speech/voice-message", "${post.method} ${post.target}")
        assertTrue(post.headers["Content-Type"]!!.startsWith("multipart/form-data"))
        val body = post.body!!.utf8()
        assertTrue(body.contains("name=\"audio\"; filename=\"voice.wav\""))
        assertTrue(body.contains("Content-Type: audio/wav"))
        for ((name, value) in listOf("project" to "web", "sessionId" to "s-1", "providerId" to "claude", "typed" to "and", "lang" to "vi")) {
            assertTrue("$name missing", body.contains("name=\"$name\"\r\nContent-Length: ${value.toByteArray().size}\r\n\r\n$value") || body.contains("name=\"$name\"\r\n\r\n$value"))
        }
    }

    @Test
    fun `a refusal keeps the server's code`() = withServer(
        MockResponse.Builder().code(409).body("""{"ok":false,"error":"Whisper is not installed on this host","code":"whisper_missing"}""").build(),
    ) { _, api ->
        try {
            api.voiceMessage(byteArrayOf(1), "web")
            fail("409 must throw")
        } catch (error: PpmError.Server) {
            assertEquals("whisper_missing", error.code)
            assertEquals(409, error.status)
        }
    }

    @Test
    fun `learning from an edit names the project and both texts`() = withServer(
        ok("""{"learned":[{"word":"PPM","from":"BPM","at":"2026-11-26T00:00:00Z"}]}"""),
    ) { server, api ->
        assertEquals(listOf("PPM"), api.voiceLearn("web", "mở BPM", "mở PPM").map { it.word })
        val post = server.takeRequest()
        assertEquals("POST /api/speech/voice-learn", "${post.method} ${post.target}")
        assertEquals("""{"project":"web","before":"mở BPM","after":"mở PPM"}""", post.body?.utf8())
    }

    @Test
    fun `Try it posts the WAV with its language and device`() = withServer(
        ok("""{"text":"And so my fellow Americans","ms":840,"ranOn":"gpu","backend":"cuda","model":"Large v3 Turbo","device":"RTX 4070"}"""),
        ok("""{"text":"And so","ms":5300,"ranOn":"cpu","model":"Large v3 Turbo","device":null}"""),
    ) { server, api ->
        assertEquals("gpu", api.whisperTest(byteArrayOf(1, 2), "en", cpu = false).ranOn)
        val first = server.takeRequest()
        assertEquals("POST /api/speech/test?lang=en&device=default", "${first.method} ${first.target}")
        assertEquals("audio/wav", first.headers["Content-Type"])
        assertEquals(5300.0, api.whisperTest(byteArrayOf(1, 2), "en", cpu = true).ms, 0.0)
        assertEquals("/api/speech/test?lang=en&device=cpu", server.takeRequest().target)
    }

    @Test
    fun `the GPU switch, its check and an install with a build`() = withServer(
        ok("""{"ready":true,"models":[],"gpu":{"backend":"cuda","useGpu":false,"probing":false}}"""),
        ok("""{"ready":true,"models":[],"gpu":{"backend":null,"useGpu":true,"probing":true}}"""),
        ok("""{"modelId":"m","phase":"binary","receivedBytes":0,"totalBytes":0,"done":false,"error":null}"""),
    ) { server, api ->
        assertEquals(false, api.setWhisperGpu(false)?.gpu?.useGpu)
        assertEquals("""{"useGpu":false}""", server.takeRequest().body?.utf8())
        assertEquals(true, api.checkWhisperGpu()?.gpu?.probing)
        assertEquals("/api/speech/gpu/check", server.takeRequest().target)
        api.installSpeech("m", "cuda")
        assertEquals("""{"model":"m","build":"cuda"}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun `a draft carries its voice`() = withServer(ok("""{"saved":true}""")) { server, api ->
        val path = "/home/u/.ppm/uploads/voice-1.wav"
        api.saveDraft("web", "s-1", ChatDraft("hi", voice = StoredVoiceDraft(path, 4)))
        assertEquals(
            """{"content":"hi","attachments":"[]","voice":{"path":"$path","durationSec":4}}""",
            server.takeRequest().body?.utf8(),
        )
    }
}
