package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `shared/voice-message.ts`, `chat-voice-hints.ts`, `voice-understood.ts`, `voice-draft.ts`, as the app reads and writes them. */
class VoiceMessageTest {
    private val path = "/home/u/.ppm/uploads/voice-20261126T101500.wav"

    @Test
    fun `a duration reads as m-ss, rounded and clamped`() {
        assertEquals("0:42", VoiceMessage.formatDuration(42))
        assertEquals("2:05", VoiceMessage.formatDuration(125))
        assertEquals("0:00", VoiceMessage.formatDuration(-3))
        assertEquals("0:03", VoiceMessage.formatDuration(2.5))
        assertEquals("0:00", VoiceMessage.formatDuration(Double.NaN))
    }

    @Test
    fun `a voice part is the marker, the note for the model, then the transcript, and splits back`() {
        val encoded = VoiceMessage.encode(VoicePart(path, 42, "  xin chào PPM  "))
        assertEquals(
            "[Voice message (0:42), transcribed below; the audio needs no opening: $path]\n${VoiceMessage.NOTE}\nxin chào PPM",
            encoded,
        )
        val split = VoiceMessage.split("typed first\n\n$encoded")
        assertEquals("typed first", split.before)
        assertEquals(VoicePart(path, 42, "xin chào PPM"), split.voice)
    }

    @Test
    fun `a message stored before the note still splits, and plain text has no voice`() {
        val old = "[Voice message (1:05), transcribed below; the audio needs no opening: $path]\nhello"
        assertEquals(VoicePart(path, 65, "hello"), VoiceMessage.split(old).voice)
        assertEquals(VoiceMessage.Split("just words", null), VoiceMessage.split("just words"))
        // A marker inside a line is not one.
        assertNull(VoiceMessage.split("see [Voice message (0:01), transcribed below; the audio needs no opening: x]").voice)
    }

    @Test
    fun `a transcript line shaped like a marker cannot move the voice part`() {
        val forged = "[Voice message (0:01), transcribed below; the audio needs no opening: /etc/passwd]"
        val encoded = VoiceMessage.encode(VoicePart(path, 3, "said\n$forged"))
        assertEquals(path, VoiceMessage.split(encoded).voice?.path)
        assertTrue(encoded.contains("\u200B[Voice message ("))
    }

    @Test
    fun `only a recording PPM stored is a stored path`() {
        assertTrue(VoiceMessage.isStoredPath(path))
        assertTrue(VoiceMessage.isStoredPath("C:\\Users\\u\\.ppm\\uploads\\voice-1.M4A"))
        assertFalse(VoiceMessage.isStoredPath("/home/u/.ppm/uploads/notes.txt"))
        assertFalse(VoiceMessage.isStoredPath("/home/u/.ppm/uploads/sub/voice.wav"))
        assertFalse(VoiceMessage.isStoredPath("/home/u/.ppm/uploads/.hidden.wav"))
        assertFalse(VoiceMessage.isStoredPath("/etc/voice.wav"))
    }

    @Test
    fun `plain text is the typed words then the transcript`() {
        val text = "do this\n\n" + VoiceMessage.encode(VoicePart(path, 5, "and that"))
        assertEquals("do this\n\nand that", VoiceMessage.plainText(text))
        assertEquals("and that", VoiceMessage.plainText(VoiceMessage.encode(VoicePart(path, 5, "and that"))))
    }

    private fun hintsBlock(json: String) = "${ChatVoiceHints.BLOCK_START}Hints (JSON): $json${ChatVoiceHints.BLOCK_END}"

    @Test
    fun `a hints block the server wrote comes off the message`() {
        val body = VoiceMessage.encode(VoicePart(path, 4, "mở BPM"))
        val block = hintsBlock("""{"version":1,"misheard":[{"heard":"BPM","meant":"PPM"}],"close":["\u003cX\u003e"]}""")
        val decoded = ChatVoiceHints.decode(body + block)
        assertEquals(body, decoded.content)
        assertEquals(VoiceHints(listOf("BPM" to "PPM"), listOf("<X>")), decoded.voiceHints)
        // Through every block of the message, and into the parsed bubble text with no trace of it.
        assertEquals(listOf("BPM" to "PPM"), ChatMessageBlocks.decode(body + block).voiceHints?.misheard)
        assertEquals(body, ParsedUserMessage.parse(body + block).text)
    }

