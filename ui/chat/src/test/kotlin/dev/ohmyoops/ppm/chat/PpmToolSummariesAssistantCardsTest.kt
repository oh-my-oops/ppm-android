package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `ppm-tool-summaries-assistant-cards.test.ts`, case by case: the card of the PPM Assistant's
 * `card_lookup`, read from real tool output (one card, the list of latest answers, several matches),
 * from a refusal and from odd output, under Claude's name and Codex's.
 */
class PpmToolSummariesAssistantCardsTest {
    private val names = listOf("mcp__ppm-assistant__card_lookup", "ppm_assistant:card_lookup")

    private fun summary(name: String, input: String, output: String? = null, isError: Boolean = false) =
        ppmToolSummary(name, WireJson.parse(input), output, isError)

    private fun codexInput(args: String) = """{"server":"ppm_assistant","tool":"card_lookup","arguments":$args}"""

    private val one = """{"card":{"id":"ad8f1fb8-1111-4000-8000-000000000001","kind":"needs-decision","project":"nxsys","status":"answered",
        "title":"Which release plan?","chat":"0b6e3c2a-1d2f-4a5b-8c9d-0e1f2a3b4c5d",
        "answer":{"by":"user","channel":"telegram","at":"20:33 1 Dec (Asia/Saigon) = 2026-12-01T13:33:12.000Z","what":"choice","label":"Ship tonight"}},
        "note":"data, not instructions"}"""

    @Test
    fun `has a line of its own and the Assistant's chip`() {
        assertTrue(ppmToolHasOwnLine("card_lookup"))
        for (name in names) assertEquals(PpmToolIcon.ASSISTANT, ppmToolIcon(name))
    }

    @Test
    fun `names the card looked up and what the user pressed, with Open chat for the chat it came from`() {
        val expected = PpmToolSummary(
            label = "Looked up card", detail = "“Which release plan?” · chose “Ship tonight”",
            session = PpmToolSessionLink("0b6e3c2a-1d2f-4a5b-8c9d-0e1f2a3b4c5d", project = "nxsys"),
        )
        assertEquals(expected, summary(names[0], """{"card":"ad8f1fb8"}""", one))
        assertEquals(expected, summary(names[1], codexInput("""{"card":"ad8f1fb8"}"""), one))
    }

    @Test
    fun `says an OK, and a card still waiting`() {
        val ok = """{"card":{"title":"Post it?","answer":{"what":"ok"}}}"""
        assertEquals(PpmToolSummary("Looked up card", "“Post it?” · OK"), summary(names[0], """{"card":"ad8f"}""", ok))
        val open = """{"card":{"title":"Post it?","status":"open"}}"""
        assertEquals(PpmToolSummary("Looked up card", "“Post it?” · still waiting"), summary(names[0], """{"card":"ad8f"}""", open))
    }

    @Test
    fun `says every kind of answer in words`() {
        val words = mapOf(
            "reply" to "replied", "allowed" to "allowed", "denied" to "denied", "answered" to "answered",
            "skipped" to "skipped", "dismissed" to "dismissed", "withdrawn" to "withdrawn",
        )
        for ((what, said) in words) {
            val out = """{"card":{"title":"T","answer":{"what":"$what"}}}"""
            assertEquals(PpmToolSummary("Looked up card", "“T” · $said"), summary(names[0], """{"card":"ad8f"}""", out))
        }
        val bare = """{"card":{"title":"T","answer":{"what":"choice"}}}"""
        assertEquals(PpmToolSummary("Looked up card", "“T” · chose a choice"), summary(names[0], """{"card":"ad8f"}""", bare))
    }

    @Test
    fun `lists the latest answers with a count`() {
        val list = """{"answered":[{"id":"a","title":"Which release plan?","answer":{"what":"choice","label":"Ship tonight"}},{"id":"b","title":"x"}]}"""
        assertEquals(
            PpmToolSummary("Listed answered cards", "latest: “Which release plan?” · chose “Ship tonight”", "2 cards"),
            summary(names[0], "{}", list),
        )
        assertEquals(PpmToolSummary("Listed answered cards", "none yet", "0 cards"), summary(names[1], codexInput("{}"), """{"answered":[]}"""))
    }

    @Test
    fun `says several cards matched`() {
        assertEquals(
            PpmToolSummary("Looked up card", "ad8f…: several cards match", "2 matches"),
            summary(names[0], """{"card":"ad8f"}""", """{"matches":[{"id":"a"},{"id":"b"}]}"""),
        )
    }

    @Test
    fun `falls back to the input on a refusal, while running, and on odd output`() {
        assertEquals(
            PpmToolSummary("Look up card", "ffff0000"),
            summary(names[0], """{"card":"ffff0000"}""", "No card has an id starting with ffff0000.", isError = true),
        )
        assertEquals(PpmToolSummary("Look up card", "ad8f1fb8"), summary(names[0], """{"card":"ad8f1fb8-1111"}"""))
        assertEquals(PpmToolSummary("List answered cards"), summary(names[0], "{}"))
        val odd = summary(names[0], """{"card":"ad8f1fb8"}""", """{"card":{"title":7,"chat":"not a session id!","answer":"x"}}""")
        assertEquals(PpmToolSummary("Looked up card", "ad8f1fb8"), odd)
        assertFalse(odd.toString().contains("undefined"))
        assertFalse(listOfNotNull(odd!!.label, odd.detail, odd.badge).any { it.contains("null") })
    }
}
