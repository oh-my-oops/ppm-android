package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `chat-mode-ui.test.ts` → "session_set_mode's card", case by case. */
class PpmToolSummariesSetModeTest {
    private val tool = "mcp__ppm-sessions__session_set_mode"

    private fun summary(input: String, output: String? = null, isError: Boolean = false, name: String = tool) =
        ppmToolSummary(name, WireJson.parse(input), output, isError)

    @Test
    fun `names the chat and both modes, says the user allowed a raise, and opens the chat`() {
        val answer = """{"ok":true,"session_id":"s-1","provider":"claude","title":"Fix the build","project":"app","from":"plan","to":"bypassPermissions","changed":true,"approved_by_user":true,"takes_effect":"next_turn","message":"…"}"""
        assertEquals(
            PpmToolSummary("Changed chat mode", "Fix the build · Plan → Bypass · you allowed it", badge = "next turn", session = PpmToolSessionLink("s-1", "claude")),
            summary("""{"session_id":"s-1","mode":"bypassPermissions"}""", answer),
        )
        assertEquals(PpmToolIcon.MODE, ppmToolIcon(tool))
        assertEquals(PpmToolIcon.MODE, ppmToolIcon("ppm_sessions:session_set_mode"))
    }

    @Test
    fun `says when Bypass was already allowed for the project`() {
        val answer = """{"ok":true,"session_id":"s-2","title":"Docs","from":"default","to":"bypassPermissions","changed":true,"approved_by_user":false,"bypass_allowed_for_project":true}"""
        assertEquals("Docs · Ask → Bypass · Bypass allowed for this project", summary("""{"session_id":"s-2","mode":"bypassPermissions"}""", answer)?.detail)
    }

    @Test
    fun `reads the request while it runs, a refusal, an unchanged chat and odd output`() {
        assertEquals(PpmToolSummary("Change chat mode", "→ Plan", session = PpmToolSessionLink("s-1")), summary("""{"session_id":"s-1","mode":"plan"}"""))
        val denied = """{"ok":false,"session_id":"s-1","provider":"codex","title":"Fix","from":"default","to":"bypassPermissions","refused":"not_allowed","message":"no"}"""
        val refused = summary("""{"session_id":"s-1","mode":"bypassPermissions"}""", denied, isError = true)!!
        assertEquals("Change chat mode", refused.label)
        assertEquals("Fix · Ask → Bypass · not changed", refused.detail)
        val same = """{"ok":true,"session_id":"s-1","title":"Fix","from":"plan","to":"plan","changed":false}"""
        val unchanged = summary("""{"session_id":"s-1","mode":"plan"}""", same)!!
        assertEquals("Chat mode unchanged", unchanged.label)
        assertEquals("Fix · already Plan", unchanged.detail)
        val plain = summary("""{"session_id":"s-1","mode":"acceptEdits"}""", "Only PPM Assistant and a project's manager chat…", isError = true)!!
        assertEquals("Change chat mode", plain.label)
        assertEquals("→ Smart", plain.detail)
    }

    @Test
    fun `Codex's wrapped arguments, and odd answers never print null`() {
        val wrapped = summary("""{"server":"ppm_sessions","tool":"session_set_mode","arguments":{"session_id":"s-9","mode":"default"}}""", name = "ppm_sessions:session_set_mode")
        assertEquals(PpmToolSummary("Change chat mode", "→ Ask", session = PpmToolSessionLink("s-9")), wrapped)
        for (odd in listOf("", "plain", "[1]", """{"from":4,"to":null,"changed":"no"}""")) {
            val s = summary("""{"mode":7}""", odd)!!
            assertTrue(s.label.isNotBlank())
            assertFalse(s.toString(), listOfNotNull(s.label, s.detail, s.badge).any { it.contains("null") || it.contains("undefined") })
        }
    }
}
