package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The card fields web 380987834, 8648958bf and f7e2cea78 added, read field by field; an older server's card still reads. */
class AssistantCardFieldsTest {
    @Test
    fun `a mirror card's queue, wait, design, sign-in, remember offer and Telegram state`() {
        val card = AssistantCard.from(
            WireJson.parse(
                """{"id":"a","kind":"approval","title":"t","body":"","status":"open","createdAt":1,"updatedAt":1,"outbound":"held",
                |"payload":{"queued":true,"waitingSince":5,"scheduledTurn":true,"design":{"slug":"landing"},"mcpServer":"slack",
                |"remember":{"label":"Run `git status`","suggest":true},
                |"questions":[{"id":"q","question":"Password?","options":[],"allowsFreeText":true,"secret":true}]}}""".trimMargin(),
            ),
        )!!
        val p = card.payload
        assertTrue(p.queued)
        assertEquals(5L, p.waitingSince)
        assertTrue(p.scheduledTurn)
        assertEquals("landing", p.designSlug)
        assertEquals("slack", p.mcpServer)
        assertEquals(CardRememberOffer("Run `git status`", true), p.remember)
        assertTrue(p.questions.single().secret)
        assertEquals("held", card.outbound)
    }

    @Test
    fun `a withdrawn card, what a card replaces and its closed task`() {
        val withdrawn = AssistantCard.from(
            WireJson.parse(
                """{"id":"w","kind":"done","title":"t","body":"","status":"dismissed","createdAt":1,"updatedAt":1,
                |"answer":{"by":"manager","channel":"chat","at":3,"withdrawn":{"sessionId":"m","reason":"stale","supersededBy":{"id":"n","title":"New"}}}}""".trimMargin(),
            ),
        )!!
        assertEquals(CardWithdrawal("m", "stale", "n", "New"), withdrawn.withdrawal)
        // Withdrawn only while it stays dismissed: a restored card waits again.
        assertNull(withdrawn.copy(status = "open").withdrawal)

        val replacing = AssistantCard.from(
            WireJson.parse(
                """{"id":"n","kind":"needs_decision","title":"t","body":"","status":"open","createdAt":1,"updatedAt":1,
                |"payload":{"supersedes":[{"id":"w","title":"Old"}],"aboutTask":{"taskId":"t1","ref":"web/7"},"taskClosed":{"closedAs":null,"at":9}}}""".trimMargin(),
            ),
        )!!
        assertEquals(listOf(CardRef("w", "Old")), replacing.payload.supersedes)
        assertEquals(CardAboutTask("t1", "web/7", null), replacing.payload.aboutTask)
        assertEquals(CardTaskClosed(null, 9), replacing.payload.taskClosed)

        val old = AssistantCard.from(WireJson.parse("""{"id":"o","kind":"approval","status":"open"}"""))!!
        assertFalse(old.payload.queued)
        assertNull(old.payload.remember)
        assertNull(old.outbound)
        assertNull(old.withdrawal)
    }
}
