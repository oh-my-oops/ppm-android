package dev.ohmyoops.ppm.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.client.journalToday
import dev.ohmyoops.ppm.state.journal.JOURNAL_ALL
import dev.ohmyoops.ppm.state.journal.journalTabTitle
import dev.ohmyoops.ppm.state.journal.parseJournalChatLink
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.WeakHashMap

/**
 * The Journal on this model (`journal-view-store.ts`, `open-journal.ts`, `useJournalToday`): which
 * journal the sidebar section shows (this project's or all projects'), the day a caller asked a
 * journal tab to show, today on the server's calendar, and the opener every way into a journal
 * goes through. Main thread only, as the model is.
 */
@Stable
class AppJournal internal constructor(private val model: AppModel) {
    /** "project" or "all": the sidebar section's journal, kept on this device. */
    var scope by mutableStateOf("project")
        private set

    /** The day each journal (a project name or `all`) was asked to show, until its tab takes it. */
    val requested = mutableStateMapOf<String, String>()

    /** Today on the server's calendar; null until read (the list still shows the days with pages). */
    var today by mutableStateOf<String?>(null)
        private set

    private var todayAt = 0L
    private var todayFrom: ApiClient? = null
    private var todayReading = false
    private var prefs: KeyValueStore? = null

    /** Reads this device's scope once, from [store]. */
    fun attachPrefs(store: KeyValueStore) {
        if (prefs != null) return
        prefs = store
        store.get(SCOPE_KEY)?.takeIf { it == "all" || it == "project" }?.let { scope = it }
    }

    fun pickScope(value: String) {
        scope = value
        prefs?.put(SCOPE_KEY, value)
    }

    /** The journal the sidebar shows: all projects', or the open project's when there is one. */
    fun sidebarJournal(activeProject: String?): String = if (scope == "all" || activeProject == null) JOURNAL_ALL else activeProject

    /** Reads today again when it is unknown, an hour old, or from another server. */
    fun ensureToday() {
        val api = model.api ?: return
        val fresh = today != null && todayFrom === api && System.currentTimeMillis() - todayAt < 3_600_000L
        if (fresh || todayReading) return
        todayReading = true
        model.scope.launch {
            try {
                val day = api.journalToday()
                if (model.api === api) {
                    today = day
                    todayAt = System.currentTimeMillis()
                    todayFrom = api
                }
            } catch (_: Exception) {
                // An older server has no journal: the list shows the days it has, or nothing.
            } finally {
                todayReading = false
            }
        }
    }

    /** The day asked for [journal], taken once by its tab. */
    fun take(journal: String): String? = requested.remove(journal)

    /**
     * Opens [project]'s journal (or all projects', [JOURNAL_ALL]) as a tab, on [day] when one is
     * named (`openJournal`). One tab per journal: opening it again focuses it and moves it to the day.
     */
    fun open(project: String, day: String? = null) {
        if (day != null) requested[project] = day
        model.openWorkspaceTab(
            type = "journal",
            title = journalTabTitle(project),
            metadata = buildJsonObject { put("journalProject", project) },
            projectId = model.selectedProject ?: (if (project == JOURNAL_ALL) null else project),
        )
    }

    /**
     * A chat link of a page (`/project/<name>/chat/<provider>/<id>`) opens the chat here; true when
     * [href] was one (`JournalPageBody`).
     */
    fun openChatLink(href: String): Boolean {
        val chat = parseJournalChatLink(href) ?: return false
        if (model.projects.none { it.name == chat.project }) {
            model.toast(ErrorToastMessage("${chat.project} is not a project in this PPM any more."))
            return true
        }
        model.openLinkedSession(chat.project, chat.sessionId, chat.providerId, "")
        return true
    }

    private companion object {
        const val SCOPE_KEY = "ppm.journal.scope"
    }
}

private val holders = WeakHashMap<AppModel, AppJournal>()

/** The Journal's state on this model. */
val AppModel.journal: AppJournal
    get() = holders.getOrPut(this) { AppJournal(this) }
