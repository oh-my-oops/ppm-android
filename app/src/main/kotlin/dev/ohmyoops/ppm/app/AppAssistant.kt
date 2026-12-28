package dev.ohmyoops.ppm.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.app.ui.assistant.announceWithdrawal
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.assistantBasics
import dev.ohmyoops.ppm.client.assistantProviders
import dev.ohmyoops.ppm.protocol.ASSISTANT_PROJECT_NAME
import dev.ohmyoops.ppm.protocol.ProviderInfo
import dev.ohmyoops.ppm.protocol.SessionInfo
import dev.ohmyoops.ppm.protocol.UserOpenRequest
import dev.ohmyoops.ppm.protocol.isAssistantProject
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.state.GlobalEvents
import dev.ohmyoops.ppm.state.assistant.ASSISTANT_PERMISSION_MODE
import dev.ohmyoops.ppm.state.assistant.ASSISTANT_TAB_TITLE
import dev.ohmyoops.ppm.state.assistant.AssistantReturn
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import dev.ohmyoops.ppm.state.assistant.AssistantView
import dev.ohmyoops.ppm.state.assistant.MANAGER_PROVIDER_ID
import dev.ohmyoops.ppm.state.assistant.MANAGER_WINDOW_H
import dev.ohmyoops.ppm.state.assistant.MANAGER_WINDOW_W
import dev.ohmyoops.ppm.state.assistant.WAITING_TAB_TITLE
import dev.ohmyoops.ppm.state.assistant.WAITING_TAB_TYPE
import dev.ohmyoops.ppm.state.assistant.WaitingKind
import dev.ohmyoops.ppm.state.assistant.assistantSpawnRect
import dev.ohmyoops.ppm.state.assistant.branchTakesMain
import dev.ohmyoops.ppm.state.assistant.detachDockedAssistant
import dev.ohmyoops.ppm.state.assistant.buildUiSummary
import dev.ohmyoops.ppm.state.assistant.managerChatTitle
import dev.ohmyoops.ppm.state.assistant.nextAssistantChatEpoch
import dev.ohmyoops.ppm.state.windows.Bounds
import dev.ohmyoops.ppm.state.windows.MAX_WINDOWS
import dev.ohmyoops.ppm.state.windows.Rect
import dev.ohmyoops.ppm.state.windows.WindowVisualState
import dev.ohmyoops.ppm.state.windows.cascadeSpawnRect
import dev.ohmyoops.ppm.state.windows.frontWindowId
import dev.ohmyoops.ppm.state.workspace.DOCK_PANEL_ID
import dev.ohmyoops.ppm.state.workspace.NewTab
import dev.ohmyoops.ppm.state.workspace.WorkspacePanel
import dev.ohmyoops.ppm.state.workspace.WorkspaceStore
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import dev.ohmyoops.ppm.state.workspace.isWindowPanelId
import dev.ohmyoops.ppm.state.workspace.tabSessionId
import dev.ohmyoops.ppm.state.workspace.windowIdFromPanelId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.WeakHashMap

/**
 * The PPM Assistant beside [AppModel] (`open-assistant.ts`, `use-assistant-session-choice.ts`,
 * `open-manager-chat.ts`): its store of cards, counts and manager chats, the one `assistant` tab
 * (a floating window on a tablet, a full-screen tab on a phone), which session that tab's chat
 * runs, and the manager chats it opens. Main thread only, as the model is.
 */
/** A manager chat refused because the tablet has [MAX_WINDOWS] windows up. */
internal const val MANAGER_NO_WINDOW = "Too many windows are open. Close one to open the manager chat."

private const val CHAT_NOT_OPENED = "The chat could not be opened."

/** How long a card's chat may stay unshown before the phone says why. */
private const val SLOW_OPEN_MILLIS = 10_000L

@Stable
class AppAssistant internal constructor(private val model: AppModel) {
    /** Cards, waiting counts, manager chats and the main session; null until a server is open. */
    var store by mutableStateOf<AssistantStore?>(null)
        private set

