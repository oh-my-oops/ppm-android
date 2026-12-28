package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.SettingsToolResult
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The PPM Assistant's settings tool calls (`settings-tool-call.ts`): `mcp__ppm-assistant__settings_set`,
 * `ppm_assistant:settings_set`, … — what was asked, and what the tool answered. Everything comes
 * from an AI or a tool's output, so every field is checked.
 */

/** `SETTINGS_TOOLS`, in the order `tools/list` gives them. */
val SETTINGS_TOOLS = listOf("settings_get", "settings_set", "settings_history", "settings_undo", "settings_install", "settings_install_status", "settings_run")

/** `SettingsToolCall`. */
data class SettingsToolCall(
    val tool: String,
    /** settings_set: the keys asked for. */
    val keys: List<String>,
    /** settings_install(_status): component, `install` or `uninstall`, and option. */
    val installComponent: String?,
    val installAction: String?,
    val installOption: String?,
    /** settings_get: the area or keys read. */
    val target: String?,
    /** settings_run: the Settings action asked for. */
    val action: String? = null,
)

private fun JsonElement?.nonBlank(): String? = string?.takeIf { it.isNotBlank() }

/** `settingsToolCall`: the call an event is, or null for any other tool. */
fun settingsToolCall(toolName: String, input: JsonElement?): SettingsToolCall? {
    val name = ppmToolName(toolName) ?: return null
    if (name.server != PpmToolServer.ASSISTANT || name.tool !in SETTINGS_TOOLS) return null
    val args = ppmToolArgs(input)
    val keys = (args["changes"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.get("key").nonBlank() }
    val install = name.tool == "settings_install" || name.tool == "settings_install_status"
    val target = args["area"].nonBlank()
        ?: (args["keys"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }?.joinToString(", ")?.takeIf { it.isNotEmpty() }
    return SettingsToolCall(
        tool = name.tool,
        keys = keys,
        installComponent = if (install) args["component"].nonBlank() ?: "?" else null,
        installAction = if (install) (if (args["action"].string == "uninstall") "uninstall" else "install") else null,
        installOption = if (install) args["option"].nonBlank() else null,
        target = target,
        action = if (name.tool == "settings_run") args["action"].nonBlank() else null,
    )
}

/** `settingsToolResult`: the tool's JSON answer, or null for an error, a refusal or anything unexpected. */
fun settingsToolResult(output: String?): SettingsToolResult? {
    if (output == null) return null
    return SettingsToolResult.from(WireJson.parseOrNull(tabToolResultText(output)))
}

/** `settingsToolTitle`: the card's one line. */
fun settingsToolTitle(call: SettingsToolCall, result: SettingsToolResult?): String = when (call.tool) {
    "settings_get" -> call.target?.let { "Read settings: $it" } ?: "Read settings"
    "settings_history" -> "Read settings history"
    "settings_run" -> {
        val what = (call.action ?: "a Settings action").replace('_', ' ')
        if (result?.outcome == "done") "Ran $what" else "Run $what"
    }
    "settings_install_status" -> "Check install: ${call.installComponent.orEmpty()}"
    "settings_undo" -> if (result?.outcome == "undone") "Setting put back" else "Undo a settings change"
    "settings_install" -> {
        val what = call.installComponent.orEmpty().replace('_', ' ') + (call.installOption?.let { " ($it)" } ?: "")
        when (result?.outcome) {
            "installing" -> "Installing $what"
            "installed" -> "Installed $what"
            "uninstalled" -> "Removed $what"
            else -> if (call.installAction == "uninstall") "Remove $what" else "Install $what"
        }
    }
    else -> when (result?.outcome) {
        "changed" -> if (result.changes.size == 1) "Setting changed" else "${result.changes.size} settings changed"
        "unchanged" -> "Settings already set"
        "stale" -> "Settings not changed (they moved)"
        else -> if (call.keys.size == 1) "Change ${call.keys[0]}" else "Change ${call.keys.size} settings"
    }
}

private val NOT_DONE = mapOf(
    "declined" to "Not changed: declined on the card.",
    "no-answer" to "Not changed: the card was not answered.",
    "withdrawn" to "Not changed: the card was withdrawn.",
    "unavailable" to "Not changed: nobody could be asked.",
)

/**
 * `settingsToolMessage`: what the card says under a call that changed nothing — a person's
 * sentence for a declined or withdrawn card, else the tool's own words.
 */
fun settingsToolMessage(output: String, isError: Boolean, result: SettingsToolResult?): String? {
    if (result != null) return if (result.outcome in setOf("changed", "undone", "installed", "uninstalled")) null else result.note
    val text = tabToolResultText(output)
    WireJson.parseOrNull(text)?.let { data -> data["outcome"].string?.let { NOT_DONE[it] }?.let { return it } }
    return if (isError || text.isNotEmpty()) text else null
}

/** `approvalLabel`. */
fun settingsApprovalLabel(approval: String?): String? = when (approval) {
    "full" -> "Full mode, no card"
    "card" -> "Allowed on card"
    "user" -> "Your undo"
    else -> null
}
