package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/**
 * A deferred card (`src/shared/deferred-approvals.ts`): a request only PPM's own screen can allow (a
 * script schedule, whose whole script is read here) that holds nothing. The asking chat went on at
 * once; the card waits up to a day above the chat's composer, and what the user decides reaches the
 * chat later as a message from PPM. Answered over the session tools' approval route.
 */
data class DeferredApproval(
    val id: String,
    /** The asking chat, by its canonical id. */
    val sessionId: String,
    val projectName: String,
    /** The card, as the chat's own approval slot would show it. */
    val input: SessionCollabApprovalInput,
    val createdAt: Long,
    val expiresAt: Long,
) {
    companion object {
        /** Broadcast on `/ws/global` when a chat's deferred cards change; the chat reads its list again. */
        const val CHANGED_EVENT = "deferred-approvals:changed"

        fun from(json: JsonElement?): DeferredApproval? {
            val id = json["id"].string ?: return null
            val input = SessionCollabApprovalInput.from(SESSION_COLLAB_APPROVAL, json["input"] ?: return null) ?: return null
            return DeferredApproval(
                id = id,
                sessionId = json["sessionId"].string.orEmpty(),
                projectName = json["projectName"].string.orEmpty(),
                input = input,
                createdAt = json["createdAt"].long ?: 0,
                expiresAt = json["expiresAt"].long ?: 0,
            )
        }
    }
}
