package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/** A project's own limit on automatic messages; null uses the limit for everyone. */
data class ProjectPairLimit(val name: String, val limit: Int?)

/** Two chats that messaged each other, their own limit and what they used in the running window. */
data class PairLimit(
    val key: String,
    val project: String,
    val titles: List<String>,
    val limit: Int?,
    val used: Int,
)

/** `GET /api/sessions-collab/pair-limits` (`SessionCollabPairLimits`). */
data class SessionCollabPairLimits(
    val windowMinutes: Int,
    val global: Int,
    val pairLimitOn: Boolean,
    val projects: List<ProjectPairLimit>,
    val pairs: List<PairLimit>,
) {
    companion object {
        fun from(json: JsonElement?): SessionCollabPairLimits = SessionCollabPairLimits(
            windowMinutes = json["windowMinutes"].int ?: 60,
            global = json["global"].int ?: 20,
            pairLimitOn = json["pairLimitOn"].bool ?: true,
            projects = json["projects"].array.orEmpty().mapNotNull { p ->
                p["name"].string?.takeIf { it.isNotEmpty() }?.let { ProjectPairLimit(it, p["limit"].int) }
            },
            pairs = json["pairs"].array.orEmpty().mapNotNull { p ->
                val key = p["key"].string?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                PairLimit(
                    key = key,
                    project = p["project"].string.orEmpty(),
                    titles = p["titles"].array.orEmpty().map { it.string.orEmpty() },
                    limit = p["limit"].int,
                    used = p["used"].int ?: 0,
                )
            },
        )
    }
}