    /** Configured providers that can run the Assistant; null while loading. */
    var providers by mutableStateOf<List<ProviderInfo>?>(null)
        private set

    /** The providers could not be read. */
    var providersError by mutableStateOf(false)
        private set

    /** The Assistant's own default provider (`default_provider`), once read. */
    private var assistantDefault: String? = null
    private var openingNotice: ErrorToastMessage? = null
    private var openingAsked = 0

    /** The Assistant's sessions, read once a session is named without its provider. */
    private var sessions: List<SessionInfo>? = null
    private var sessionsSynced by mutableStateOf(false)
    private var sessionsLoading = false

    /** A branch taken from the main session, until the server's change of main arrives. */
    var promoting by mutableStateOf<String?>(null)
        private set

    /** The stream's project filter, kept on this device for the run (`assistant-filter-store`). */
    private var filter: String? = null

    private var unsubscribe: List<() -> Unit> = emptyList()

    val view: AssistantView? get() = store?.view?.value

    /**
     * `openWaitingWindow`: the one Waiting tab, on the filter asked for. A tablet gets it in a window,
     * a phone as a full-screen tab. The filter is applied again on every call, also to an open tab.
     */
    fun openWaiting(project: String? = null, kind: WaitingKind? = null, card: String? = null) {
        model.waitingPrefs.markWaitingSeen(view?.open.orEmpty())
        model.onWorkspace { store -> openWaitingIn(store, project, kind, card) }
    }

    private fun openWaitingIn(store: WorkspaceStore, project: String?, kind: WaitingKind?, card: String?): String {
        moveHiddenCopy(store, WAITING_TAB_TYPE)
        val old = store.state.value.panels.values.firstNotNullOfOrNull { p -> p.tabs.firstOrNull { it.type == WAITING_TAB_TYPE } }
        val previous = old?.metadata?.get("waitingRequest").string?.toLongOrNull() ?: 0L
        val id = store.openTab(NewTab(WAITING_TAB_TYPE, WAITING_TAB_TITLE, null, JsonObject(emptyMap()), closable = true))
        if (id.isEmpty()) return id
        store.updateTab(id) {
            it.withMetadata(
                "waitingProject" to project?.let(::JsonPrimitive),
                "waitingKind" to kind?.let { k -> JsonPrimitive(k.key) },
                "waitingCard" to card?.let(::JsonPrimitive),
                // Always newer than the last one, so the open screen sees a second request within one millisecond.
                "waitingRequest" to JsonPrimitive(maxOf(System.currentTimeMillis(), previous + 1).toString()),
            )
        }
        showInWindow(store, id, wasOpen = old != null) { bounds ->
            val w = minOf(1120.0, bounds.w - 32)
            Rect((bounds.w - w) / 2, 24.0, w, minOf(800.0, bounds.h - 48))
        }
        model.requestPhoneVisit(id)
        return id
    }

    /** The assistant_ui `open_waiting` answer. */
    internal fun openWaitingFor(args: JsonObject): JsonObject {
        val project = args["project"].string
        var id = ""
        model.waitingPrefs.markWaitingSeen(view?.open.orEmpty())
        model.onWorkspace { store -> id = openWaitingIn(store, project, WaitingKind.from(args["kind"].string), null) }
        return buildJsonObject {
            put("tabId", id)
            put("project", project)
        }
    }

    /** Starts the Assistant's store on a newly opened server. */
    fun connect(api: ApiClient, events: GlobalEvents) {
        unsubscribe.forEach { it() }
        val next = AssistantStore(api, model.scope, initialFilter = filter, onFilterChanged = { filter = it })
        store = next
        providers = null
        providersError = false
        sessions = null
        sessionsSynced = false
        promoting = null
        next.onWithdrawn = { card -> model.announceWithdrawal(next, card) }
        next.start()
        var first = true
        unsubscribe = listOf(
            events.onAssistantEvent { type, frame -> next.handleEvent(type, frame) },
            // Answering "PPM has new features" can choose Full or Ask: read it again.
            events.onFeatureIntrosChanged { _, _ -> next.refreshPermissionMode() },
            // Whatever changed while the socket was down was never delivered.
            events.onGlobalReady {
                if (first) first = false else next.refresh()
            },
        )
        model.scope.launch { loadProviders(api) }
    }

