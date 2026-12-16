package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * `list_tabs` and `close_tabs` (ppm-rs only, `tab-tabs-protocol.ts`): the AI reads the PPM tabs open
 * on each device showing its chat, and closes some of them. The request comes down the chat's socket
 * to every device showing the chat (`tabs_request`), and each answers for its own tabs with
 * `tabs_result` on the same socket. Neither is buffered for replay.
 */
data class TabsRequest(
    val requestId: String,
    /** `list` or `close`. */
    val op: String,
    val tabIds: List<String> = emptyList(),
    /** The server's terminals whose shell is running a command right now. */
    val busyTerminals: Set<String> = emptySet(),
    /** Chat sessions (and `__new__:<tabId>` drafts) whose draft is stored with something in it. */
    val drafts: Set<String> = emptySet(),
) {
    companion object {
        private fun strings(v: JsonElement?): List<String>? =
            (v as? JsonArray)?.let { a -> a.map { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content ?: return null } }

        /** The server's request, checked; null for anything else (`parseTabsRequest`). */
        fun from(json: JsonElement?): TabsRequest? {
            if (json["type"].string != "tabs_request") return null
            val id = json["requestId"].string?.takeIf { it.isNotEmpty() } ?: return null
            return when (json["op"].string) {
                "list" -> TabsRequest(id, "list")
                "close" -> {
                    val ids = strings(json["tabIds"]) ?: return null
                    TabsRequest(id, "close", ids, strings(json["busyTerminals"]).orEmpty().toSet(), strings(json["drafts"]).orEmpty().toSet())
                }
                else -> null
            }
        }
    }
}

/** This device as an answer names it (`TabsDevice`). */
data class TabsDevice(val label: String, val layout: String)

/** One `close_tabs` outcome (`TabCloseResult`): `closed`, `skipped` (with why) or `not_found`. */
data class TabCloseResult(val tabId: String, val outcome: String, val reason: String? = null)

/** `tabs_result`: the device's tabs, what came of closing some, or why it could not. */
sealed class TabsResult : ChatClientMessage {
    abstract val requestId: String

    data class Listed(override val requestId: String, val device: TabsDevice, val currentProject: String?, val tabs: JsonArray, val truncated: String? = null) : TabsResult()

    data class Closed(override val requestId: String, val device: TabsDevice, val results: List<TabCloseResult>) : TabsResult()

    data class Failed(override val requestId: String, val error: String) : TabsResult()

    override val json: JsonObject
        get() = buildJsonObject {
            put("type", "tabs_result")
            put("requestId", requestId)
            when (val r = this@TabsResult) {
                is Failed -> {
                    put("ok", false)
                    put("error", r.error)
                }
                is Listed -> {
                    put("ok", true)
                    put("device", r.device.json())
                    put("currentProject", r.currentProject?.let(::JsonPrimitive) ?: JsonNull)
                    put("tabs", r.tabs)
                    r.truncated?.let { put("truncated", it) }
                }
                is Closed -> {
                    put("ok", true)
                    put("device", r.device.json())
                    put(
                        "results",
                        JsonArray(
                            r.results.map { c ->
                                buildJsonObject {
                                    put("tabId", c.tabId)
                                    put("outcome", c.outcome)
                                    c.reason?.let { put("reason", it) }
                                }
                            },
                        ),
                    )
                }
            }
        }

    private fun TabsDevice.json() = buildJsonObject {
        put("label", label)
        put("layout", layout)
    }
}
