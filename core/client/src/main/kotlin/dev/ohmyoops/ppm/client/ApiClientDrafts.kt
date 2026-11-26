package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.ChatDraft
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** `GET /api/project/:p/chat/drafts/:id`: a session's unsent message, or a new chat's under `__new__`; null when there is none. */
suspend fun ApiClient.draft(project: String, id: String): ChatDraft? =
    ChatDraft.from(call("GET", "${chatPath(project)}/drafts/${ApiClient.escape(id)}"))

/**
 * `PUT …/chat/drafts/:id`. The server keeps the first 50,000 characters. The voice goes always,
 * null included, as the web sends it: a PUT with no `voice` key would keep a stored one.
 */
suspend fun ApiClient.saveDraft(project: String, id: String, draft: ChatDraft) {
    val body = buildJsonObject {
        put("content", draft.storedContent)
        put("attachments", draft.storedAttachments)
        put("voice", draft.voice?.toJson() ?: JsonNull)
    }
    call("PUT", "${chatPath(project)}/drafts/${ApiClient.escape(id)}", body = body)
}

/** `DELETE …/chat/drafts/:id`, once its message has gone. */
suspend fun ApiClient.deleteDraft(project: String, id: String) {
    call("DELETE", "${chatPath(project)}/drafts/${ApiClient.escape(id)}")
}
