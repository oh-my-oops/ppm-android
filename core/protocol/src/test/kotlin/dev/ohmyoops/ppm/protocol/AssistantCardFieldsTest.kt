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

    @Test
    fun `what the Waiting screen reads off an open card`() {
        val card = AssistantCard.from(
            WireJson.parse(
                """{"id":"c","kind":"needs_decision","title":"t","body":"","status":"open","createdAt":1,"updatedAt":1,
                |"priority":{"urgency":"today","importance":"must"},"heldBehind":2,"resurfacedAt":40,
                |"snoozedUntil":90,"snoozedAt":50,"snoozeBy":"assistant","snoozeChannel":"telegram",
                |"payload":{"userSaid":[{"at":7,"text":"ship it"}]},
                |"replyRequests":[{"id":"r1","cardId":"c","state":"result","reply":"why?","result":"because","outcome":"ok","resultCard":"c2",
                |"createdAt":3,"updatedAt":4,"unread":true,"managerReminded":true,"userNotified":true}]}""".trimMargin(),
            ),
        )!!
        assertEquals(CardPriority("today", "must"), card.priority)
        assertEquals(2, card.heldBehind)
        assertEquals(40L, card.resurfacedAt)
        assertEquals(CardSnooze(90, 50, "assistant", "telegram"), card.snooze)
        assertEquals(listOf(CardUserSaid(7, "ship it")), card.payload.userSaid)
        assertEquals(
            listOf(CardReplyRequest("r1", "c", "result", "why?", "because", "ok", "c2", 3, 4, unread = true, managerReminded = true, userNotified = true)),
            card.replyRequests,
        )

        val plain = AssistantCard.from(WireJson.parse("""{"id":"o","kind":"done","status":"open"}"""))!!
        assertNull(plain.priority)
        assertEquals(0, plain.heldBehind)
        assertNull(plain.resurfacedAt)
        assertNull(plain.snooze)
        assertEquals(emptyList<CardUserSaid>(), plain.payload.userSaid)
        assertEquals(emptyList<CardReplyRequest>(), plain.replyRequests)
    }

    @Test
    fun `the reply a card answers and where a report went`() {
        fun payload(json: String) = AssistantCard.from(
            WireJson.parse("""{"id":"a","kind":"done","title":"t","body":"","status":"open","createdAt":1,"updatedAt":1,"payload":$json}"""),
        )!!.payload
        val p = payload("""{"replyTo":{"cardId":"old","replyId":"r1","title":"Before"},"handedTo":{"state":"not_handed","reason":"no manager","project":"web","kind":"manager"}}""")
        assertEquals(CardReplyTo("old", "r1", "Before"), p.replyTo)
        assertEquals(CardHandedTo("not_handed", "no manager", "web", "manager"), p.handedTo)
        val odd = payload("""{"replyTo":{"replyId":"r1"},"handedTo":"later"}""")
        assertNull(odd.replyTo)
        assertNull(odd.handedTo)
    }
}
