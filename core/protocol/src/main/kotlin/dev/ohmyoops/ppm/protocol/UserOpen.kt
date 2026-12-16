package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * `open_for_user` (`src/shared/open-for-user.ts`): a project's manager chat opens one thing on the
 * device the user last answered it from — a chat of its own project, or a file inside it. The
 * request comes over `/ws/global` to the app that named itself there (`?clientId=`), and the app
 * answers on the same socket. Only these two shapes are ever acted on; anything else is dropped.
 */
sealed class UserOpenRequest {
    abstract val requestId: String
    abstract val projectName: String

    data class Chat(override val requestId: String, override val projectName: String, val sessionId: String, val providerId: String, val title: String) : UserOpenRequest()

    data class File(override val requestId: String, override val projectName: String, val filePath: String) : UserOpenRequest()

    companion object {
        const val EVENT = "user_open"
        const val RESULT_EVENT = "user_open_result"
        private val REQUEST_ID = Regex("^[A-Za-z0-9-]{8,64}$")

        /** A well-formed request from the server, or null (`parseUserOpenRequest`). */
        fun from(json: JsonElement?): UserOpenRequest? {
            if (json["type"].string != EVENT) return null
            val requestId = json["requestId"].string?.takeIf(REQUEST_ID::matches) ?: return null
            val project = json["projectName"].string?.takeIf { it.isNotEmpty() } ?: return null
            return when (json["kind"].string) {
                "chat" -> {
                    val sessionId = json["sessionId"].string?.takeIf { it.isNotEmpty() } ?: return null
                    val providerId = json["providerId"].string ?: return null
                    val title = json["title"].string ?: return null
                    Chat(requestId, project, sessionId, providerId, title)
                }
                "file" -> json["filePath"].string?.takeIf { it.isNotEmpty() }?.let { File(requestId, project, it) }
                else -> null
            }
        }

        /** The app's answer (`UserOpenResult`); [error] says why it could not open. */
        fun result(requestId: String, ok: Boolean, error: String? = null): String = buildJsonObject {
            put("type", RESULT_EVENT)
            put("requestId", requestId)
            put("ok", ok)
            if (!ok && !error.isNullOrEmpty()) put("error", error)
        }.toString()
    }
}
