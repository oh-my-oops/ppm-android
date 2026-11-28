package dev.ohmyoops.ppm.app.ui.journal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.JournalDay
import dev.ohmyoops.ppm.client.JournalDayEntry
import dev.ohmyoops.ppm.client.journalDay
import dev.ohmyoops.ppm.client.journalDays
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.state.journal.journalChangeConcerns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/*
 * The Journal's reads (`use-journal.ts`): the days that have pages, paged back by `before`, and one
 * day's page or pages. Each re-reads when `journal:changed` names something it shows, whoever wrote
 * it (this device, another one, a chat, the daily job).
 */

internal fun errorOf(e: Exception): String = e.message?.takeIf { it.isNotBlank() } ?: "Unknown error"

/** The days with pages of one journal, newest first. */
@Stable
internal class JournalDaysState(
    private val api: ApiClient?,
    private val journal: String?,
    private val pageSize: Int,
    private val scope: CoroutineScope,
) {
    var days by mutableStateOf(emptyList<JournalDayEntry>())
        private set
    var nextBefore by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** Pages of days on screen: a refresh re-reads as many, so "Older days" is not lost. */
    private var pages = 1
    private var seq = 0

    fun load() {
        val api = api ?: return
        val journal = journal ?: return
        val mine = ++seq
        loading = true
        scope.launch {
            try {
                val r = api.journalDays(journal, null, pageSize * pages)
                if (mine != seq) return@launch
                days = r.days
                nextBefore = r.nextBefore
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == seq) error = errorOf(e)
            } finally {
                if (mine == seq) loading = false
            }
        }
    }

    fun loadOlder() {
        val api = api ?: return
        val journal = journal ?: return
        val before = nextBefore ?: return
        scope.launch {
            try {
                val r = api.journalDays(journal, before, pageSize)
                pages++
                days = days + r.days.filter { d -> days.none { it.day == d.day } }
                nextBefore = r.nextBefore
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = errorOf(e)
            }
        }
    }

    /** The days, with today on top even before it has a page. */
    fun withToday(today: String?): List<JournalDayEntry> =
        if (today != null && days.none { it.day == today }) listOf(JournalDayEntry(today)) + days else days
}

@Composable
internal fun rememberJournalDays(model: AppModel, journal: String?, pageSize: Int = 120): JournalDaysState {
    val api = model.api
    val scope = rememberCoroutineScope()
    val state = remember(api, journal, pageSize) { JournalDaysState(api, journal, pageSize, scope) }
    LaunchedEffect(state) { state.load() }
    val events = model.events
    DisposableEffect(events, state) {
        val off = events?.onJournalEvent { type, frame ->
            val project = frame["project"].string
            if (type == "journal:changed" && journal != null && project != null && journalChangeConcerns(journal, project)) state.load()
        }
        onDispose { off?.invoke() }
    }
    return state
}

/** One day of a journal: a project's page, or the All-projects summary with every project's page. */
@Stable
internal class JournalDayState(
    private val api: ApiClient?,
    private val journal: String,
    private val day: String,
    private val scope: CoroutineScope,
) {
    var data by mutableStateOf<JournalDay?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    private var seq = 0

    fun load() {
        val api = api ?: return
        val mine = ++seq
        loading = true
        scope.launch {
            try {
                val r = api.journalDay(journal, day)
                if (mine != seq) return@launch
                data = r.takeIf { it.day == day } ?: r
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (mine == seq) error = errorOf(e)
            } finally {
                if (mine == seq) loading = false
            }
        }
    }
}

@Composable
internal fun rememberJournalDay(model: AppModel, journal: String, day: String): JournalDayState {
    val api = model.api
    val scope = rememberCoroutineScope()
    val state = remember(api, journal, day) { JournalDayState(api, journal, day, scope) }
    LaunchedEffect(state) { state.load() }
    val events = model.events
    DisposableEffect(events, state) {
        val off = events?.onJournalEvent { type, frame ->
            val project = frame["project"].string
            if (type == "journal:changed" && frame["day"].string == day && project != null && journalChangeConcerns(journal, project)) state.load()
        }
        onDispose { off?.invoke() }
    }
    return state
}
