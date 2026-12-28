package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.DeferredApproval
import dev.ohmyoops.ppm.protocol.SessionCollabAnswer
import dev.ohmyoops.ppm.protocol.SessionCollabPairLimits
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.get
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * PPM's own approvals, answered over authenticated HTTP and never over the chat socket, which
 * drops an `approval_response` for them (`ws/chat-ppm-approvals.ts`). The card leaves when the
 * server's `approval_resolved` reaches the chat.
 */

/**
 * A session tool's card (create a session, pair limit, escalation): `POST
 * /api/sessions-collab/approvals/:requestId` (`answerCollabApproval`). A 404 once the card no
 * longer waits, a 400 for an answer its kind does not offer.
 */
suspend fun ApiClient.answerCollabApproval(requestId: String, answer: SessionCollabAnswer, remember: Boolean = false) {
    call(
        "POST",
        "/api/sessions-collab/approvals/${ApiClient.escape(requestId)}",
        body = buildJsonObject {
            put("answer", answer.wire)
            // "Allow & remember": also approve this kind by itself next time, in this project.
            if (remember) put("remember", true)
        },
    )
}

/**
 * A `db_execute` change: `POST /api/db/ai-approvals/:requestId` with `{ approved, password? }`.
 * Approving takes PPM's [password]; a wrong one is a 403 that leaves the approval waiting.
 */
suspend fun ApiClient.answerDbApproval(requestId: String, approved: Boolean, password: String? = null) {
    call(
        "POST",
        "/api/db/ai-approvals/${ApiClient.escape(requestId)}",
        body = buildJsonObject {
            put("approved", approved)
            if (approved && password != null) put("password", password)
        },
    )
}

/** A chat's deferred cards (`GET /api/sessions-collab/deferred?session=`), oldest first. */
suspend fun ApiClient.deferredApprovals(sessionId: String): List<DeferredApproval> =
    call("GET", "/api/sessions-collab/deferred", query = listOf("session" to sessionId))["cards"].array.orEmpty().mapNotNull(DeferredApproval::from)

/** Settings → Tools: the limits for one project or one pair of chats, and what each pair has used. */
suspend fun ApiClient.sessionCollabPairLimits(): SessionCollabPairLimits =
    SessionCollabPairLimits.from(call("GET", "/api/sessions-collab/pair-limits"))
