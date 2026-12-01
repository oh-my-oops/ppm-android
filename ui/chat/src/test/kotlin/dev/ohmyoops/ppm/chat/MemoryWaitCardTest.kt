package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Test

/** `memory-wait-card.test.ts`: the card of the `memory_wait` session tool. */
class MemoryWaitCardTest {
    private val claude = "mcp__ppm-sessions__memory_wait"

    private fun blocks(text: String) = buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", text) }) }.toString()

    private fun summary(name: String, input: String, output: String? = null, isError: Boolean = false) =
        ppmToolSummary(name, WireJson.parse(input), output, isError)

    @Test
    fun `says what the chat waits for and what is free now`() {
        val answer = """{"status":"waiting","free_gb":12,"free_now_gb":10.4,"wake_by":"2026-12-01T09:00:00.000Z","message":"…"}"""
        assertEquals(PpmToolSummary("Waiting for memory", "wake at 12 GB free · 10.4 GB now"), summary(claude, """{"free_gb":12}""", blocks(answer)))
    }

    @Test
    fun `reads the other answers - free already, cancelled, nothing to cancel`() {
        assertEquals(
            PpmToolSummary("Memory already free", "14.2 GB free · asked 12 GB"),
            summary(claude, """{"free_gb":12}""", blocks("""{"status":"free_now","free_now_gb":14.2,"message":"…"}""")),
        )
        assertEquals("Memory wait cancelled", summary(claude, """{"free_gb":0}""", blocks("""{"status":"cancelled"}"""))?.label)
        assertEquals("No memory wait to cancel", summary(claude, """{"free_gb":0}""", blocks("""{"status":"not_waiting"}"""))?.label)
        // A cancel that has not answered yet names no amount.
        assertEquals(PpmToolSummary("Wait for memory"), summary(claude, """{"free_gb":0}"""))
        // Rounded to tenths, as the web prints them.
        assertEquals(
            PpmToolSummary("Waiting for memory", "wake at 12.5 GB free · 9.9 GB now"),
            summary(claude, """{"free_gb":12.5}""", blocks("""{"status":"waiting","free_now_gb":9.94}""")),
        )
    }

    @Test
    fun `falls back to the asked amount while running, on an error and on odd output, under Codex's name too`() {
        assertEquals(PpmToolSummary("Wait for memory", "12 GB free"), summary(claude, """{"free_gb":12}"""))
        assertEquals(
            PpmToolSummary("Wait for memory", "12 GB free"),
            summary(claude, """{"free_gb":12}""", blocks("`hours` must be more than 0"), isError = true),
        )
        assertEquals("Waited for memory", summary(claude, """{"free_gb":12}""", blocks("not json"))?.label)
        assertEquals(
            PpmToolSummary("Wait for memory", "16 GB free"),
            summary("ppm_sessions:memory_wait", """{"server":"ppm_sessions","tool":"memory_wait","arguments":{"free_gb":16}}"""),
        )
        // An amount that is not a number is left out, never "null GB".
        assertEquals(PpmToolSummary("Wait for memory"), summary(claude, """{"free_gb":"lots"}"""))
    }
}
