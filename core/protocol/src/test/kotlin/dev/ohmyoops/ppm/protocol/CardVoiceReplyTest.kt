package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `card-voice-reply.test.ts`: what a spoken card reply carries, and the mic beside a card's field. */
class CardVoiceReplyTest {
    @Test
    fun `a spoken reply needs its receipt and some words`() {
        assertEquals(
            CardVoiceReply("Ship it", CardVoiceRoute("/u/voice-a.webm", 3.5, "r")),
            cardVoiceReply("Ship it", "/u/voice-a.webm", 3.5, "r"),
        )
        assertNull(cardVoiceReply("Ship it", "/u/voice-a.webm", 3.5, null))
        assertNull(cardVoiceReply("Ship it", "/u/voice-a.webm", 3.5, ""))
        assertNull(cardVoiceReply("  ", "/u/voice-a.webm", 3.5, "r"))
        assertEquals(CardVoiceRoute("/p", 2.0, "r"), HeldVoice("/p", 2.0, "r", shown = "words", raw = "werds").route())
    }

    @Test
    fun `the mic is hidden without voice, stops a recording, and is blocked by typed words or a draft`() {
        assertEquals(CardMicState.Hidden, cardMicState(enabled = false, typed = "", hasDraft = false, recording = false))
        assertEquals(CardMicState.Ready(CARD_MIC_LABEL), cardMicState(true, "", hasDraft = false, recording = false))
        assertEquals(CardMicState.Recording("Stop recording"), cardMicState(true, "x", hasDraft = true, recording = true))
        assertEquals(CardMicState.Blocked(CARD_MIC_DRAFT_REASON), cardMicState(true, "x", hasDraft = true, recording = false))
        assertEquals(CardMicState.Blocked(CARD_MIC_TYPED_REASON), cardMicState(true, " hi ", hasDraft = false, recording = false))
        assertEquals(CardMicState.Blocked(CARD_MIC_TYPED_REASON), cardMicState(true, " ", hasDraft = false, recording = false, hasImages = true))
        assertEquals(CardMicState.Ready(CARD_MIC_LABEL), cardMicState(true, "   ", hasDraft = false, recording = false))
    }

    @Test
    fun `an upload reads a recording's receipt, and none for any other file`() {
        assertEquals("rc", UploadedFile.from(WireJson.parse("""{"name":"voice-1.webm","path":"/u/voice-1.webm","type":"video/webm","size":3,"voiceReceipt":"rc"}"""))?.voiceReceipt)
        assertNull(UploadedFile.from(WireJson.parse("""{"name":"a.png","path":"/u/a.png","type":"image/png","size":3}"""))?.voiceReceipt)
    }
}
