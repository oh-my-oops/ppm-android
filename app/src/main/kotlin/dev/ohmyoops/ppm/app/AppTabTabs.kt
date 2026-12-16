package dev.ohmyoops.ppm.app

import dev.ohmyoops.ppm.protocol.TabCloseResult
import dev.ohmyoops.ppm.protocol.TabsDevice
import dev.ohmyoops.ppm.protocol.TabsRequest
import dev.ohmyoops.ppm.protocol.TabsResult
import dev.ohmyoops.ppm.state.assistant.TabTabsRules
import dev.ohmyoops.ppm.state.assistant.buildUiStateSnapshot
import kotlinx.serialization.json.JsonPrimitive

/**
 * Answers the server's `tabs_request` for `list_tabs` and `close_tabs` on [chat]'s socket
 * (`answer-tab-tabs.ts`): the tabs this device shows, or closing some of them. A tab that would lose
 * something (a draft not sent, a terminal running a command, unsaved work, the chat that asked) is
 * never closed, and the answer says why. The PPM Assistant's own sessions are refused by the controller.
 */
internal fun AppModel.answerTabsRequest(chat: ChatTab, request: TabsRequest): TabsResult {
    val device = TabsDevice(label = "PPM app on Android", layout = if (wide) "desktop" else "phone")
    val chatSessionId = chat.session?.id.orEmpty()
    val state = layout ?: return TabsResult.Failed(request.requestId, "This device shows no project yet.")
    if (request.op == "list") {
        val snapshot = buildUiStateSnapshot(state, windows?.state?.value?.windows.orEmpty(), phone = !wide)
        return TabsResult.Listed(
            request.requestId,
            device,
            (snapshot["currentProject"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
            TabTabsRules.listedTabs(snapshot, chatSessionId),
            (snapshot["truncated"] as? JsonPrimitive)?.content,
        )
    }
    val screenTools = AssistantScreenTools(this)
    val results = request.tabIds.map { tabId ->
        // Looked up for each id: an earlier close can move focus or empty a panel.
        val panel = layout?.panelOf(tabId)
        val tab = panel?.tab(tabId) ?: return@map TabCloseResult(tabId, "not_found")
        // A voice recording counts from the moment it starts: it is not stored with the draft until sent.
        val draft = chatTabOf(tab.id)?.let {
            it.draft.text.isNotBlank() || it.attachments.isNotEmpty() || it.voiceMessage.draft != null || it.voiceMessage.recording
        } == true
        val terminal = if (tab.type == "terminal") terminalOf(tab.id) else null
        val terminalSession = terminal?.controller?.state?.value?.sessionId?.takeIf { it.isNotEmpty() && it != "new" }
            ?: (tab.metadata["sessionId"] as? JsonPrimitive)?.content?.takeIf { it.isNotEmpty() && it != "new" && tab.type == "terminal" }
        val reason = TabTabsRules.closeBlocker(
            tab, chatSessionId, request.busyTerminals, request.drafts,
            localDraft = draft,
            terminalSession = terminalSession,
            terminalLive = terminal != null,
            unsaved = if (tab.type == "terminal" || tab.type == "chat" || tab.type == "design") null else screenTools.unsavedReason(tab),
        )
        if (reason != null) return@map TabCloseResult(tabId, "skipped", reason)
        closeTab(tab.id, panel.id, force = true)
        if (layout?.panelOf(tabId) == null) TabCloseResult(tabId, "closed") else TabCloseResult(tabId, "skipped", "The device kept it open.")
    }
    return TabsResult.Closed(request.requestId, device, results)
}
