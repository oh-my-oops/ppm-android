package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.state.DraftSync
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import dev.ohmyoops.ppm.state.workspace.tabSessionId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The device's half of `list_tabs` and `close_tabs` (`answer-tab-tabs.ts`), as rules the app calls
 * with what it knows: the tabs a UI snapshot shows, flat, and why a tab must stay open.
 */
object TabTabsRules {
    /** The id of a new chat tab's stored draft (`newChatDraftId`). */
    fun newChatDraftId(tabId: String): String = "__new__:$tabId"

    private fun text(v: Any?): String? = (v as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotEmpty() }?.content

    /** The tabs [snapshot] (`buildUiStateSnapshot`) shows, flat, as `list_tabs` reports them (`listedTabs`). */
    fun listedTabs(snapshot: JsonObject, chatSessionId: String): JsonArray = JsonArray(
        (snapshot["panels"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.flatMap { panel ->
            val focusedPanel = (panel["focused"] as? JsonPrimitive)?.content == "true"
            val area = text(panel["area"]) ?: "grid"
            (panel["tabs"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.map { tab ->
                val details = tab["details"] as? JsonObject
                val active = (tab["active"] as? JsonPrimitive)?.content == "true"
                val sessionId = text(details?.get("sessionId"))
                buildJsonObject {
                    put("id", tab["id"] ?: JsonPrimitive(""))
                    put("type", tab["type"] ?: JsonPrimitive(""))
                    put("title", tab["title"] ?: JsonPrimitive(""))
                    put("project", tab["project"] ?: kotlinx.serialization.json.JsonNull)
                    put("active", active)
                    put("focused", active && focusedPanel)
                    put("area", area)
                    text(details?.get("filePath"))?.let { put("path", it) }
                    sessionId?.let { put("sessionId", it) }
                    text(details?.get("url"))?.let { put("url", it) }
                    if (sessionId != null && chatSessionId.isNotEmpty() && sessionId == chatSessionId) put("thisChat", true)
                }
            }
        },
    )

    /**
     * Why `close_tabs` must leave [tab] open, or null when it may close it (`closeBlocker`).
     * [localDraft]: this device's draft for a chat tab holds something (text, a file, a voice recording). [terminalSession]: the
     * server's terminal a terminal tab is attached to, when known; [terminalLive]: the tab has a
     * shell here. [unsaved]: what closing it would lose otherwise (`unsavedWorkReason`).
     */
    fun closeBlocker(
        tab: WorkspaceTab,
        chatSessionId: String,
        busyTerminals: Set<String>,
        drafts: Set<String>,
        localDraft: Boolean,
        terminalSession: String?,
        terminalLive: Boolean,
        unsaved: String?,
    ): String? {
        if (!tab.closable) return "This tab cannot be closed."
        if (tab.type == "assistant") return "It is the PPM Assistant's tab; only the user closes it."
        val sessionId = tabSessionId(tab)
        if (sessionId != null && chatSessionId.isNotEmpty() && sessionId == chatSessionId) return "It is the chat that asked; only the user closes it."
        if (tab.type == "chat" || tab.type == "design") {
            // A chat with no session yet: the web keeps its draft as `__new__:<tabId>`, this app as `__new__`
            // (`DraftSync.NEW_CHAT`, one per project).
            val stored = (sessionId != null && sessionId in drafts) || newChatDraftId(tab.id) in drafts ||
                (sessionId == null && DraftSync.NEW_CHAT in drafts)
            if (stored || localDraft) return "It has a draft message that was not sent."
        }
        if (tab.type == "terminal") {
            if (terminalSession != null) return if (terminalSession in busyTerminals) "A command is running in this terminal." else null
            // A shell whose id this device could not read back may be running something; one never started has none.
            return if (terminalLive) "PPM could not tell whether a command runs in this terminal." else null
        }
        return unsaved
    }
}
