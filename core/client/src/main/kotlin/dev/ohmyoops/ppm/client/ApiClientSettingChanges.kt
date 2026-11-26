package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.SETTING_CHANGES_API
import dev.ohmyoops.ppm.protocol.SettingChangesList
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.long
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * Settings → PPM Assistant → Changes and the chat card's Undo (`assistant-settings-changes-client.ts`):
 * the settings the Assistant changed, Undo of one, and the switch that offers the tools at all.
 */

suspend fun ApiClient.settingChanges(): SettingChangesList = SettingChangesList.from(call("GET", SETTING_CHANGES_API))

/** The user's own Undo: no card. Fails with the server's reason when the value moved since. */
suspend fun ApiClient.undoSettingChange(id: Long) {
    call("POST", "$SETTING_CHANGES_API/$id/undo", body = JsonObject(emptyMap()))
}

/** "Let the Assistant change settings": answers the "PPM has new features" question too. */
suspend fun ApiClient.setAssistantSettingsTools(on: Boolean) {
    patchAssistantSettings(buildJsonObject { put("settings_tools", on) })
}

/** A background install's progress, as its Settings pane reads it (`settings-install-progress.tsx`). */
data class SettingsInstallProgress(
    val receivedBytes: Long,
    val totalBytes: Long,
    /** True when no job runs or it ended. */
    val idle: Boolean,
    val error: String?,
    val phase: String?,
    val installed: Boolean,
)

/** Whisper and the WebRTC relay only: the other installs finish inside the tool call. Null for any other. */
suspend fun ApiClient.settingsInstallProgress(component: String): SettingsInstallProgress? {
    val (path, jobKey, readyKey) = when (component) {
        "whisper" -> Triple("/api/speech/status", "install", "ready")
        "webrtc_relay" -> Triple("/api/remote-desktop/relay", "job", "installed")
        else -> return null
    }
    val status = call("GET", path)
    val job = status[jobKey] as? JsonObject
    return SettingsInstallProgress(
        receivedBytes = job["receivedBytes"].long ?: 0,
        totalBytes = job["totalBytes"].long ?: 0,
        idle = job == null || job["done"].bool == true,
        error = job["error"].string,
        phase = job["phase"].string,
        installed = status[readyKey].bool == true,
    )
}
