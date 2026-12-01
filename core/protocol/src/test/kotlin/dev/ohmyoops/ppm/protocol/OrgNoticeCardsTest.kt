package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The org notice cards web 082671257 and a71637851/97775736e added: a "Team changed" note's
 * `payload.teamChange`, and a held rules change read whole (`/cards/:id/rules-change`).
 */
class OrgNoticeCardsTest {
    @Test
    fun `a team note carries the agent and each field before and after`() {
        val card = AssistantCard.from(
            WireJson.parse(
                """{"id":"n","kind":"rules_note","title":"QL PPM created the agent \"Reviewer\"","body":"Done without asking you.","createdAt":1,"updatedAt":1,
                |"payload":{"teamChange":{"project":"ppm","agentSessionId":"s9","agentTitle":"Reviewer","providerId":null,
                |"facts":[{"label":"Title","from":null,"to":"Reviewer"},{"label":"Reports to","from":"QL PPM","to":"PPM Assistant"},{"to":"no label"}]},
                |"added":["- Review every PR"]}}""".trimMargin(),
            ),
        )!!
        val team = card.payload.teamChange!!
        assertEquals("ppm", team.project)
        assertEquals("s9", team.agentSessionId)
        assertNull(team.providerId)
        assertEquals(listOf(CardTeamFact("Title", null, "Reviewer"), CardTeamFact("Reports to", "QL PPM", "PPM Assistant")), team.facts)
        assertEquals(listOf("- Review every PR"), card.payload.added)
    }

    @Test
    fun `a rules note without a team change, or with a broken one, has none`() {
        val plain = AssistantCard.from(WireJson.parse("""{"id":"n","kind":"rules_note","title":"t","payload":{"added":["- a"]}}"""))!!
        assertNull(plain.payload.teamChange)
        val broken = AssistantCard.from(WireJson.parse("""{"id":"n","kind":"rules_note","title":"t","payload":{"teamChange":{"project":"ppm"}}}"""))!!
        assertNull(broken.payload.teamChange)
    }

    @Test
    fun `a held change read whole keeps its lines in file order`() {
        val loaded = LoadedRulesChange.from(
            WireJson.parse(
                """{"card":{"id":"c","kind":"rules_change","title":"t","payload":{"rulesHash":"h"}},
                |"change":{"waiting":true,"changes":[{"op":"remove","line":"- a"},{"op":"add","line":"- b"}],"proposed":null,"hiddenCharacters":true,"baseChanged":false}}""".trimMargin(),
            ),
        )!!
        assertEquals("c", loaded.card.id)
        assertEquals(listOf(RulesLine(false, "- a"), RulesLine(true, "- b")), loaded.change.changes)
        assertTrue(loaded.change.hiddenCharacters)
        assertTrue(loaded.change.showable)
    }

    @Test
    fun `a change no longer waiting, moved under its base or emptied is not shown for Approve`() {
        fun review(json: String) = RulesChangeReview.from(WireJson.parse(json))!!
        assertFalse(review("""{"waiting":false,"changes":null,"proposed":null}""").showable)
        val moved = review("""{"waiting":true,"changes":null,"proposed":null,"baseChanged":true}""")
        assertTrue(moved.baseChanged)
        assertFalse(moved.showable)
        assertFalse(review("""{"waiting":true,"changes":null,"proposed":null}""").showable)
        // An older server without `baseChanged`: read as false.
        val whole = review("""{"waiting":true,"changes":null,"proposed":"- x\n- y","hiddenCharacters":false}""")
        assertFalse(whole.baseChanged)
        assertTrue(whole.showable)
        assertNull(RulesChangeReview.from(WireJson.parse("[]")))
    }

    @Test
    fun `only a card id of the server's shape is read out of a rules-change address`() {
        val id = "0f8fad5b-d9cb-469f-a165-70867728950e"
        assertEquals(id, rulesChangeCardIdFromLocation("/rules-change/$id"))
        assertEquals(id, rulesChangeCardIdFromLocation("/rules-change/$id/"))
        assertNull(rulesChangeCardIdFromLocation("/rules-change/../settings"))
        assertNull(rulesChangeCardIdFromLocation("/card-file/$id"))
    }
}
