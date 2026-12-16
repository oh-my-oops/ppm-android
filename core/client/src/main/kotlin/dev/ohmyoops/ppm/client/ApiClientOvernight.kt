package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.OvernightNight
import dev.ohmyoops.ppm.protocol.OvernightSettings
import dev.ohmyoops.ppm.protocol.OvernightSettingsResponse
import dev.ohmyoops.ppm.protocol.array
import kotlinx.serialization.json.JsonObject

// Overnight mode (ppm/162, ppm-rs only, `overnight-client.ts`): the `/api/overnight` calls.

private fun settingsPath(project: String) = "/api/overnight/projects/" + ApiClient.escape(project) + "/settings"

suspend fun ApiClient.overnightSettings(project: String): OvernightSettingsResponse =
    OvernightSettingsResponse.from(call("GET", settingsPath(project)))

/**
 * Saves [settings]. [confirm] is the project's name as typed in the confirm dialog: the server needs
 * it for No limits and for switching a dangerous category off, and then raises a card the user must
 * press Allow on instead of saving (the answer's `pendingCardId`).
 */
suspend fun ApiClient.saveOvernightSettings(project: String, settings: OvernightSettings, confirm: String? = null): OvernightSettingsResponse =
    OvernightSettingsResponse.from(call("PUT", settingsPath(project), body = settings.toJson(confirm)))

suspend fun ApiClient.overnightNights(project: String): List<OvernightNight> =
    call("GET", "/api/overnight/nights", query = listOf("project" to project)).array.orEmpty().mapNotNull(OvernightNight::from)

suspend fun ApiClient.stopOvernightNight(id: String) {
    call("POST", "/api/overnight/nights/" + ApiClient.escape(id) + "/stop", body = JsonObject(emptyMap()))
}

suspend fun ApiClient.dismissOvernightWaiting(eventId: Long) {
    call("POST", "/api/overnight/waiting/$eventId/dismiss", body = JsonObject(emptyMap()))
}
