package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** `tab-tabs-card.test.tsx`, `logs-search-card.test.tsx` and the `open_for_user` / `next_step` lines, case by case. */
class PpmToolSummariesTabsTest {
    private fun summary(name: String, input: String, output: String? = null, isError: Boolean = false) =
        ppmToolSummary(name, WireJson.parse(input), output, isError)

    private fun line(s: PpmToolSummary?) = listOfNotNull(s?.label, s?.detail).joinToString(" ")

    /** How an MCP text answer reaches the chat (`tool_result_output`). */
    private fun blocks(text: String) = WireJson.parse("""[{"type":"text","text":""}]""").toString().replace("\"text\":\"\"", "\"text\":" + kotlinx.serialization.json.JsonPrimitive(text))

    private val closed = """{"summary":"Closed 5 tabs, skipped 1.","results":[
        {"tabId":"a","outcome":"closed"},{"tabId":"b","outcome":"closed"},{"tabId":"c","outcome":"closed"},{"tabId":"d","outcome":"closed"},{"tabId":"e","outcome":"closed"},
        {"tabId":"f","outcome":"skipped","reason":"A command is running in this terminal."}]}"""
    private val listed = """{"summary":"3 tabs open on 2 devices.","devices":[
        {"device":"tab-1","label":"Chrome on Linux","layout":"desktop","tabs":[{"id":"a"},{"id":"b"}]},
        {"device":"tab-2","label":"Chrome on Android","layout":"phone","tabs":[{"id":"c"}]}]}"""
    private val logs = """{"matchedInWindow":3,"returned":3,"lines":[]}"""

    @Test fun `close_tabs and list_tabs read their answers under either name`() {
        assertEquals("Close tabs Closed 5 tabs, skipped 1", line(summary("mcp__ppm-tabs__close_tabs", """{"tabIds":["a","b","c","d","e","f"]}""", blocks(closed))))
        assertEquals(
            "Listed tabs 3 tabs on 2 devices",
            line(summary("ppm_tabs:list_tabs", """{"server":"ppm_tabs","tool":"list_tabs","arguments":{}}""", listed)),
        )
    }

    @Test fun `tab calls running, failed or odd fall back to the input, never undefined`() {
        assertEquals("Close tabs 3 tabs on tab-2", line(summary("mcp__ppm-tabs__close_tabs", """{"tabIds":["a","b","c"],"device":"tab-2"}""")))
        assertEquals(
            "Close tabs 1 tab",
            line(summary("ppm_tabs:close_tabs", """{"server":"ppm_tabs","tool":"close_tabs","arguments":{"tabIds":["a"]}}""", blocks("No PPM window has this chat open."), isError = true)),
        )
        assertEquals("List tabs", line(summary("mcp__ppm-tabs__list_tabs", "{}")))
        val odd = line(summary("mcp__ppm-tabs__list_tabs", """{"device":"tab-1"}""", "something odd"))
        assertEquals("Listed tabs on tab-1", odd)
        assertFalse(odd.contains("undefined") || odd.contains("null"))
    }

    @Test fun `ppm_logs_search reads what was searched and how many lines came back`() {
        assertEquals(
            "Searched logs “tick” · auto · warn and above · 3 lines",
            line(summary("mcp__ppm-tabs__ppm_logs_search", """{"pattern":"tick","source":"auto","level":"warn"}""", blocks(logs))),
        )
        assertEquals("Searched logs 3 lines", line(summary("ppm_tabs:ppm_logs_search", """{"server":"ppm_tabs","tool":"ppm_logs_search","arguments":{"source":"all"}}""", logs)))
        assertEquals("Search logs “" + "x".repeat(39) + "…”", line(summary("mcp__ppm-tabs__ppm_logs_search", """{"pattern":"""" + "x".repeat(80) + """"}""")))
        assertEquals("Search logs “(a+)+”", line(summary("mcp__ppm-tabs__ppm_logs_search", """{"pattern":"(a+)+","regex":true}""", blocks("not a safe regular expression"), isError = true)))
        assertEquals("Search logs", line(summary("mcp__ppm-tabs__ppm_logs_search", "{}")))
        assertEquals("Searched logs error and above", line(summary("mcp__ppm-tabs__ppm_logs_search", """{"level":"error"}""", "something odd")))
        assertEquals(PpmToolIcon.SEARCH, ppmToolIcon("mcp__ppm-tabs__ppm_logs_search"))
        assertEquals(PpmToolIcon.SEARCH, ppmToolIcon("ppm_tabs:ppm_logs_search"))
    }

