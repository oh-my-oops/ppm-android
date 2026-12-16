package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.protocol.CardFollowUp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A card's rounds of reply and answer (`card-followup-thread.tsx`, the fold's preview): the latest round is the one shown. */
class AnsweredCardRoundsTest {
    private fun round(text: String = "", reply: String? = null, state: String? = null, newCards: List<Pair<String, String>> = emptyList(), truncated: Boolean = false) =
        CardFollowUp(text, truncated, 0, newCards, reply = reply, state = state)

    @Test fun `the latest round is previewed, not the first`() {
        val rounds = listOf(round("First answer", "first"), round("**Second** answer", "second"))
        assertEquals(AnsweredCardPreview("second", "Second answer"), answeredCardPreview(rounds.first(), rounds))
        assertTrue(latestRoundAnswered(rounds))
    }

    @Test fun `a waiting round shows its reply and says the manager is still to answer`() {
        val rounds = listOf(round("Done", "go"), round(reply = "and **this**?", state = "waiting"))
        assertEquals(AnsweredCardPreview("and this?", "", waiting = true), answeredCardPreview(null, rounds))
        assertFalse(latestRoundAnswered(rounds))
        // A waiting round with no words (an image only) has nothing to preview.
        assertNull(answeredCardPreview(null, listOf(round(state = "waiting"))))
    }

    @Test fun `a stopped or unanswered round keeps only the reply folded`() {
        for (state in listOf("stopped", "unanswered")) {
            val rounds = listOf(round("ignored text", "please", state = state))
            assertEquals(AnsweredCardPreview("please", ""), answeredCardPreview(null, rounds))
            assertFalse(latestRoundAnswered(rounds))
        }
        assertNull(answeredCardPreview(null, listOf(round(state = "stopped"))))
    }

    @Test fun `a new card is the answer, and a cut answer says so`() {
        assertEquals(
            AnsweredCardPreview("ok", "New card: “Deploy now?” and 2 more"),
            answeredCardPreview(null, listOf(round(reply = "ok", newCards = listOf("c1" to "Deploy now?", "c2" to "b", "c3" to "c")))),
        )
        assertEquals(AnsweredCardPreview("", "Half of it…"), answeredCardPreview(null, listOf(round("Half of it.", truncated = true))))
        // An older server keeps one follow-up: it is the round.
        assertEquals(AnsweredCardPreview("", "Old"), answeredCardPreview(round("Old")))
        assertFalse(latestRoundAnswered(emptyList()))
        assertEquals(160, CARD_REPLY_PREVIEW_CHARS)
        assertEquals("Waiting for the manager's answer", FOLLOWUP_WAITING_LINE)
    }
}
