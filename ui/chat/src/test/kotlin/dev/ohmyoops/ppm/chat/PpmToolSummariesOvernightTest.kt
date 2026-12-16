package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Test

/** `overnight_propose`'s line (`ppm-tool-summaries-sessions.ts`). */
class PpmToolSummariesOvernightTest {
    private val tool = "mcp__ppm-sessions__overnight_propose"

    private fun summary(input: String, output: String? = null, isError: Boolean = false, name: String = tool) =
        ppmToolSummary(name, WireJson.parse(input), output, isError)

    private val items = """{"items":[{"title":"Fix login","why":"a"},{"title":"Docs","why":"b"},{"title":"Third"}]}"""

    @Test fun `counts the items and names the first two, running and done, under both names`() {
        assertEquals(PpmToolSummary("Plan tonight's Overnight", "3 items · Fix login, Docs"), summary(items))
        assertEquals(PpmToolSummary("Planned tonight's Overnight", "3 items · Fix login, Docs"), summary(items, """{"ok":true}"""))
        assertEquals("Planned tonight's Overnight", summary(items, "ok", name = "ppm_sessions:overnight_propose")?.label)
    }

    @Test fun `nothing tonight, a refusal with PPM's reason, and odd input`() {
        assertEquals("nothing tonight", summary("""{"items":[]}""", "ok")?.detail)
        assertEquals(
            PpmToolSummary("Overnight plan refused", "1 item · Fix login · Overnight is off for this project"),
            summary("""{"items":[{"title":"Fix login"}]}""", "Overnight is off for this project", isError = true),
        )
        assertEquals("nothing tonight", summary("""{"items":"x"}""")?.detail)
    }
}