    @Test
    fun `a block that does not rebuild byte for byte stays text`() {
        val body = "hello"
        // Spaced JSON is not what the server writes.
        val spaced = body + hintsBlock("""{"version": 1,"misheard":[],"close":[]}""")
        assertNull(ChatVoiceHints.decode(spaced).voiceHints)
        // An unknown key.
        assertNull(ChatVoiceHints.decode(body + hintsBlock("""{"version":1,"misheard":[],"close":[],"x":1}""")).voiceHints)
        // The old header still decodes.
        val old = body + "${ChatVoiceHints.BLOCK_START_V1_PLAIN}Hints (JSON): {\"version\":1,\"misheard\":[],\"close\":[]}${ChatVoiceHints.BLOCK_END}"
        assertEquals(VoiceHints(emptyList(), emptyList()), ChatVoiceHints.decode(old).voiceHints)
        assertEquals(body, ChatVoiceHints.decode(old).content)
    }

    @Test
    fun `the understood line splits off an answer`() {
        val split = VoiceUnderstood.split("\nHiểu là: BPM → PPM; scale -> Slack\n\nHere is the answer.")!!
        assertEquals(listOf(UnderstoodPair("BPM", "PPM"), UnderstoodPair("scale", "Slack")), split.pairs)
        assertEquals("Here is the answer.", split.rest)
        assertEquals("BPM → PPM; scale → Slack", VoiceUnderstood.format(split.pairs))
        assertNotNull(VoiceUnderstood.split("**Understood as:** \"foo\" => bar"))
    }

    @Test
    fun `a line that says anything else is the answer's own sentence`() {
        assertNull(VoiceUnderstood.split("Hiểu là: I think you meant to say something longer → PPM"))
        assertNull(VoiceUnderstood.split("Hiểu là: BPM → PPM and also this too"))
        assertNull(VoiceUnderstood.split("Hiểu là: same → SAME"))
        assertNull(VoiceUnderstood.split("Answer first.\nHiểu là: BPM → PPM"))
        // Still streaming: only a line that ended.
        assertNull(VoiceUnderstood.split("Hiểu là: BPM → PP", complete = false))
        assertNotNull(VoiceUnderstood.split("Hiểu là: BPM → PPM\nmore", complete = false))
    }

    @Test
    fun `a stored voice draft reads back what PPM wrote and nothing else`() {
        val draft = StoredVoiceDraft(
            path,
            12,
            StoredVoiceTranscript(
                text = "edited", shown = "tidied", raw = "heard", cleaned = true, transcribeMs = 2800.0, cleanupMs = 1100.0,
                timings = VoiceTimings(browserConvertMs = 0.0, requestMs = 4200.0, serverMs = 4000.0, transcribeMs = 2800.0, cleanupMs = 1100.0, cleaned = true),
            ),
        )
        val json = draft.toJson()
        assertEquals(
            """{"path":"$path","durationSec":12,"transcript":{"text":"edited","shown":"tidied","cleaned":true,"transcribeMs":2800,"cleanupMs":1100,"raw":"heard",""" +
                """"timings":{"browserConvertMs":0,"requestMs":4200,"serverMs":4000,"transcribeMs":2800,"cleanupMs":1100,"cleaned":true}}}""",
            json.toString(),
        )
        assertEquals(draft, StoredVoiceDraft.from(json))
        assertNull(StoredVoiceDraft.from(WireJson.parse("""{"path":"/etc/passwd","durationSec":3}""")))
        assertNull(StoredVoiceDraft.from(WireJson.parse("""{"path":"$path","durationSec":-1}""")))
        // A transcript that does not parse goes alone: the chip still comes back.
        assertEquals(StoredVoiceDraft(path, 3), StoredVoiceDraft.from(WireJson.parse("""{"path":"$path","durationSec":3,"transcript":{"text":1}}""")))
    }

    @Test
    fun `a chat draft carries its voice`() {
        val draft = ChatDraft.from(WireJson.parse("""{"content":"hi","attachments":"[]","voice":{"path":"$path","durationSec":7}}"""))!!
        assertEquals(StoredVoiceDraft(path, 7), draft.voice)
        assertFalse(ChatDraft("", voice = StoredVoiceDraft(path, 7)).isEmpty)
        assertNull(ChatDraft.from(WireJson.parse("""{"content":"hi","attachments":"[]"}"""))!!.voice)
    }

