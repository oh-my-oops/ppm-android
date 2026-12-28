package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `settings-tool-call.test.ts`: the PPM Assistant's settings tool calls under Claude's and Codex's names. */
class SettingsToolCallTest {
    private fun json(text: String) = WireJson.parse(text)

    private fun blocks(text: String) = buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", text) }) }.toString()

    @Test
    fun `a settings call is read under either name, and nothing else is one`() {
        val claude = settingsToolCall("mcp__ppm-assistant__settings_set", json("""{"changes":[{"key":"voice.cleanup_enabled","value":true},{"key":3},{"key":"theme"}]}"""))
        assertEquals(listOf("voice.cleanup_enabled", "theme"), claude?.keys)
        val codex = settingsToolCall(
            "ppm_assistant:settings_install",
            json("""{"server":"ppm_assistant","tool":"settings_install","arguments":{"component":"language_server","action":"uninstall","option":"clangd"}}"""),
        )
        assertEquals("language_server", codex?.installComponent)
        assertEquals("uninstall", codex?.installAction)
        assertEquals("clangd", codex?.installOption)
        assertEquals("voice, theme", settingsToolCall("mcp__ppm-assistant__settings_get", json("""{"keys":["voice","theme",4]}"""))?.target)
        assertNull(settingsToolCall("mcp__ppm-sessions__settings_set", json("{}")))
        assertNull(settingsToolCall("mcp__ppm-assistant__chats_attention", json("{}")))
        assertNull(settingsToolCall("Bash", json("{}")))
    }

    @Test
    fun `a settings action is named before and after it ran`() {
        val run = settingsToolCall("mcp__ppm-assistant__settings_run", json("""{"action":"restart_server"}"""))!!
        assertEquals("Run restart server", settingsToolTitle(run, null))
        assertEquals("Ran restart server", settingsToolTitle(run, settingsToolResult("""{"outcome":"done","changes":[]}""")))
    }

    @Test
    fun `titles follow the answer`() {
        val set = settingsToolCall("mcp__ppm-assistant__settings_set", json("""{"changes":[{"key":"theme"}]}"""))!!
        assertEquals("Change theme", settingsToolTitle(set, null))
        val changed = settingsToolResult(blocks("""{"outcome":"changed","approval":"full","changes":[{"changeId":1,"key":"theme","label":"Theme","before":"Dark","after":"Light"},{"changeId":2,"key":"t","label":"T"}]}"""))
        assertEquals("2 settings changed", settingsToolTitle(set, changed))
        assertEquals("Settings not changed (they moved)", settingsToolTitle(set, settingsToolResult("""{"outcome":"stale","changes":[]}""")))
        val install = settingsToolCall("mcp__ppm-assistant__settings_install", json("""{"component":"webrtc_relay"}"""))!!
        assertEquals("Install webrtc relay", settingsToolTitle(install, null))
        assertEquals("Installing webrtc relay", settingsToolTitle(install, settingsToolResult("""{"outcome":"installing","changes":[],"install":{"component":"webrtc_relay"}}""")))
        assertEquals("Read settings", settingsToolTitle(settingsToolCall("mcp__ppm-assistant__settings_get", json("{}"))!!, null))
        assertEquals("Setting put back", settingsToolTitle(settingsToolCall("mcp__ppm-assistant__settings_undo", json("{}"))!!, settingsToolResult("""{"outcome":"undone","changes":[]}""")))
    }

    @Test
    fun `a call that changed nothing says why in a person's words`() {
        assertEquals("Not changed: declined on the card.", settingsToolMessage(blocks("""{"outcome":"declined"}"""), isError = true, result = null))
        assertEquals("Not changed: the card was withdrawn.", settingsToolMessage("""{"outcome":"withdrawn"}""", isError = true, result = null))
        assertEquals("Unknown setting: foo", settingsToolMessage("Unknown setting: foo", isError = true, result = null))
        val unchanged = settingsToolResult("""{"outcome":"unchanged","changes":[],"note":"Already Light."}""")
        assertEquals("Already Light.", settingsToolMessage("""{"outcome":"unchanged"}""", isError = false, result = unchanged))
        assertNull(settingsToolMessage("{}", isError = false, result = settingsToolResult("""{"outcome":"changed","changes":[]}""")))
        assertEquals("Full mode, no card", settingsApprovalLabel("full"))
        assertNull(settingsApprovalLabel("other"))
    }
}
