package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/*
 * Overnight mode (ppm/162, ppm-rs only, `overnight-client.ts`): a project's settings, its recent
 * nights and what waited for the morning. An older server has no `/api/overnight`: Settings says it
 * could not load.
 */

private fun strings(json: JsonElement?): List<String> = json.array.orEmpty().mapNotNull { it.string }

/** `ManagerEntry`: a command or path the manager added to the dangerous list, and why. */
data class OvernightManagerEntry(val value: String, val reason: String)

private fun entries(json: JsonElement?): List<OvernightManagerEntry> =
    json.array.orEmpty().mapNotNull { e -> e["value"].string?.let { OvernightManagerEntry(it, e["reason"].string.orEmpty()) } }

/** `OvernightDangerous`. */
data class OvernightDangerous(
    val off: List<String> = emptyList(),
    val extraCommands: List<String> = emptyList(),
    val extraPaths: List<String> = emptyList(),
    val managerCommands: List<OvernightManagerEntry> = emptyList(),
    val managerPaths: List<OvernightManagerEntry> = emptyList(),
)

/** Who last changed the level and when (`levelSet`): `by` is `user`, `request` or `ai`; `via` `ppm` or `telegram`. */
data class OvernightLevelSet(val by: String, val at: Long, val via: String? = null)

/**
 * `OvernightSettings`. [raw] is the object as the server sent it: a save sends it back with the
 * edited fields over it, so a field this app does not know survives the round trip.
 */
data class OvernightSettings(
    val enabled: Boolean = false,
    /** `off`, `manager_decides` or `no_limits`. */
    val autonomy: String = "off",
    val planAt: String = "",
    val cardAt: String = "",
    val answerBy: String = "",
    val startAt: String = "",
    val wakeAt: String = "",
    val maxItems: Int = 0,
    val maxChildren: Int = 0,
    val weeklyCap: Int = 0,
    val morningReserve: Int = 0,
    val fiveHourStop: Int = 0,
    val dangerous: OvernightDangerous = OvernightDangerous(),
    val levelSet: OvernightLevelSet? = null,
    val raw: JsonObject = JsonObject(emptyMap()),
) {
    /** The object a save sends: [raw] with every field Settings edits written over it. */
    fun toJson(confirm: String? = null): JsonObject {
        val m = raw.toMutableMap()
        m["enabled"] = JsonPrimitive(enabled)
        m["autonomy"] = JsonPrimitive(autonomy)
        m["planAt"] = JsonPrimitive(planAt)
        m["cardAt"] = JsonPrimitive(cardAt)
        m["answerBy"] = JsonPrimitive(answerBy)
        m["startAt"] = JsonPrimitive(startAt)
        m["wakeAt"] = JsonPrimitive(wakeAt)
        m["maxItems"] = JsonPrimitive(maxItems)
        m["maxChildren"] = JsonPrimitive(maxChildren)
        m["weeklyCap"] = JsonPrimitive(weeklyCap)
        m["morningReserve"] = JsonPrimitive(morningReserve)
        m["fiveHourStop"] = JsonPrimitive(fiveHourStop)
        val d = (raw["dangerous"] as? JsonObject).orEmpty().toMutableMap()
        d["off"] = JsonArray(dangerous.off.map(::JsonPrimitive))
        d["extraCommands"] = JsonArray(dangerous.extraCommands.map(::JsonPrimitive))
        d["extraPaths"] = JsonArray(dangerous.extraPaths.map(::JsonPrimitive))
        d["managerCommands"] = entriesJson(dangerous.managerCommands)
        d["managerPaths"] = entriesJson(dangerous.managerPaths)
        m["dangerous"] = JsonObject(d)
        if (confirm != null) m["confirm"] = JsonPrimitive(confirm)
        return JsonObject(m)
    }

    /** Whether a save of this would change anything the server holds as [saved] (the web's `dirty`). */
    fun differsFrom(saved: OvernightSettings): Boolean = copy(raw = saved.raw, levelSet = saved.levelSet) != saved

    companion object {
        private fun entriesJson(list: List<OvernightManagerEntry>) = buildJsonArray {
            for (e in list) add(buildJsonObject { put("value", JsonPrimitive(e.value)); put("reason", JsonPrimitive(e.reason)) })
        }

        fun from(json: JsonElement?): OvernightSettings {
            val d = json["dangerous"]
            return OvernightSettings(
                enabled = json["enabled"].bool ?: false,
                autonomy = json["autonomy"].string ?: "off",
                planAt = json["planAt"].string.orEmpty(),
                cardAt = json["cardAt"].string.orEmpty(),
                answerBy = json["answerBy"].string.orEmpty(),
                startAt = json["startAt"].string.orEmpty(),
                wakeAt = json["wakeAt"].string.orEmpty(),
                maxItems = json["maxItems"].int ?: 0,
                maxChildren = json["maxChildren"].int ?: 0,
                weeklyCap = json["weeklyCap"].int ?: 0,
                morningReserve = json["morningReserve"].int ?: 0,
                fiveHourStop = json["fiveHourStop"].int ?: 0,
                dangerous = OvernightDangerous(
                    off = strings(d["off"]),
                    extraCommands = strings(d["extraCommands"]),
                    extraPaths = strings(d["extraPaths"]),
                    managerCommands = entries(d["managerCommands"]),
                    managerPaths = entries(d["managerPaths"]),
                ),
                levelSet = json["levelSet"]["by"].string?.let { OvernightLevelSet(it, json["levelSet"]["at"].long ?: 0, json["levelSet"]["via"].string) },
                raw = json as? JsonObject ?: JsonObject(emptyMap()),
            )
        }
    }
}

