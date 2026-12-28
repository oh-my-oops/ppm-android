package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Test

class PpmToolSummariesPapersTest {
    private fun summary(tool: String, args: String, output: String?, isError: Boolean = false) =
        ppmToolSummary("mcp__ppm-assistant__$tool", WireJson.parseOrNull(args), output, isError)!!

    @Test
    fun `a proposal names what is asked for, then what was signed`() {
        val args = """{"call":{"action":"claude_limit_reset","accountId":"a-1"}}"""
        val asked = summary("paper_propose", args, null)
        assertEquals("Ask to sign a paper", asked.label)
        assertEquals("Claude limit reset · account a-1", asked.detail)
        val signed = summary("paper_propose", args, """{"paper":"P-7","allows":"one reset"}""")
        assertEquals("Paper signed", signed.label)
        assertEquals("P-7 · one reset", signed.detail)
    }

    @Test
    fun `a presented paper says how many uses are left, none included`() {
        val used = summary("paper_use", """{"paper":"P-7"}""", """{"paper":"P-7","allows":"one reset","usesLeft":0}""")
        assertEquals("Paper presented", used.label)
        assertEquals("P-7 · one reset", used.detail)
        assertEquals("0 uses left", used.badge)
        val refused = summary("paper_use", """{"paper":"P-7"}""", "Refused: expired", isError = true)
        assertEquals("Present a paper", refused.label)
        assertEquals("P-7", refused.detail)
        assertEquals(null, refused.badge)
    }

    @Test
    fun `the book counts its papers and a revoke names the paper`() {
        val book = summary("paper_list", """{"all":true}""", """{"papers":[{},{}]}""")
        assertEquals("Read the paper book", book.label)
        assertEquals("all papers", book.detail)
        assertEquals("2 papers", book.badge)
        val revoked = summary("paper_revoke", """{"paper":"P-7"}""", """{"paper":"P-7"}""")
        assertEquals("Paper revoked", revoked.label)
        assertEquals("P-7", revoked.detail)
    }
}
