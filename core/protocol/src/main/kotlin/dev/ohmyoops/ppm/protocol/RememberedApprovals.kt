package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/*
 * Remembered approvals as every screen sees them (`src/shared/remembered-approvals.ts`): the rules
 * the user made by pressing "Allow & remember", and the switch for the whole feature. Read field
 * by field, so a server that adds a field breaks nothing here.
 */

/** The `/ws/global` event telling every screen the rules or the switch changed. */
const val REMEMBERED_APPROVALS_CHANGED_EVENT = "approvals:rules_changed"

/** One rule: what it approves in which project, where the press that made it came from, and how often it was used. */
data class RememberedApprovalRule(
    val id: String,
    val projectName: String,
    val kind: String,
    val label: String,
    val createdAt: Long,
    /** `chat`, `assistant_card` or `telegram`. */
    val createdVia: String,
    val lastUsedAt: Long?,
    val useCount: Int,
) {
    companion object {
        fun from(json: JsonElement?): RememberedApprovalRule? {
            val id = json["id"].string ?: return null
            return RememberedApprovalRule(
                id = id,
                projectName = json["projectName"].string.orEmpty(),
                kind = json["kind"].string.orEmpty(),
                label = json["label"].string ?: json["pattern"].string.orEmpty(),
                createdAt = json["createdAt"].long ?: 0,
                createdVia = json["createdVia"].string.orEmpty(),
                lastUsedAt = json["lastUsedAt"].long,
                useCount = json["useCount"].int ?: 0,
            )
        }
    }
}

/** `GET /api/approval-rules`. */
data class RememberedApprovalsState(
    val enabled: Boolean,
    val rules: List<RememberedApprovalRule>,
    /** "Always-ask limits also in Bypass": off, Bypass runs every tool with no card. Null from a server without the switch. */
    val hardLimitsInBypass: Boolean? = null,
) {
    companion object {
        fun from(json: JsonElement?) = RememberedApprovalsState(
            enabled = json["enabled"].bool ?: false,
            rules = json["rules"].array.orEmpty().mapNotNull(RememberedApprovalRule::from),
            hardLimitsInBypass = json["hardLimitsInBypass"].bool,
        )
    }
}
