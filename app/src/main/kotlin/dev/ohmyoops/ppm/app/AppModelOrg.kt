package dev.ohmyoops.ppm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.client.OrgView
import dev.ohmyoops.ppm.client.archiveOrgMember
import dev.ohmyoops.ppm.client.orgErrorText
import dev.ohmyoops.ppm.client.orgUnsupported
import dev.ohmyoops.ppm.client.orgView
import dev.ohmyoops.ppm.client.restoreOrgMember
import dev.ohmyoops.ppm.client.setOrgEnabled
import dev.ohmyoops.ppm.state.GlobalEvents
import dev.ohmyoops.ppm.state.org.OrgLayoutPref
import dev.ohmyoops.ppm.state.org.ASSISTANT_NODE_ID
import dev.ohmyoops.ppm.state.org.ORG_REUSE_MS
import dev.ohmyoops.ppm.state.org.OrgAgentMark
import dev.ohmyoops.ppm.state.org.OrgNode
import dev.ohmyoops.ppm.state.org.countOrgNeeds
import dev.ohmyoops.ppm.state.org.indexAgents
import dev.ohmyoops.ppm.state.org.nextLiveDelay
import dev.ohmyoops.ppm.state.windows.MAX_WINDOWS
import dev.ohmyoops.ppm.state.windows.cascadeSpawnRect
import dev.ohmyoops.ppm.state.workspace.isWindowPanelId
import dev.ohmyoops.ppm.state.workspace.windowIdFromPanelId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.WeakHashMap

/** What opened the chart asks of it (`OpenOrgChartRequest`), held until the chart takes it. */
data class OrgOpenRequest(
    /** A node to select. */
    val select: String? = null,
    /** Opens "Add agent" seeded with these. */
    val addAgent: OrgAddAgentSeed? = null,
)

/** What "Add agent" starts with: a chat to turn into an agent, or a superior to add under. */
data class OrgAddAgentSeed(
    val project: String? = null,
    val sessionId: String? = null,
    val superiorSessionId: String? = null,
    val title: String? = null,
    val providerId: String? = null,
    /** The chat is the project's manager: the form only gives it a title and an icon. */
    val manager: Boolean = false,
)

/**
 * The agent org chart on this model (`org-store.ts`, `use-org-actions.ts`, `open-org-chart.ts`):
 * one read of `GET /api/org` shared by the chart, the rail's button, the drawer's tile, the palette
 * and every agent mark in lists, tabs and menus. The feed runs while any of them is on screen
 * ([use]): it reads on first use (or after [ORG_REUSE_MS]), again on every `org:*`,
 * `assistant:managers_changed` and new-feature answer, and — throttled — when a chat's turn or card
 * changes. A server without the chart (404, or an older one answering the web page) marks it
 * [unsupported]: everything stays hidden. Main thread only, as the model is.
 */
@Stable
class AppOrg internal constructor(private val model: AppModel) {
    /** The last read; null until the first answers. */
    var view by mutableStateOf<OrgView?>(null)
        private set

    /** Which chats are agents, rebuilt with every read. */
    var agents by mutableStateOf<Map<String, OrgAgentMark>>(emptyMap())
        private set

    /** Chats on the chart that wait on the user. */
    var needs by mutableStateOf(0)
        private set

    var loaded by mutableStateOf(false)
        private set

    /** Set only when nothing was ever read ("Could not read the team"). */
    var error by mutableStateOf<String?>(null)
        private set

    /** The server has no chart at all. */
    var unsupported by mutableStateOf(false)
        private set

    /** Whether the chart is on; false until the first read answers, so nothing flashes in and out. */
    val enabled: Boolean get() = !unsupported && view?.enabled == true

    /** What a caller asked the chart to do once it shows ([open]). */
    var pending by mutableStateOf<OrgOpenRequest?>(null)

