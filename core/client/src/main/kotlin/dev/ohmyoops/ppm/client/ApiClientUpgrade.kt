package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.UpdateChannel
import dev.ohmyoops.ppm.protocol.UpdateChannelChange
import dev.ohmyoops.ppm.protocol.UpgradeResult
import dev.ohmyoops.ppm.protocol.UpgradeStatus
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * `GET /api/upgrade`. [refresh] has the server ask the registry instead of answering from its
 * cache, as the web does when the version popover opens; the minute's poll does not.
 */
suspend fun ApiClient.upgradeStatus(refresh: Boolean = false): UpgradeStatus {
    val json = call("GET", "/api/upgrade", if (refresh) listOf("refresh" to "1") else emptyList())
    return UpgradeStatus.from(json) ?: throw PpmError.BadResponse(ApiClient.NOT_PPM)
}

/** `POST /api/upgrade/apply`: installs the newest version, then has the supervisor restart into it. */
suspend fun ApiClient.applyUpgrade(): UpgradeResult =
    UpgradeResult.from(call("POST", "/api/upgrade/apply")) ?: throw PpmError.BadResponse(ApiClient.NOT_PPM)

/**
 * `PUT /api/upgrade/channel` `{ channel }`: this server machine's update channel. The server asks the
 * registry afresh and answers what the new channel offers. A server older than channels answers 404,
 * which throws like any failure.
 */
suspend fun ApiClient.setUpdateChannel(channel: UpdateChannel): UpdateChannelChange =
    UpdateChannelChange.from(call("PUT", "/api/upgrade/channel", body = buildJsonObject { put("channel", channel.wire) }))
        ?: throw PpmError.BadResponse(ApiClient.NOT_PPM)