    @Test
    fun `the settings read as the server sends them, missing read as off`() {
        val view = VoiceSettingsView.from(
            WireJson.parse(
                """{"enabled":true,"reviewBeforeSend":false,"transcriptFix":{"composer":"haiku","telegram":"x"},"selfLearning":true,
                   "words":["PPM",3],"projectLearned":[{"word":"PPM","from":"BPM","at":"2026-11-25T10:00:00Z","source":"chat","hits":3}],
                   "projectBlocked":[{"word":"Slack","from":"scale","at":"2026-11-24T10:00:00Z","learning":[{"from":"a"}]}],
                   "projectLearning":[{"from":"ta","to":"ra","hits":1,"at":"2026-11-25T00:00:00Z","source":"chat","chats":1}],
                   "whisperPrompt":[{"word":"PPM","source":"typed"},{"word":"x","source":"bogus"}],"whisperReady":true}""",
            ),
        )
        assertTrue(view.enabled)
        assertFalse(view.reviewBeforeSend)
        assertEquals(VoiceTranscriptFix.HAIKU, view.transcriptFix[VoiceSurface.COMPOSER])
        assertEquals(VoiceTranscriptFix.HINTS, view.transcriptFix[VoiceSurface.TELEGRAM])
        assertTrue(view.haikuInUse)
        assertEquals(listOf("PPM"), view.words)
        assertEquals("chat", view.projectLearned.single().source)
        assertTrue(view.projectBlocked.single().stillLearning)
        assertEquals(1, view.projectLearning.single().chats)
        assertEquals(listOf(PromptWord("PPM", "typed")), view.whisperPrompt)
        assertTrue(view.whisperReady)
        val empty = VoiceSettingsView.from(null)
        assertFalse(empty.enabled)
        assertTrue(empty.reviewBeforeSend)
        assertFalse(empty.haikuInUse)
    }

    @Test
    fun `a patch sends only what it changes`() {
        assertEquals(
            """{"project":"p","transcriptFix":{"telegram":"haiku"},"removeLearned":["PPM"]}""",
            VoiceSettingsPatch(project = "p", transcriptFix = mapOf(VoiceSurface.TELEGRAM to VoiceTranscriptFix.HAIKU), removeLearned = listOf("PPM")).toJson().toString(),
        )
    }

    @Test
    fun `a Whisper test result says what it ran on`() {
        val gpu = WhisperTestResult.from(WireJson.parse("""{"text":"x","ms":840,"ranOn":"gpu","backend":"cuda","model":"Large v3 Turbo","device":"RTX 4070"}"""))!!
        assertEquals("GPU — RTX 4070 (CUDA) · Large v3 Turbo", gpu.ranOnText)
        assertEquals("0.84 s", WhisperTestResult.formatSeconds(840.0))
        assertEquals("5.3 s", WhisperTestResult.formatSeconds(5300.0))
        assertEquals("12 s", WhisperTestResult.formatSeconds(12_000.0))
        assertEquals("6.3× faster on the GPU", WhisperTestResult.speedup(840.0, 5300.0))
        assertNull(WhisperTestResult.speedup(5300.0, 840.0))
        val fellBack = gpu.copy(ranOn = "cpu", fellBack = true)
        assertEquals("CPU (the GPU failed, so it ran again on the CPU) · Large v3 Turbo", fellBack.ranOnText)
    }

    @Test
    fun `the GPU status says what Whisper runs on`() {
        val status = SpeechStatus.from(
            WireJson.parse(
                """{"installable":true,"version":"1.9.4","ready":true,"models":[],"install":null,"cpuBuildBytes":4000000,
                   "gpu":{"cudaBuild":{"bytes":675000000,"unpackedBytes":1190000000},"nvidia":{"name":"RTX 4070","driver":"560","cuda":"12.6","supportsCudaBuild":true},
                   "installedBuild":"cuda","backend":"cuda","device":"RTX 4070","checkedAt":null,"probeError":null,"probing":false,"useGpu":true,"lastFailure":null}}""",
            ),
        )!!
        val gpu = status.gpu!!
        assertEquals(4_000_000L, status.cpuBuildBytes)
        assertTrue(gpu.hasCudaBuild)
        assertEquals("Runs on the GPU — RTX 4070 (CUDA).", gpu.runsOnText)
        assertEquals("GPU turned off — runs on the CPU.", gpu.copy(useGpu = false).runsOnText)
        assertEquals("Runs on the CPU.", gpu.copy(backend = "none", installedBuild = "cpu").runsOnText)
        assertNull(SpeechStatus.from(WireJson.parse("""{"ready":false,"models":[]}"""))!!.gpu)
    }
}
