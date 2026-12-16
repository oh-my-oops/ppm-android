package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.ChatSuggestion
import dev.ohmyoops.ppm.protocol.NextStepBox
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `next-message-suggestion.test.ts` / `next-step.test.ts`: what is shown, what is stale, what is sent. */
class NextOffersTest {
    private val box = NextStepBox("n1", "turn-0001", "Done.", "Ship?", listOf("Yes", "No"))
    private val sug = ChatSuggestion("s1", "turn-0001", "Run the tests")

    @Test
    fun `an offer after a turn followed by a newer one is stale, an unknown turn is kept`() {
        var seen = emptyList<String>()
        seen = NextOffers.rememberTurnId(seen, "a")
        seen = NextOffers.rememberTurnId(seen, "b")
        assertTrue(NextOffers.isStale("a", seen))
        assertFalse(NextOffers.isStale("b", seen))
        assertFalse(NextOffers.isStale("other", seen))
        assertFalse(NextOffers.isStale(null, seen))
        // Seen again, it is the newest.
        assertFalse(NextOffers.isStale("a", NextOffers.rememberTurnId(seen, "a")))
        val many = (1..30).fold(emptyList<String>()) { acc, i -> NextOffers.rememberTurnId(acc, "t$i") }
        assertEquals(NextOffers.SEEN_TURN_IDS_KEPT, many.size)
        assertEquals("t30", many.last())
    }

    @Test
    fun `the box shows only while idle and nothing holds the composer`() {
        assertEquals(box, NextOffers.nextStepToShow(box, idle = true, disabled = false))
        assertNull(NextOffers.nextStepToShow(box, idle = false, disabled = false))
        assertNull(NextOffers.nextStepToShow(box, idle = true, disabled = true))
        assertNull(NextOffers.nextStepToShow(null, idle = true, disabled = false))
    }

    @Test
    fun `Ctrl+Enter on an empty composer presses the first reply, nothing else does`() {
        assertTrue(NextOffers.pressesFirstReply(enter = true, ctrlOrMeta = true, shift = false, alt = false, composerText = "  "))
        assertFalse(NextOffers.pressesFirstReply(enter = true, ctrlOrMeta = true, shift = false, alt = false, composerText = "draft"))
        assertFalse(NextOffers.pressesFirstReply(enter = true, ctrlOrMeta = false, shift = false, alt = false, composerText = ""))
        assertFalse(NextOffers.pressesFirstReply(enter = true, ctrlOrMeta = true, shift = true, alt = false, composerText = ""))
        assertFalse(NextOffers.pressesFirstReply(enter = true, ctrlOrMeta = true, shift = false, alt = true, composerText = ""))
        assertFalse(NextOffers.pressesFirstReply(enter = false, ctrlOrMeta = true, shift = false, alt = false, composerText = ""))
    }

    @Test
    fun `a suggestion needs an idle chat, an empty box, no next-step box and not hidden`() {
        fun show(hidden: String? = null, idle: Boolean = true, empty: Boolean = true, disabled: Boolean = false, boxShown: Boolean = false) =
            NextOffers.suggestionToShow(sug, hidden, idle, empty, disabled, boxShown)
        assertEquals(sug, show())
        assertNull(show(hidden = "s1"))
        assertEquals(sug, show(hidden = "other"))
        assertNull(show(idle = false))
        assertNull(show(empty = false))
        assertNull(show(disabled = true))
        assertNull(show(boxShown = true))
    }

    @Test
    fun `each feedback goes once, and nothing after used`() {
        val d = NextOffers.feedbackToSend(null, "s1", "dismissed")
        assertEquals(NextOffers.FeedbackSent("s1", dismissed = true), d)
        assertNull(NextOffers.feedbackToSend(d, "s1", "dismissed"))
        val u = NextOffers.feedbackToSend(d, "s1", "used")
        assertEquals(NextOffers.FeedbackSent("s1", used = true, dismissed = true), u)
        assertNull(NextOffers.feedbackToSend(u, "s1", "dismissed"))
        assertNull(NextOffers.feedbackToSend(u, "s1", "used"))
        // Another suggestion starts its own record.
        assertEquals(NextOffers.FeedbackSent("s2", used = true), NextOffers.feedbackToSend(u, "s2", "used"))
        assertNull(NextOffers.feedbackToSend(null, "s1", "clicked"))
    }

    @Test
    fun `the transcript keeps the offers of the last turn and drops them when a new one starts or one is sent`() {
        val chat = ChatTranscript()
        chat.handle(frame("""{"type":"turn_started","turnId":"turn-0001"}"""))
        chat.handle(frame("""{"type":"phase_changed","phase":"idle"}"""))
        chat.handle(frame("""{"type":"next_step","id":"n1","turnId":"turn-0001","ask":"Ship?","replies":["Yes"]}"""))
        chat.handle(frame("""{"type":"next_message_suggestion","id":"s1","turnId":"turn-0001","text":"go"}"""))
        assertNotNull(chat.nextStep)
        assertEquals("go", chat.suggestion?.text)

        // Clearing another id leaves them; their own id takes them back.
        chat.handle(frame("""{"type":"next_step_cleared","id":"other"}"""))
        assertNotNull(chat.nextStep)
        chat.handle(frame("""{"type":"next_step_cleared","id":"n1"}"""))
        assertNull(chat.nextStep)
        chat.handle(frame("""{"type":"next_message_suggestion_cleared","id":"s1"}"""))
        assertNull(chat.suggestion)

        chat.handle(frame("""{"type":"next_step","id":"n2","turnId":"turn-0001","ask":"Ship?","replies":["Yes"]}"""))
        chat.handle(frame("""{"type":"turn_started","turnId":"turn-0002"}"""))
        assertNull(chat.nextStep)
        // A late offer for the older turn is out of date.
        chat.handle(frame("""{"type":"phase_changed","phase":"idle"}"""))
        chat.handle(frame("""{"type":"next_step","id":"n3","turnId":"turn-0001","ask":"Ship?","replies":["Yes"]}"""))
        chat.handle(frame("""{"type":"next_message_suggestion","id":"s3","turnId":"turn-0001","text":"go"}"""))
        assertNull(chat.nextStep)
        assertNull(chat.suggestion)

        chat.handle(frame("""{"type":"next_step","id":"n4","turnId":"turn-0002","ask":"Ship?","replies":["Yes"]}"""))
        chat.handle(frame("""{"type":"next_message_suggestion","id":"s4","turnId":"turn-0002","text":"go"}"""))
        assertNotNull(chat.nextStep)
        chat.send("Yes")
        assertNull(chat.nextStep)
        assertNull(chat.suggestion)
    }

    @Test
    fun `the greeting brings the offers back while idle and takes them while running`() {
        val chat = ChatTranscript()
        chat.handle(frame("""{"type":"session_state","sessionId":"s","phase":"idle","suggestion":{"id":"g","text":"hi"},"nextStep":{"id":"n","ask":"Ok?","replies":["Yes"]}}"""))
        assertEquals("hi", chat.suggestion?.text)
        assertEquals("n", chat.nextStep?.id)
        chat.handle(frame("""{"type":"session_state","sessionId":"s","phase":"thinking"}"""))
        assertNull(chat.suggestion)
        assertNull(chat.nextStep)
    }
}
