package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** `ppm-tool-summaries-browser.ts`: the line of each `browser_*` tool's card. */
class PpmToolSummariesBrowserTest {
    private fun blocks(text: String) = buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", text) }) }.toString()

    private fun summary(name: String, input: String, output: String? = null, isError: Boolean = false) =
        ppmToolSummary(name, WireJson.parse(input), output, isError)!!

    @Test
    fun `open names the address, running and done, under Claude's and Codex's names`() {
        assertEquals(PpmToolSummary("Open in browser", "https://example.com"), summary("mcp__ppm-tabs__browser_open", """{"url":"https://example.com"}"""))
        assertEquals(
            PpmToolSummary("Opened in browser", "https://example.com"),
            summary("ppm_tabs:browser_open", """{"server":"ppm_tabs","tool":"browser_open","arguments":{"url":"https://example.com"}}""", blocks("Opened.")),
        )
    }

    @Test
    fun `snapshot counts what the AI can act on and names the page`() {
        val text = "Page: Example Domain — https://example.com/\n- link \"More\" [ref=e1]\n- button \"Go\" [ref=e2]"
        assertEquals(PpmToolSummary("Read the page", "Example Domain", "2 elements"), summary("mcp__ppm-tabs__browser_snapshot", "{}", blocks(text)))
        assertEquals(PpmToolSummary("Read the page"), summary("mcp__ppm-tabs__browser_snapshot", "{}"))
    }

    @Test
    fun `typing, scrolling, waiting and the rest read their arguments`() {
        assertEquals(PpmToolSummary("Typed", "“hello world” ↵"), summary("mcp__ppm-tabs__browser_type", """{"ref":"e3","text":"hello   world","submit":true}""", blocks("ok")))
        assertEquals(PpmToolSummary("Scroll", "down 300 px"), summary("mcp__ppm-tabs__browser_scroll", """{"dy":300}"""))
        assertEquals(PpmToolSummary("Scroll", "up 120 px"), summary("mcp__ppm-tabs__browser_scroll", """{"dy":-120}"""))
        assertEquals(PpmToolSummary("Wait", "for “Done”"), summary("mcp__ppm-tabs__browser_wait", """{"text":"Done"}"""))
        assertEquals(PpmToolSummary("Click", "e12"), summary("mcp__ppm-tabs__browser_click", """{"ref":"e12"}""", blocks("x"), isError = true))
        assertEquals(PpmToolSummary("Pressed", "Enter"), summary("mcp__ppm-tabs__browser_press", """{"key":"Enter"}""", blocks("ok")))
        assertEquals(PpmToolSummary("Went back"), summary("mcp__ppm-tabs__browser_back", "{}", blocks("ok")))
        assertEquals(PpmToolSummary("Took a picture of the page"), summary("mcp__ppm-tabs__browser_screenshot", "{}", blocks("ok")))
    }

    @Test
    fun `odd input gives a line from what is there, never null text`() {
        assertEquals(PpmToolSummary("Open in browser"), summary("mcp__ppm-tabs__browser_open", """{"url":42}"""))
        assertEquals(PpmToolSummary("Scroll"), summary("mcp__ppm-tabs__browser_scroll", """{"dy":"lots"}"""))
        assertTrue(ppmToolHasOwnLine("browser_type"))
    }
}
