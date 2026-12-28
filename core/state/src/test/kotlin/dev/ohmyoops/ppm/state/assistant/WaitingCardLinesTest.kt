package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The lines the web draws under a card in its Waiting window: card-handed-to.ts, card-user-said-line.tsx, previous-card-section.tsx. */
class WaitingCardLinesTest {
    private fun card(payload: String, extra: String = "") = AssistantCard.from(
        WireJson.parse("""{"id":"a","kind":"done","title":"t","body":"","status":"open","createdAt":1,"updatedAt":1,"payload":$payload$extra}"""),
    )!!

    private fun handed(json: String) = handedToLabel(card("""{"handedTo":$json}""").payload.handedTo, "Jarvis")

    @Test
    fun `where a report went`() {
        assertEquals("Handed to web's manager", handed("""{"state":"handed","kind":"manager","project":"web"}"""))
        assertEquals("Handed to a manager", handed("""{"state":"handed","kind":"manager"}"""))
        assertEquals("Handed to Jarvis for web", handed("""{"state":"handed","kind":"assistant","project":"web"}"""))
        assertEquals("Handed to Jarvis", handed("""{"state":"handed","kind":"assistant"}"""))
        assertEquals("Not handed: no manager chat", handed("""{"state":"not_handed","reason":"no\n manager  chat"}"""))
        assertEquals("Not handed", handed("""{"state":"not_handed"}"""))
        assertNull(handed("""{"state":"waiting"}"""))
        assertNull(handedToLabel(card("{}").payload.handedTo, "Jarvis"))
    }

    @Test
    fun `cards held behind this one, only while it is open`() {
        assertEquals("1 more card about this matter waits behind this one.", heldBehindLine(card("{}", ",\"heldBehind\":1")))
        assertEquals("3 more cards about this matter wait behind this one.", heldBehindLine(card("{}", ",\"heldBehind\":3")))
        assertNull(heldBehindLine(card("{}")))
        assertNull(heldBehindLine(card("{}", ",\"heldBehind\":2").copy(status = "answered")))
    }

    @Test
    fun `the newest thing the user said, on one line`() {
        val said = card("""{"userSaid":[{"at":2,"text":"ship\n it"},{"at":1,"text":"wait"}]}""").payload.userSaid
        assertEquals("You said before: \u201Cship it\u201D +1", userSaidSummary(said))
        val long = card("""{"userSaid":[{"at":2,"text":"${"a".repeat(120)}"}]}""").payload.userSaid
        assertEquals("You said before: \u201C${"a".repeat(89)}\u2026\u201D", userSaidSummary(long))
        assertNull(userSaidSummary(emptyList()))
    }

    @Test
    fun `previous card is the one replied on, else the one replaced`() {
        val replied = card("""{"replyTo":{"cardId":"old","replyId":"r1","title":"Before"},"supersedes":[{"id":"s","title":"S"}]}""")
        assertEquals(PreviousLink("old", "Before", "r1"), previousLink(replied))
        assertEquals(PreviousLink("s", "S", null), previousLink(card("""{"supersedes":[{"id":"s","title":"S"}]}""")))
        assertNull(previousLink(card("{}")))
    }

    @Test
    fun `what was typed on the older card`() {
        val older = card(
            "{}",
            ""","replyRequests":[{"id":"r1","cardId":"a","state":"result","reply":" yes ","createdAt":5},{"id":"r2","cardId":"a","state":"result","reply":"no","createdAt":6},{"id":"r3","cardId":"a","state":"result","reply":"  ","createdAt":7}]""",
        )
        assertEquals(listOf("yes" to 5L), typedOnCard(older, "r1").map { it.text to it.at })
        assertEquals(listOf("yes", "no"), typedOnCard(older, null).map { it.text })
    }
}
