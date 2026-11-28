package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.long
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * A project's manager chat acting in Spec mode for the user (`assistant-settings-client.ts`,
 * routes/assistant-managers.ts): what it did, with Undo for an approval it gave, and Revoke for the
 * right itself. The right is granted only on the card in the manager chat, never here.
 */

/** What `/ws/global` says when a manager's spec history or right changed (`MANAGER_SPEC_ACTIONS_CHANGED_EVENT`). */
const val MANAGER_SPEC_ACTIONS_CHANGED_EVENT = "assistant:manager_spec_actions_changed"

/** One action the manager took (`ManagerActionRecord`), as far as the history shows it. */
data class ManagerSpecAction(
    val id: Long,
    val specSlug: String,
    /** `approve`, `request_changes`, `run_task`, `grant`, `revoke`… */
    val action: String,
    val phase: String?,
    val summary: String,
    val reason: String,
    val at: Long,
    val undoneAt: Long?,
) {
    /** Whether the user can take this row back from the history (`canUndoManagerAction`). */
    val canUndo: Boolean get() = action == "approve" && undoneAt == null && !phase.isNullOrEmpty() && phase != "drawing"
}

/** The history and whether the manager may act now. */
data class ManagerSpecHistory(val approves: Boolean, val actions: List<ManagerSpecAction>)

private fun path(project: String) = "/api/assistant/managers/${ApiClient.escape(project)}"

suspend fun ApiClient.managerSpecActions(project: String): ManagerSpecHistory {
    val json = call("GET", "${path(project)}/spec-actions")
    return ManagerSpecHistory(
        approves = json["approves"].bool ?: false,
        actions = json["actions"].array.orEmpty().mapNotNull { a ->
            val id = a["id"].long ?: return@mapNotNull null
            ManagerSpecAction(
                id = id,
                specSlug = a["specSlug"].string.orEmpty(),
                action = a["action"].string.orEmpty(),
                phase = a["phase"].string,
                summary = a["summary"].string.orEmpty(),
                reason = a["reason"].string.orEmpty(),
                at = a["at"].long ?: 0L,
                undoneAt = a["undoneAt"].long,
            )
        },
    )
}

/** Takes back one approval the manager gave; answers what happened, to show the user. */
suspend fun ApiClient.undoManagerSpecAction(project: String, id: Long): String =
    call("POST", "${path(project)}/spec-actions/$id/undo", body = buildJsonObject {})["message"].string.orEmpty()

/** Takes back the manager's right to manage the project's specs; its next spec action asks again. */
suspend fun ApiClient.revokeManagerSpecs(project: String) {
    call("PATCH", path(project), body = buildJsonObject { put("approves", false) })
}
