package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `next-step.ts` / `next-message-suggestion.ts` wire readers, and their settings routes. */
class NextStepWireTest {
    private fun json(text: String) = WireJson.parse(text)

    @Test
    fun `a box needs an id, a one-line ask and a reply, and is cut to the web's limits`() {
        val box = NextStepBox.from(
            json("""{"id":"n1","turnId":"t1","recap":"  Did it. ","ask":"Ship it?","replies":["Yes","No","Later","Never"," "],"source":"fallback"}"""),
        )!!
        assertEquals(NextStepBox("n1", "t1", "Did it.", "Ship it?", listOf("Yes", "No", "Later"), "fallback"), box)
        assertEquals("tool", NextStepBox.from(json("""{"id":"n","ask":"a","replies":["r"],"source":"robot"}"""))!!.source)
        assertNull(NextStepBox.from(json("""{"ask":"a","replies":["r"]}""")))
        assertNull(NextStepBox.from(json("""{"id":"n","ask":"two\nlines","replies":["r"]}""")))
        assertNull(NextStepBox.from(json("""{"id":"n","ask":"${"a".repeat(101)}","replies":["r"]}""")))
        assertNull(NextStepBox.from(json("""{"id":"n","ask":"a","replies":["${"r".repeat(25)}"]}""")))
        assertNull(NextStepBox.from(json("""{"id":"n","ask":"a","replies":[]}""")))
        assertEquals(300, NextStepBox.from(json("""{"id":"n","ask":"a","replies":["r"],"recap":"${"x".repeat(400)}"}"""))!!.recap.length)
    }

    @Test
    fun `a suggestion is trimmed, and whitespace alone is none`() {
        assertEquals(ChatSuggestion("s1", "t1", "Run the tests"), ChatSuggestion.from(json("""{"id":"s1","turnId":"t1","text":"  Run the tests \n"}""")))
        assertEquals(ChatSuggestion("s1", null, "x"), ChatSuggestion.from(json("""{"id":"s1","turnId":"","text":"x"}""")))
        assertNull(ChatSuggestion.from(json("""{"id":"s1","text":"   "}""")))
        assertNull(ChatSuggestion.from(json("""{"text":"x"}""")))
    }

    @Test
    fun `the four frames and the greeting's offers are read`() {
        assertEquals(
            ChatFrame.NextMessageSuggestion(ChatSuggestion("s", "t", "go")),
            ChatFrame.from(json("""{"type":"next_message_suggestion","id":"s","turnId":"t","text":"go"}""")),
        )
        assertEquals(ChatFrame.NextMessageSuggestionCleared("s"), ChatFrame.from(json("""{"type":"next_message_suggestion_cleared","id":"s"}""")))
        assertEquals(
            ChatFrame.NextStep(NextStepBox("n", null, "", "Ok?", listOf("Yes"))),
            ChatFrame.from(json("""{"type":"next_step","id":"n","ask":"Ok?","replies":["Yes"]}""")),
        )
        assertEquals(ChatFrame.NextStepCleared("n"), ChatFrame.from(json("""{"type":"next_step_cleared","id":"n"}""")))

        val greeting = ChatFrame.from(
            json("""{"type":"session_state","sessionId":"s","phase":"idle","suggestion":{"id":"g","text":"hi"},"nextStep":null}"""),
        ) as ChatFrame.SessionState
        assertEquals(Reported.Value(ChatSuggestion("g", null, "hi")), greeting.state.suggestion)
        assertEquals(Reported.Value<NextStepBox?>(null), greeting.state.nextStep)
        val silent = ChatFrame.from(json("""{"type":"session_state","sessionId":"s","phase":"idle"}""")) as ChatFrame.SessionState
        assertTrue(silent.state.suggestion is Reported.NotReported)
        assertTrue(silent.state.nextStep is Reported.NotReported)
    }

    @Test
    fun `feedback goes out as the web writes it`() {
        assertEquals(
            """{"type":"suggestion_feedback","id":"s1","action":"used"}""",
            ChatClientMessage.SuggestionFeedback("s1", "used").json.toString(),
        )
    }

    @Test
    fun `suggestion settings read their settings object, clamp the cap and default the rest`() {
        val s = SuggestionSettings.from(
            json("""{"settings":{"enabled":true,"provider":"codex","model":" ","claude_native":true,"daily_budget_usd":50,"telegram":false},"spentTodayUsd":0.12}"""),
        )!!
        assertEquals(SuggestionSettings(true, "codex", SuggestionSettings.DEFAULT_MODEL, true, 20.0, false, 0.12), s)
        val d = SuggestionSettings.from(json("""{"settings":{}}"""))!!
        assertEquals(SuggestionSettings(false, "claude", SuggestionSettings.DEFAULT_MODEL, false, 0.5, true, 0.0), d)
        assertNull(SuggestionSettings.from(json("""{"enabled":true}""")))
    }

    @Test
    fun `next-step settings need all three fields`() {
        assertEquals(
            NextStepSettings(true, false, 1.5, 0.3),
            NextStepSettings.from(json("""{"tool":true,"fallback":false,"daily_budget_usd":1.5,"spentTodayUsd":0.3}""")),
        )
        assertNull(NextStepSettings.from(json("""{"tool":true,"fallback":false}""")))
    }
}
