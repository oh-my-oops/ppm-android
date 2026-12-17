package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/** Time window queried on `GET /api/usage/contributing` (`ContributingRange` in `usage-contributing.ts`). */
enum class ContributingRange(val wire: String) {
    DAY("day"),
    WEEK("week"),
    ;

    companion object {
        fun from(raw: String?): ContributingRange = if (raw == WEEK.wire) WEEK else DAY
    }
}

/** One cause entry returned by `GET /api/usage/contributing` (`"context"` or `"idle"`). */
data class ContributingCause(
    val key: String,
    /** Share 0..1 of cost-weighted usage over the range. */
    val share: Double,
) {
    companion object {
        fun from(value: JsonElement?): ContributingCause? {
            val key = value["key"].string?.takeIf { it.isNotEmpty() } ?: return null
            val share = value["share"].double ?: return null
            return ContributingCause(key = key, share = share)
        }
    }
}

/** One MCP server's cost-weighted share of usage from `GET /api/usage/contributing`. */
data class ContributingMcp(
    val server: String,
    val share: Double,
) {
    companion object {
        fun from(value: JsonElement?): ContributingMcp? {
            val server = value["server"].string?.takeIf { it.isNotEmpty() } ?: return null
            val share = value["share"].double ?: return null
            return ContributingMcp(server = server, share = share)
        }
    }
}

/**
 * Answer of `GET /api/usage/contributing` (`UsageContributing` in `usage-contributing.ts`, ppm/180):
 * what has been consuming a Claude account's limits on this PPM server.
 */
data class UsageContributing(
    val range: ContributingRange,
    val turns: Int,
    val unknownAccountTurns: Int,
    val contextThresholdTokens: Long,
    val causes: List<ContributingCause>,
    val mcp: List<ContributingMcp>,
) {
    companion object {
        private const val DEFAULT_CONTEXT_THRESHOLD_TOKENS = 150_000L

        fun from(value: JsonElement?): UsageContributing? {
            if (value !is JsonObject) return null
            return UsageContributing(
                range = ContributingRange.from(value["range"].string),
                turns = value["turns"].int ?: 0,
                unknownAccountTurns = value["unknownAccountTurns"].int ?: 0,
                contextThresholdTokens = value["contextThresholdTokens"].long ?: DEFAULT_CONTEXT_THRESHOLD_TOKENS,
                causes = value["causes"].array.orEmpty().mapNotNull(ContributingCause::from),
                mcp = value["mcp"].array.orEmpty().mapNotNull(ContributingMcp::from),
            )
        }
    }
}