private fun Map<String, JsonElement>?.orEmpty(): Map<String, JsonElement> = this ?: emptyMap()

/** One dangerous category as the server lists it. */
data class OvernightCategory(val key: String, val label: String, val on: Boolean)

/** `OvernightSettingsResponse`. */
data class OvernightSettingsResponse(
    val project: String,
    val settings: OvernightSettings,
    val badge: String,
    val latestWake: String,
    val categories: List<OvernightCategory>,
    /** An open card asking to allow No limits or a category switched off. */
    val pendingCard: String? = null,
    /** On a save that raised such a card instead of saving: the card. */
    val pendingCardId: String? = null,
) {
    companion object {
        fun from(json: JsonElement?) = OvernightSettingsResponse(
            project = json["project"].string.orEmpty(),
            settings = OvernightSettings.from(json["settings"]),
            badge = json["badge"].string.orEmpty(),
            latestWake = json["latestWake"].string.orEmpty(),
            categories = json["categories"].array.orEmpty().mapNotNull { c ->
                c["key"].string?.let { OvernightCategory(it, c["label"].string ?: it, c["on"].bool ?: true) }
            },
            pendingCard = json["pendingCard"].string,
            pendingCardId = json["pending"]["cardId"].string,
        )
    }
}

/** `OvernightEvent`: something that waited for the morning, or was done outside the worktrees. */
data class OvernightEvent(
    val id: Long,
    val itemId: String? = null,
    val at: Long = 0,
    val kind: String = "",
    val call: String = "",
    val branch: String = "",
    val handled: Boolean = false,
) {
    companion object {
        /** `String(detail.x ?? "")` for a string or a number. */
        private fun text(v: JsonElement?): String = (v as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content.orEmpty()

        fun from(json: JsonElement?): OvernightEvent? {
            val id = json["id"].long ?: return null
            val d = json["detail"]
            return OvernightEvent(
                id = id,
                itemId = json["itemId"].string,
                at = json["at"].long ?: 0,
                kind = json["kind"].string.orEmpty(),
                call = text(d["call"]),
                branch = text(d["branch"]),
                handled = d["handled"].let { it != null && it !is JsonNull && it.bool != false },
            )
        }
    }
}

/** `OvernightItem`. */
data class OvernightItem(val id: String, val title: String, val state: String, val branch: String? = null, val sessionId: String? = null)

/** `OvernightNight`. */
data class OvernightNight(
    val id: String,
    val project: String,
    val night: String,
    val state: String,
    val autonomy: String,
    val endReason: String? = null,
    val items: List<OvernightItem> = emptyList(),
    val waiting: List<OvernightEvent> = emptyList(),
    val outbound: List<OvernightEvent> = emptyList(),
) {
    companion object {
        fun from(json: JsonElement?): OvernightNight? {
            val id = json["id"].string ?: return null
            return OvernightNight(
                id = id,
                project = json["project"].string.orEmpty(),
                night = json["night"].string.orEmpty(),
                state = json["state"].string.orEmpty(),
                autonomy = json["autonomy"].string ?: "off",
                endReason = json["endReason"].string,
                items = json["items"].array.orEmpty().mapNotNull { i ->
                    i["id"].string?.let { OvernightItem(it, i["title"].string.orEmpty(), i["state"].string.orEmpty(), i["branch"].string, i["sessionId"].string) }
                },
                waiting = json["waiting"].array.orEmpty().mapNotNull(OvernightEvent::from),
                outbound = json["outbound"].array.orEmpty().mapNotNull(OvernightEvent::from),
            )
        }
    }
}

/** The card payload's `overnight` (`nightId`, `night`, `autonomy`, `badge`, `outcome`, `project`). */
data class CardOvernight(
    val nightId: String? = null,
    val night: String? = null,
    val autonomy: String? = null,
    /** An outcome card's: `done`, `waiting`, `partly` or `not_done`. */
    val outcome: String? = null,
    val project: String? = null,
) {
    companion object {
        fun from(json: JsonElement?): CardOvernight? {
            if (json !is JsonObject) return null
            return CardOvernight(json["nightId"].string, json["night"].string, json["autonomy"].string, json["outcome"].string, json["project"].string)
        }
    }
}
