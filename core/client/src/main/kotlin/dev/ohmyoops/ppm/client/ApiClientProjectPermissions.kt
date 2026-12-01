package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.ApprovalStrictness
import dev.ohmyoops.ppm.protocol.PROJECT_BYPASS_APPROVAL_KEY
import dev.ohmyoops.ppm.protocol.PROJECT_DEFAULT_MODE_KEY
import dev.ohmyoops.ppm.protocol.PROJECT_PROD_HOSTS_KEY
import dev.ohmyoops.ppm.protocol.PROJECT_PROD_KEYWORDS_KEY
import dev.ohmyoops.ppm.protocol.PROJECT_STRICTNESS_KEY
import dev.ohmyoops.ppm.protocol.ProjectPermissions
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * Project menu → Permissions (`project-chat-mode-dialog.tsx`): the mode a project's new chats start
 * in, the Bypass approval a mode card recorded, and Smart's strictness and production words and hosts
 * there, all keys of `PATCH /api/projects/:name/settings`. The approval can only be revoked here; the
 * server records it when the user allows a mode card. "Always-ask limits also in Bypass" is
 * Settings → Approvals' second switch.
 */

private fun settingsPath(project: String) = "/api/projects/${ApiClient.escape(project)}/settings"

/** `GET /api/projects/:name/settings`, read for its permission keys. */
suspend fun ApiClient.projectPermissions(project: String): ProjectPermissions = ProjectPermissions.from(call("GET", settingsPath(project)))

/** Saves the dialog: [mode] null goes back to the provider's default. */
suspend fun ApiClient.saveProjectPermissions(
    project: String,
    mode: String?,
    strictness: ApprovalStrictness,
    keywords: List<String>,
    hosts: List<String>,
) {
    call("PATCH", settingsPath(project), body = buildJsonObject {
        put(PROJECT_DEFAULT_MODE_KEY, mode?.let(::JsonPrimitive) ?: JsonNull)
        put(PROJECT_STRICTNESS_KEY, strictness.wire)
        put(PROJECT_PROD_KEYWORDS_KEY, JsonArray(keywords.map(::JsonPrimitive)))
        put(PROJECT_PROD_HOSTS_KEY, JsonArray(hosts.map(::JsonPrimitive)))
    })
}

/** Revokes the project's Bypass approval: moving a chat there to Bypass asks again. */
suspend fun ApiClient.revokeProjectBypass(project: String) {
    call("PATCH", settingsPath(project), body = buildJsonObject { put(PROJECT_BYPASS_APPROVAL_KEY, JsonNull) })
}

/** `PUT /api/approval-rules/hard-limits-in-bypass`: whether the always-ask limits also ask in Bypass. */
suspend fun ApiClient.setHardLimitsInBypass(enabled: Boolean) {
    call("PUT", "/api/approval-rules/hard-limits-in-bypass", body = buildJsonObject { put("enabled", enabled) })
}