    /**
     * Opens the Rules screen on what a node receives ([AppOrgRules.openFor]). The argument is the
     * chat's session id, or null for the Assistant root, meaning the global layer (the web's
     * `openOrgRules({ sessionId })` / `openOrgRules({ layer: { kind: "global", id: "*" } })`).
     * Were it null, "View merged rules" would stay off with a note.
     */
    var openMergedRules by mutableStateOf<((sessionId: String?) -> Unit)?>({ sessionId -> model.orgRules.openFor(sessionId) })

    /** The chart's project filter, this device's (`ppm:org-chart-project`); null for all projects. */
    var savedProject by mutableStateOf<String?>(null)
        private set

    /** Tree, canvas or levels, as picked on this device. */
    var layoutPref by mutableStateOf(OrgLayoutPref.AUTO)
        private set

    private var prefs: KeyValueStore? = null
    private var readFor: ApiClient? = null
    private var users = 0
    private var inFlight = false
    private var dirty = false
    private var lastReadAt = 0L
    private var lastLive = 0L
    private var liveTimer: Job? = null
    private var unbind: (() -> Unit)? = null
    private var boundEvents: GlobalEvents? = null

    fun attachPrefs(store: KeyValueStore) {
        if (prefs != null) return
        prefs = store
        savedProject = store.get(PROJECT_KEY)?.takeIf { it.isNotEmpty() }
        layoutPref = OrgLayoutPref.from(store.get(LAYOUT_KEY))
    }

    fun saveProject(project: String?) {
        savedProject = project
        prefs?.put(PROJECT_KEY, project.orEmpty())
    }

    fun saveLayout(pref: OrgLayoutPref) {
        layoutPref = pref
        prefs?.put(LAYOUT_KEY, pref.key)
    }

    /** Keeps the chart fresh while the caller is on screen; the answer stops it. Several callers share one feed. */
    fun use(): () -> Unit {
        users++
        if (users == 1) {
            val stale = readFor !== model.api
            if (stale || !loaded || System.currentTimeMillis() - lastReadAt > ORG_REUSE_MS) refetch()
        }
        var released = false
        return {
            if (!released) {
                released = true
                users--
                if (users == 0) {
                    liveTimer?.cancel()
                    liveTimer = null
                }
            }
        }
    }

    /** Hears the chart's events on [events]; idempotent per socket. */
    fun bindEvents(events: GlobalEvents?) {
        if (events === boundEvents && unbind != null) return
        unbind?.invoke()
        boundEvents = events
        if (events == null) {
            unbind = null
            return
        }
        val offOrg = events.onOrgEvent { live -> if (live) refreshLive() else if (users > 0) refetch() }
        val offManagers = events.onAssistantEvent { type, _ -> if (type == "assistant:managers_changed" && users > 0) refetch() }
        // Turning the chart on or off answers the new-feature question; the switch announces nothing else.
        val offIntros = events.onFeatureIntrosChanged { _, _ -> if (users > 0) refetch() }
        // After a reconnect: a change announced while the socket was down never arrived.
        val offReady = events.onGlobalReady { if (users > 0) refetch() }
        unbind = { offOrg(); offManagers(); offIntros(); offReady() }
    }

    /** Reads the chart; a call while one is running reads once more after it. */
    fun refetch() {
        val api = model.api ?: return
        if (readFor !== api) {
            readFor = api
            view = null
            agents = emptyMap()
            needs = 0
            loaded = false
            error = null
            unsupported = false
        }
        if (inFlight) {
            dirty = true
            return
        }
        inFlight = true
        model.scope.launch {
            try {
                do {
                    dirty = false
                    try {
                        val next = api.orgView()
                        if (model.api !== api) return@launch
                        view = next
                        agents = indexAgents(next)
                        needs = countOrgNeeds(next)
                        loaded = true
                        error = null
                        unsupported = false
                        lastReadAt = System.currentTimeMillis()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (model.api !== api) return@launch
                        if (orgUnsupported(e)) {
                            unsupported = true
                            loaded = true
                        } else if (!loaded) {
                            error = "Could not read the team"
                        }
                    }
                } while (dirty)
            } finally {
                inFlight = false
            }
        }
    }