    private suspend fun loadProviders(api: ApiClient) {
        try {
            assistantDefault = try {
                api.assistantBasics().defaultProvider
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val list = api.assistantProviders()
            if (model.api === api) providers = list
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (model.api === api) {
                providers = providers ?: emptyList()
                providersError = true
            }
        }
    }

    /** A store and providers already read, in place of [connect] (tests). */
    @androidx.annotation.VisibleForTesting
    internal fun use(store: AssistantStore, providers: List<ProviderInfo>?) {
        this.store = store
        this.providers = providers
        providersError = false
    }

    /** Whether [sessionId] is a project's manager chat (the Tasks package and Chat History ask). */
    fun isManagerChat(sessionId: String?): Boolean = view?.isManagerChat(sessionId) == true

    /** An Assistant tab's chat starts once its tab names a session or a provider. */
    fun chatReady(tab: WorkspaceTab): Boolean =
        tab.type == "assistant" && (tab.metadata["sessionId"].string?.isNotEmpty() == true || tab.metadata["providerId"].string?.isNotEmpty() == true)

    /** The screen tools and the screen summary of the Assistant tab's chat. */
    fun wire(chat: ChatTab) {
        chat.uiSummary = { buildUiSummary(model.layout, model.windows?.state?.value, !model.wide) }
        val tools = AssistantScreenTools(model)
        chat.assistantUi = { request -> tools.answer(request, chat) }
    }

    // ------------------------------------------------------------------------------------------
    // The tab
    // ------------------------------------------------------------------------------------------

    /** The Assistant's tab and the panel holding it; one on screen before one in a hidden grid. */
    fun tab(): Pair<WorkspaceTab, String>? {
        val state = model.layout ?: return null
        val all = state.panels.values.flatMap { p -> p.tabs.filter { it.type == "assistant" }.map { it to p.id } }
        return all.firstOrNull { (_, pid) -> pid in state.gridPanelIds || isWindowPanelId(pid) } ?: all.firstOrNull()
    }

    /**
     * `openAssistant`: the Assistant on screen, on [sessionId] when one is named. A tablet moves a
     * newly opened tab into a window of its own, which closing closes the tab; a phone keeps it a tab.
     */
    fun open(sessionId: String? = null, providerId: String? = null) {
        // Shown on the phone too (a tapped Assistant notification), whose screen follows its own history.
        model.onWorkspace { store -> openIn(store, sessionId, providerId).takeIf { it.isNotEmpty() }?.let(model::requestPhoneVisit) }
    }

    /** `openAssistantNewSession`: the Assistant on screen on a new session with [providerId]. */
    fun openNewSession(providerId: String) {
        model.onWorkspace { store ->
            val id = openIn(store, providerId = providerId)
            if (id.isNotEmpty()) swap(id, "sessionId" to null, "providerId" to JsonPrimitive(providerId))
        }
    }

    internal fun openIn(store: WorkspaceStore, sessionId: String? = null, providerId: String? = null): String {
        // A phone's grids are per project: a copy left in another project's hidden grid moves here.
        val carried = moveHiddenCopy(store, "assistant")
        val state = store.state.value
        val wasOpen = state.panels.values.any { p -> p.tabs.any { it.type == "assistant" } }
        val keptSession = carried?.get("sessionId").string
        val metadata = buildJsonObject {
            put("projectName", ASSISTANT_PROJECT_NAME)
            (sessionId ?: keptSession)?.let { put("sessionId", it) }
            (providerId ?: carried?.get("providerId").string?.takeIf { sessionId == null })?.let { put("providerId", it) }
            if (carried != null) {
                put("permissionMode", ASSISTANT_PERMISSION_MODE)
                put("permissionModeSource", "user")
            }
        }
        val id = store.openTab(NewTab("assistant", ASSISTANT_TAB_TITLE, null, metadata, closable = true))
        if (id.isEmpty()) return id
        showInWindow(store, id, wasOpen)
        // An open Assistant was focused as it is; switching it to the requested session remounts its chat.
        val current = store.state.value.panelOf(id)?.tab(id)?.metadata
        if (wasOpen && sessionId != null && current?.get("sessionId").string != sessionId) {
            store.updateTab(id) {
                it.withMetadata(
                    "sessionId" to JsonPrimitive(sessionId),
                    "providerId" to providerId?.let(::JsonPrimitive),
                    "pendingMessage" to null,
                    "clearedFrom" to null,
                    "assistantChatEpoch" to JsonPrimitive(nextAssistantChatEpoch(current)),
                )
            }
        }
        return id
    }

    private fun moveHiddenCopy(store: WorkspaceStore, type: String): JsonObject? {
        val state = store.state.value
        var carried: JsonObject? = null
        for (panel in state.panels.values.toList()) {
            if (panel.id in state.gridPanelIds || isWindowPanelId(panel.id) || panel.id == DOCK_PANEL_ID) continue
            val stale = panel.tabs.firstOrNull { it.type == type } ?: continue
            carried = stale.metadata
            store.closeTab(stale.id, panel.id)
        }
        return carried
    }

    /** Already in a window: it comes forward. Just opened on a tablet: it moves into a window that is its home. */
    private fun showInWindow(store: WorkspaceStore, tabId: String, wasOpen: Boolean, rect: (Bounds) -> Rect = ::assistantSpawnRect) {
        val panelId = store.state.value.panelOf(tabId)?.id ?: return
        val windowId = windowIdFromPanelId(panelId)
        if (windowId != null) {
            model.windows?.focus(windowId)
            return
        }
        if (wasOpen || !model.wide) return
        val windows = model.windows ?: return
        store.popOutTab(tabId, panelId, closeTabsOnClose = true, rect = rect(windows.state.value.bounds))
    }

    /** The rail button (`toggleAssistant`): a window in front minimizes, anything else brings the Assistant forward. */
    fun toggle() {
        val windows = model.windows
        val windowId = tab()?.second?.let(::windowIdFromPanelId)
        val all = windows?.state?.value?.windows
        val win = windowId?.let { all?.get(it) }
        if (windows != null && win != null && win.state != WindowVisualState.Minimized && frontWindowId(all!!) == win.id) {
            windows.setState(win.id, WindowVisualState.Minimized)
            return
        }
        open()
    }

    /** Whether the Assistant tab sits in a floating window. */
    fun inWindow(tabId: String): Boolean = model.layout?.panelOf(tabId)?.id?.let(::isWindowPanelId) == true

    /**
     * Whether the tab is docked in a tablet's grid, where no window titlebar carries the minimize,
     * maximize and close buttons and the head must (a window has its own; a phone's tab is left by
     * its own navigation).
     */
    fun dockedInGrid(tabId: String): Boolean =
        showsDockedControls(model.layout?.panelOf(tabId)?.id, model.wide, model.windows != null)

    /** The docked head's close: the tab closes, as its × in the strip does. */
    fun closeDocked(tabId: String) = model.closeTab(tabId)

    /** The docked head's minimize: the tab becomes a window put away in the window dock. */
    fun minimizeDocked(tabId: String) = detachDocked(tabId, WindowVisualState.Minimized)

    /** The docked head's maximize: the tab becomes a maximized window, which its titlebar restores. */
    fun maximizeDocked(tabId: String) = detachDocked(tabId, WindowVisualState.Maximized)

    private fun detachDocked(tabId: String, visual: WindowVisualState) {
        val windows = model.windows ?: return
        model.onWorkspace { store ->
            if (!detachDockedAssistant(store, windows, tabId, visual)) model.actionError(TOO_MANY_WINDOWS)
        }
    }

    // ------------------------------------------------------------------------------------------
    // Which session the tab's chat runs (`useAssistantSessionChoice`)
    // ------------------------------------------------------------------------------------------

    /** A switch of the tab's chat: one metadata write, the chat made again on the session it names. */
    fun swap(tabId: String, vararg patch: Pair<String, JsonElement?>) {
        val current = model.tabMetadata(tabId)
        model.patchTabMetadata(
            tabId,
            "pendingMessage" to null,
            "clearedFrom" to null,
            "permissionMode" to JsonPrimitive(ASSISTANT_PERMISSION_MODE),
            "permissionModeSource" to JsonPrimitive("user"),
            *patch,
            "projectName" to JsonPrimitive(ASSISTANT_PROJECT_NAME),
            "assistantChatEpoch" to JsonPrimitive(nextAssistantChatEpoch(current)),
        )
    }

    /**
     * Settles which session [tab] shows, as the web's effects do: a fresh open shows the main
     * session; with none, a provider is picked for a new one; a session named without its
     * provider takes the one the list says. Called whenever the tab or the store changes.
     */
    fun settle(tab: WorkspaceTab, view: AssistantView) {
        val sessionId = tab.metadata["sessionId"].string?.takeIf { it.isNotEmpty() }
        val providerId = tab.metadata["providerId"].string?.takeIf { it.isNotEmpty() }
        val main = view.main
        if (sessionId == null && providerId == null && view.mainLoaded) {
            if (main != null) {
                swap(tab.id, "sessionId" to JsonPrimitive(main.sessionId), "providerId" to JsonPrimitive(main.providerId))
                return
            }
            val list = providers ?: return
            if (list.isEmpty()) return
            val preferred = listOf(assistantDefault, model.newChatCache.settings()?.defaultProvider)
            val pick = preferred.firstNotNullOfOrNull { id -> list.firstOrNull { it.id == id } } ?: list.first()
            model.patchTabMetadata(
                tab.id,
                "providerId" to JsonPrimitive(pick.id),
                "permissionMode" to JsonPrimitive(ASSISTANT_PERMISSION_MODE),
                "permissionModeSource" to JsonPrimitive("user"),
                "projectName" to JsonPrimitive(ASSISTANT_PROJECT_NAME),
            )
            return
        }
        if (sessionId != null && providerId == null) {
            val known = if (sessionId == main?.sessionId) main.providerId else sessions?.firstOrNull { it.id == sessionId }?.providerId
            if (known != null || sessionsSynced) {
                model.patchTabMetadata(
                    tab.id,
                    "providerId" to JsonPrimitive(known ?: "claude"),
                    "permissionMode" to JsonPrimitive(ASSISTANT_PERMISSION_MODE),
                    "permissionModeSource" to JsonPrimitive("user"),
                )
            } else {
                loadSessions()
            }
        }
        if (promoting != null && main?.sessionId == promoting) promoting = null
    }

    private fun loadSessions() {
        val api = model.api ?: return
        if (sessionsLoading) return
        sessionsLoading = true
        model.scope.launch {
            try {
                sessions = api.sessions(ASSISTANT_PROJECT_NAME).sessions
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Failed to be read: waiting longer will not make the session appear.
            } finally {
                sessionsLoading = false
                sessionsSynced = true
                tab()?.first?.let { t -> view?.let { settle(t, it) } }
            }
        }
    }

    /** The tab shows a session other than the main one (and not a branch on its way to being it). */
    fun oneOff(tab: WorkspaceTab, view: AssistantView): Boolean {
        val sessionId = tab.metadata["sessionId"].string?.takeIf { it.isNotEmpty() } ?: return false
        val main = view.main?.sessionId ?: return false
        return sessionId != main && sessionId != promoting
    }

    /** "Back to main". */
    fun backToMain(tabId: String) {
        val main = view?.main ?: return
        swap(tabId, "sessionId" to JsonPrimitive(main.sessionId), "providerId" to JsonPrimitive(main.providerId))
    }

    /**
     * Editing a message, forking or stepping through versions while on the main session moves the
     * main session along: the branch the user goes on with is the conversation, and Telegram follows.
     */
    fun followBranch(from: String?, to: String) {
        val store = store ?: return
        if (!branchTakesMain(from, to, view?.main?.sessionId)) return
        promoting = to
        model.scope.launch {
            val error = store.setMain(to)
            if (error != null) {
                if (promoting == to) promoting = null
                model.toast(ErrorToastMessage("This branch could not become the main Assistant session", error))
            }
        }
    }

    /** A fork of the Assistant's chat folds back into its tab (`handleFork`); false for any other chat. */
    internal fun takeFork(project: String, session: SessionInfo, pendingMessage: String): Boolean {
        if (!isAssistantProject(project)) return false
        val (tab, _) = tab() ?: return false
        val from = tabSessionId(tab)
        swap(
            tab.id,
            "sessionId" to JsonPrimitive(session.id),
            "providerId" to JsonPrimitive(session.providerId),
            "pendingMessage" to JsonPrimitive(pendingMessage),
        )
        followBranch(from, session.id)
        return true
    }

    /** `/clear` in the Assistant starts a new session in its own tab (`handleClear`); false for any other chat. */
    internal fun takeClear(chat: ChatTab): Boolean {
        if (!isAssistantProject(chat.project)) return false
        swap(chat.tabId, "sessionId" to null, "clearedFrom" to chat.session?.id?.let(::JsonPrimitive))
        return true
    }

    // ------------------------------------------------------------------------------------------
    // Manager chats (`open-manager-chat.ts`)
    // ------------------------------------------------------------------------------------------

    /**
     * Opens [projectName]'s manager chat [sessionId], or another chat of it ([chatTitle] and
     * [chatProvider]). A tablet shows it in a window of its own without switching project; a phone
     * switches project and opens it as a tab that remembers where the user came from. [done] hears
     * what came of it: null once it is on screen, else why not (the user has been told already).
     */
    fun openManagerChat(
        projectName: String,
        sessionId: String,
        chatTitle: String? = null,
        chatProvider: String? = null,
        done: (error: String?) -> Unit = {},
    ) {
        val title = chatTitle ?: managerChatTitle(projectName)
        val provider = chatProvider ?: MANAGER_PROVIDER_ID
        if (model.projects.none { it.name == projectName }) {
            val error = "$projectName is not a project in this PPM any more."
            model.toast(ErrorToastMessage(error))
            done(error)
            return
        }
        val windows = model.windows
        // Another chat of the project (a card's "Open chat") names itself in the back bar, not "Manager".
        if (model.wide && windows != null) openInWindow(projectName, sessionId, title, provider, done) else openOnPhone(projectName, sessionId, title, provider, chatTitle, done)
    }

    /**
     * Answers a manager's `open_for_user` on this device (`answer-user-open.ts`): a chat of its project
     * opens the way a card opens one, a file opens in the project's editor. A toast names the manager,
     * so a tab appearing by itself is never a mystery; [reply] tells the server what came of it.
     */
    fun answerUserOpen(request: UserOpenRequest, reply: (ok: Boolean, error: String?) -> Unit) {
        val project = request.projectName
        if (model.projects.none { it.name == project }) {
            reply(false, project + " is not a project in this PPM.")
            return
        }
        fun opened(what: String) {
            model.toast(ErrorToastMessage("The " + project + " manager opened " + what + ".", kind = ErrorToastMessage.Kind.INFO))
            reply(true, null)
        }
        when (request) {
            // A chat that could not open (too many windows) is a failed answer: the user was told
            // once, by the opener, and the manager hears why.
            is UserOpenRequest.Chat -> openManagerChat(project, request.sessionId, request.title, request.providerId) { error ->
                if (error == null) opened("“" + request.title + "”") else reply(false, error)
            }
            is UserOpenRequest.File -> {
                model.openFileTab(project, request.filePath)
                opened(request.filePath)
            }
        }
    }

    private fun openInWindow(projectName: String, sessionId: String, title: String, provider: String, done: (String?) -> Unit) {
        val windows = model.windows ?: return done("The window could not be opened.")
        fun refused() {
            model.toast(ErrorToastMessage(MANAGER_NO_WINDOW))
            done(MANAGER_NO_WINDOW)
        }
        model.onWorkspace { store ->
            val state = store.state.value
            for (panel in state.panels.values) {
                if (!isWindowPanelId(panel.id) || panel.tabs.none { tabSessionId(it) == sessionId }) continue
                windowIdFromPanelId(panel.id)?.let(windows::focus)
                done(null)
                return@onWorkspace
            }
            if (windows.state.value.windows.size >= MAX_WINDOWS) {
                refused()
                return@onWorkspace
            }
            val before = state.panels.values.flatMap(WorkspacePanel::tabs).map { it.id }.toSet()
            val id = store.openTab(
                NewTab(
                    type = "chat",
                    title = title,
                    projectId = null,
                    metadata = buildJsonObject {
                        put("projectName", projectName)
                        put("sessionId", sessionId)
                        put("providerId", provider)
                        put("managerWindow", true)
                    },
                ),
            )
            if (id.isEmpty()) {
                done("The chat could not be opened.")
                return@onWorkspace
            }
            // Already open in the grid: it was brought forward there, where the user put it.
            if (id in before) {
                done(null)
                return@onWorkspace
            }
            val panelId = store.state.value.panelOf(id)?.id ?: return@onWorkspace done("The chat could not be opened.")
            val ws = windows.state.value
            val rect = cascadeSpawnRect(ws.windows.values.map { it.rect }, ws.bounds, MANAGER_WINDOW_W, MANAGER_WINDOW_H)
            if (store.popOutTab(id, panelId, closeTabsOnClose = true, rect = rect) == null) refused() else done(null)
        }
    }

    private fun openOnPhone(projectName: String, sessionId: String, title: String, provider: String, returnTitle: String?, done: (String?) -> Unit) {
        val from = model.selectedProject
        // The project's tabs may take a while to come from the server: say so, and never wait in silence.
        dismissOpeningNotice()
        var shown = false
        // Only the latest tap speaks: an earlier one must not take back or replace its notice.
        val asked = ++openingAsked
        model.scope.launch {
            model.openProject(projectName) { store ->
                shown = true
                dismissOpeningNotice()
                // A phone lists only the grid's tabs: a chat in an open dock would stay unseen.
                if (!model.wide) store.setDockVisible(false)
                val id = store.openTab(
                    NewTab(
                        type = "chat",
                        title = title,
                        projectId = projectName,
                        metadata = buildJsonObject {
                            put("projectName", projectName)
                            put("sessionId", sessionId)
                            put("providerId", provider)
                        },
                    ),
                )
                if (id.isNotEmpty()) {
                    store.updateTab(id) {
                        it.withMetadata(
                            "returnTo" to buildJsonObject {
                                put("kind", "assistant")
                                put("project", if (from == null || from == projectName) kotlinx.serialization.json.JsonNull else JsonPrimitive(from))
                            },
                            "returnNote" to JsonPrimitive(true),
                            "returnTitle" to returnTitle?.let(::JsonPrimitive),
                        )
                    }
                }
                // The redesigned phone shell stays on its own tab until it is asked to move.
                if (id.isNotEmpty()) model.requestPhoneVisit(id) else model.toast(ErrorToastMessage(CHAT_NOT_OPENED))
                done(if (id.isNotEmpty()) null else CHAT_NOT_OPENED)
            }
        }
        // Not awaited above: openProject goes on to read the project's lists, which may hang as well.
        if (shown) return
        model.scope.launch {
            showOpeningNotice(ErrorToastMessage("Opening the chat…", "Loading $projectName.", kind = ErrorToastMessage.Kind.INFO, persistent = true))
            delay(SLOW_OPEN_MILLIS)
            if (shown || asked != openingAsked) return@launch
            // The user went to another project meanwhile: the pending open is dropped with it.
            if (model.selectedProject != projectName) return@launch dismissOpeningNotice()
            showOpeningNotice(
                ErrorToastMessage(
                    CHAT_NOT_OPENED,
                    "The server has not sent the tabs of $projectName yet.",
                    action = ErrorToastMessage.Action("Try again") { openOnPhone(projectName, sessionId, title, provider, returnTitle, done) },
                    persistent = true,
                ),
            )
        }
    }

    private fun showOpeningNotice(message: ErrorToastMessage) {
        dismissOpeningNotice()
        openingNotice = message
        model.toast(message)
    }

    private fun dismissOpeningNotice() {
        openingNotice?.let(model::dismissToast)
        openingNotice = null
    }

    /** "‹ Assistant": back to the project the chip was tapped in, with the Assistant on screen. */
    fun returnToAssistant(tabId: String, back: AssistantReturn) {
        model.patchTabMetadata(tabId, "returnTo" to null, "returnNote" to null, "returnTitle" to null)
        val project = back.project
        if (project != null && project != model.selectedProject) {
            model.scope.launch { model.openProject(project) { store -> openIn(store) } }
        } else {
            open()
        }
    }

    /** The one-time note folded away. */
    fun dropReturnNote(tabId: String) = model.patchTabMetadata(tabId, "returnNote" to null)

    /** "Open in project": the window goes, and the chat opens in its project's grid (`openManagerChatInProject`). */
    fun openManagerChatInProject(tab: WorkspaceTab) {
        val projectName = tab.metadata["projectName"].string ?: return
        val sessionId = tabSessionId(tab) ?: return
        val provider = tab.metadata["providerId"].string ?: MANAGER_PROVIDER_ID
        val panelId = model.layout?.panelOf(tab.id)?.id
        val windowId = panelId?.let(::windowIdFromPanelId)
        model.onWorkspace { store ->
            if (windowId != null) store.closeWindow(windowId)
        }
        if (model.projects.none { it.name == projectName }) {
            model.toast(ErrorToastMessage("$projectName is not a project in this PPM any more."))
            return
        }
        model.scope.launch {
            model.openProject(projectName) { store ->
                store.openTab(
                    NewTab(
                        type = "chat",
                        title = tab.title,
                        projectId = projectName,
                        metadata = buildJsonObject {
                            put("projectName", projectName)
                            put("sessionId", sessionId)
                            put("providerId", provider)
                        },
                    ),
                )
            }
        }
    }
}

private val holders = WeakHashMap<AppModel, AppAssistant>()

/** The PPM Assistant on this model. */
val AppModel.assistant: AppAssistant
    get() = holders.getOrPut(this) { AppAssistant(this) }

/** Whether [tab] is an Assistant tab whose chat can start (`syncChats`). */
internal fun AppModel.assistantChatReady(tab: WorkspaceTab): Boolean = assistant.chatReady(tab)

/** Opens the PPM Assistant (the palette's "PPM Assistant", the drawer tile, a deep link). */
fun AppModel.openAssistant(sessionId: String? = null, providerId: String? = null) = assistant.open(sessionId, providerId)

/**
 * Whether the head carries minimize, maximize and close: on a tablet (wide, with a window layer) and
 * only for a tab in a grid panel. A window has a titlebar with them; the bottom dock and a phone have
 * their own ways to put a tab away; a tab nobody holds has nothing to detach.
 */
internal fun showsDockedControls(panelId: String?, wide: Boolean, hasWindows: Boolean): Boolean =
    panelId != null && wide && hasWindows && !isWindowPanelId(panelId) && panelId != DOCK_PANEL_ID