    @Test fun `next_step reads the question and its replies, else the recap`() {
        assertEquals(
            "Next step Deploy now? · Yes · Later",
            line(summary("mcp__ppm-tabs__next_step", """{"ask":"Deploy now?","replies":["Yes","Later"," "]}""", blocks("ok"))),
        )
        assertEquals("Next step Tests pass; the build is ready.", line(summary("mcp__ppm-tabs__next_step", """{"recap":"Tests pass;\nthe build is ready."}""")))
        assertEquals("Next step", line(summary("ppm_tabs:next_step", """{"server":"ppm_tabs","tool":"next_step","arguments":{}}""")))
    }

    @Test fun `next_step refused for want of an answer says it was not shown`() {
        val refusal = "Not shown: your turn has no answer text after its last tool call. This is not a PPM error."
        val line = "Next step not shown, the answer comes first"
        assertEquals(line, line(summary("mcp__ppm-tabs__next_step", """{"ask":"Deploy now?","replies":["Yes"]}""", blocks(refusal), isError = true)))
        assertEquals(line, line(summary("ppm_tabs:next_step", """{"server":"ppm_tabs","tool":"next_step","arguments":{}}""", refusal)))
        assertEquals("Next step Deploy now? · Yes", line(summary("mcp__ppm-tabs__next_step", """{"ask":"Deploy now?","replies":["Yes"]}""", blocks("Tool is off. $refusal"), isError = true)))
    }

    @Test fun `open_for_user says what it opened and how, and links the chat`() {
        val chat = summary("mcp__ppm-sessions__open_for_user", """{"chat":"s-1"}""", blocks("""{"status":"opened","chat":"s-1","title":"Fix login"}"""))!!
        assertEquals("Opened chat for you “Fix login”", line(chat))
        assertEquals(PpmToolSessionLink("s-1"), chat.session)
        assertEquals("Opened file for you src/a.ts", line(summary("mcp__ppm-sessions__open_for_user", """{"file":"src/a.ts"}""", blocks("""{"status":"opened","file":"src/a.ts"}"""))))
        assertEquals("Sent link on Telegram “Fix login”", line(summary("mcp__ppm-sessions__open_for_user", """{"chat":"s-1"}""", blocks("""{"status":"link_sent","chat":"s-1","title":"Fix login"}"""))))
        assertEquals("No device to open on src/a.ts", line(summary("ppm_sessions:open_for_user", """{"server":"ppm_sessions","tool":"open_for_user","arguments":{"file":"src/a.ts"}}""", """{"status":"no-device"}""")))
        val refused = summary("mcp__ppm-sessions__open_for_user", """{"file":"../x"}""", blocks("""{"status":"refused","message":"Outside the project"}"""))!!
        assertEquals("Could not open file ../x · Outside the project", line(refused))
        assertEquals(null, refused.session)
        assertEquals("Open chat for you s-1", line(summary("mcp__ppm-sessions__open_for_user", """{"chat":"s-1"}""")))
    }

    @Test fun `a script schedule waiting in PPM says so`() {
        val s = summary(
            "mcp__ppm-sessions__session_schedule_propose_script",
            """{"name":"Nightly backup","script":"x"}""",
            blocks("""{"pending":true,"message":"Waiting in PPM"}"""),
        )!!
        assertEquals(PpmToolSummary("Proposed script schedule", "“Nightly backup”", "waiting in PPM"), s)
    }
}