    /** A chat's dots or cards moved: read again, trailing, at most once per throttle, only while shown and on. */
    private fun refreshLive() {
        if (users == 0 || !enabled || liveTimer?.isActive == true) return
        liveTimer = model.scope.launch {
            delay(nextLiveDelay(System.currentTimeMillis(), lastLive))
            lastLive = System.currentTimeMillis()
            refetch()
        }
    }

    // Actions (`use-org-actions.ts`): a refused write shows the server's message; success shows nothing.

    internal fun failed(e: Throwable) = model.toast(ErrorToastMessage(orgErrorText(e)))

    /** Runs a chart write; [after] on success. */
    fun attempt(block: suspend (ApiClient) -> Unit, after: () -> Unit = {}) {
        val api = model.api ?: return
        model.scope.launch {
            try {
                block(api)
                after()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed(e)
            }
        }
    }

    fun turnOn() = attempt({ it.setOrgEnabled(true) }) { refetch() }

    fun archive(node: OrgNode) = attempt({ it.archiveOrgMember(node.id) })

    fun restore(node: OrgNode) = attempt({ it.restoreOrgMember(node.id) })

    fun openChat(node: OrgNode) {
        val sessionId = node.sessionId
        val project = node.projectName
        val provider = node.providerId
        if (node.id == ASSISTANT_NODE_ID || sessionId == null || project == null || provider == null) {
            model.openAssistant()
            return
        }
        if (model.projects.none { it.name == project }) {
            model.toast(ErrorToastMessage("$project is not a project in this PPM any more."))
            return
        }
        model.openLinkedSession(project, sessionId, provider, node.name)
    }

    fun openTask(node: OrgNode) {
        val task = node.currentTask ?: return
        val project = node.projectName ?: return
        model.tasks.openTask(task.id, project, task.title, null)
    }

    /**
     * Opens the chart (`openOrgChart`): a floating window on a tablet, the one already open coming
     * forward; the `org-chart` tab on a phone. [request] is held until the chart takes it.
     */
    fun open(request: OrgOpenRequest? = null) {
        if (request != null) pending = request
        val layout = model.layout
        val shown = layout?.panels?.values?.firstOrNull { p -> p.tabs.any { it.id == TAB_ID } }
        val windows = model.windows
        if (shown != null) {
            model.activate(TAB_ID, shown.id)
            if (isWindowPanelId(shown.id)) windowIdFromPanelId(shown.id)?.let { windows?.focus(it) }
            return
        }
        model.openWorkspaceTab(type = TAB_TYPE, title = TITLE, projectId = null)
        if (!model.wide || windows == null) return
        val now = model.layout ?: return
        val panel = now.panels.values.firstOrNull { p -> p.tabs.any { it.id == TAB_ID } } ?: return
        val state = windows.state.value
        if (isWindowPanelId(panel.id) || state.windows.size >= MAX_WINDOWS) return
        val rect = cascadeSpawnRect(state.windows.values.map { it.rect }, state.bounds, WINDOW_W, WINDOW_H)
        model.popOutTab(TAB_ID, panel.id, rect = rect, closeTabsOnClose = true)
    }

    companion object {
        const val TAB_ID = "org-chart"
        const val TAB_TYPE = "org-chart"
        const val TITLE = "Agent team"
        const val PROJECT_KEY = "ppm:org-chart-project"
const val LAYOUT_KEY = "ppm:org-chart-layout"
        const val WINDOW_W = 1180.0
        const val WINDOW_H = 720.0
    }
}

private val holders = WeakHashMap<AppModel, AppOrg>()

/** The agent org chart's state on this model. */
val AppModel.org: AppOrg
    get() = holders.getOrPut(this) { AppOrg(this) }

/** Keeps the chart's feed running while the caller is in composition (`useOrgFeed`), and returns it. */
@Composable
fun rememberOrgFeed(model: AppModel): AppOrg {
    val org = model.org
    DisposableEffect(org) { onDispose(org.use()) }
    LaunchedEffect(org, model.events) { org.bindEvents(model.events) }
    return org
}
