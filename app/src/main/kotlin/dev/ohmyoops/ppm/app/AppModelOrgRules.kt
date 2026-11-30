package dev.ohmyoops.ppm.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.client.OrgRuleScope
import dev.ohmyoops.ppm.state.org.OrgRulesRequest
import dev.ohmyoops.ppm.state.windows.MAX_WINDOWS
import dev.ohmyoops.ppm.state.windows.cascadeSpawnRect
import dev.ohmyoops.ppm.state.workspace.isWindowPanelId
import dev.ohmyoops.ppm.state.workspace.windowIdFromPanelId
import java.util.WeakHashMap

/**
 * Opening the agent org chart's Rules screen (`open-org-rules.ts`). The screen is one tab
 * (`org-rules`): on a tablet it is moved into a floating window the first time it opens (one already
 * in a window comes forward, one docked in the grid stays), on a phone it stays a tab. There is one
 * Rules screen, so a second open points it at what was asked for. What to show is held in the tab's
 * metadata ([OrgRulesRequest]), whose `orgRulesRequest` moves with every call so a screen already
 * showing the same thing starts over.
 */
@Stable
class AppOrgRules internal constructor(private val model: AppModel) {
    /** The last open, which the phone follows to the tab; null until something opens the screen. */
    var requested by mutableStateOf<OrgRulesRequest?>(null)
        private set

    private var lastStamp = 0L
    private var followed: Long? = null

    /** Whether the phone has yet to show the tab for the last open; true once per open, so a rebuilt shell does not jump to it again. */
    fun takePhoneVisit(): Boolean {
        val stamp = requested?.requestedAt ?: return false
        if (stamp == followed) return false
        followed = stamp
        return true
    }

    fun open(request: OrgRulesRequest) {
        // Strictly increasing, so two opens in the same millisecond still read as two.
        val stamp = maxOf(System.currentTimeMillis(), lastStamp + 1)
        lastStamp = stamp
        val asked = request.copy(requestedAt = stamp)
        requested = asked
        val shown = model.layout?.panels?.values?.firstOrNull { p -> p.tabs.any { it.id == TAB_ID } }
        if (shown != null) {
            model.patchTabMetadata(TAB_ID, *asked.toMetadata().toTypedArray())
            model.activate(TAB_ID, shown.id)
            if (isWindowPanelId(shown.id)) windowIdFromPanelId(shown.id)?.let { model.windows?.focus(it) }
            return
        }
        model.openWorkspaceTab(type = TAB_TYPE, title = TITLE, metadata = asked.toMetadataObject(), projectId = null)
        val windows = model.windows
        if (!model.wide || windows == null) return
        val panel = model.layout?.panels?.values?.firstOrNull { p -> p.tabs.any { it.id == TAB_ID } } ?: return
        val state = windows.state.value
        if (isWindowPanelId(panel.id) || state.windows.size >= MAX_WINDOWS) return
        val rect = cascadeSpawnRect(state.windows.values.map { it.rect }, state.bounds, WINDOW_W, WINDOW_H)
        model.popOutTab(TAB_ID, panel.id, rect = rect, closeTabsOnClose = true)
    }

    /** What a chart node receives: a chat's merged rules, or for the Assistant root (null) the global layer. */
    fun openFor(sessionId: String?) = open(
        if (sessionId != null) OrgRulesRequest(sessionId = sessionId) else OrgRulesRequest(layer = OrgRuleScope.GLOBAL),
    )

    /** A project's view: its manager's rules, or global and project when it has none. */
    fun openProject(project: String) = open(OrgRulesRequest(project = project))

    companion object {
        const val TAB_ID = "org-rules"
        const val TAB_TYPE = "org-rules"
        const val TITLE = "Rules"

        /** Wide enough for the layer rail beside the rules without scrolling sideways. */
        const val WINDOW_W = 1100.0
        const val WINDOW_H = 720.0
    }
}

private val holders = WeakHashMap<AppModel, AppOrgRules>()

/** When the Rules screen was last asked for (null: never), for the phone to follow to its tab. */
fun orgRulesRequestStamp(model: AppModel): Long? = model.orgRules.requested?.requestedAt

/** The Rules screen's opener on this model. */
val AppModel.orgRules: AppOrgRules
    get() = holders.getOrPut(this) { AppOrgRules(this) }
