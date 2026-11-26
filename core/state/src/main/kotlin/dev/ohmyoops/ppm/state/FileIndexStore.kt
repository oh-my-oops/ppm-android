package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.fileIndex
import dev.ohmyoops.ppm.client.searchFileIndex
import dev.ohmyoops.ppm.protocol.FileEntry
import dev.ohmyoops.ppm.protocol.FileIndexAnswer
import dev.ohmyoops.ppm.protocol.jsLowercase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * A file row's two halves (`splitFilePath` in `file-picker.tsx`): the basename (with a trailing
 * `/` for a directory) and the parent directory holding it (`""` at the project root).
 */
data class SplitFilePath(val name: String, val dir: String)

fun splitFilePath(path: String, isDirectory: Boolean): SplitFilePath {
    val trimmed = path.trimEnd('/', '\\')
    val cut = maxOf(trimmed.lastIndexOf('/'), trimmed.lastIndexOf('\\'))
    val name = trimmed.substring(cut + 1) + if (isDirectory) "/" else ""
    val dir = if (cut >= 0) trimmed.substring(0, cut + 1) else ""
    return SplitFilePath(name = name, dir = dir)
}

/**
 * What the `@` picker lists (`matches` and `filtered` in `file-picker.tsx`): [totalCount] counts
 * every matching entry for the header (`"N matches"`), while [items] holds the first fifty.
 * Compared by UTF-16 unit, as JavaScript's `includes` compares.
 */
class FilePickerList(entries: List<FileEntry>, val query: String) {
    val items: List<FileEntry>
    val totalCount: Int

    init {
        if (query.isEmpty()) {
            items = entries.take(LIMIT)
            totalCount = entries.size
        } else {
            val needle = jsLowercase(query)
            val found = ArrayList<FileEntry>(minOf(entries.size, LIMIT))
            var count = 0
            for (entry in entries) {
                if (jsLowercase(entry.path).contains(needle) || jsLowercase(entry.name).contains(needle)) {
                    count++
                    if (found.size < LIMIT) found += entry
                }
            }
            items = found
            totalCount = count
        }
    }

    /** ArrowUp (-1) or ArrowDown (+1) from [index], round from either end. */
    fun step(index: Int, delta: Int): Int = stepRound(index, delta, items.size)

    companion object {
        const val LIMIT = 50
    }
}

/**
 * The open project's flat file list (the index half of the web's file-store): read when something
 * is about to show it, kept while files change, marked stale by a change and read again only when
 * next shown — on a large project it is a download of megabytes. One project at a time, as the app
 * has one open. Driven from one thread, as every controller here is.
 */
class FileIndexStore(private val api: ApiClient, private val scope: CoroutineScope) {
    enum class Status { IDLE, LOADING, READY, FAILED }

    data class State(
        /** The project the list is of, or is being read for. */
        val project: String? = null,
        val entries: List<FileEntry> = emptyList(),
        val status: Status = Status.IDLE,
        /** Files changed since the list was read: it stays, and is read again before it is next shown. */
        val stale: Boolean = false,
        /** The list is too long to send: it is searched on the server ([searchRemote]). */
        val remote: Boolean = false,
        /** Moves each time a list lands, so a search on the server asks again. */
        val revision: Int = 0,
        /**
         * The server stopped listing the project at its entry cap: how many entries it kept, or null
         * (`indexTruncatedAt`). Files past the cap are in neither the palette nor search, and the palette says so.
         */
        val truncatedAt: Int? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Moves whenever the list is dropped or replaced, so an answer still on its way cannot refill it. */
    private var epoch = 0

    /** Counts changes, so an answer can tell whether one arrived while it was read. */
    private var changes = 0
    private var loading: Job? = null

    /** Pickers showing the list now. Only while one is open does a rebuild cost a download. */
    private var readers = 0

    /** Reads [project]'s list; a read already on its way for it is joined rather than repeated. A list on screen stays there while its replacement is read. */
    fun load(project: String): Job {
        loading?.takeIf { it.isActive && _state.value.project == project }?.let { return it }
        val epoch = ++epoch
        val changesSeen = changes
        val current = _state.value
        if (current.project != project) {
            _state.value = State(project = project, status = Status.LOADING, revision = current.revision)
        } else if (current.status != Status.READY) {
            _state.value = current.copy(status = Status.LOADING)
        }
        val job = scope.launch {
            val answer = try {
                api.fileIndex(project, REMOTE_FROM)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // A failed refresh keeps the list it was replacing; only a first read reports it.
                if (epoch == this@FileIndexStore.epoch && _state.value.status != Status.READY) {
                    _state.value = _state.value.copy(status = Status.FAILED)
                }
                return@launch
            }
            if (epoch != this@FileIndexStore.epoch) return@launch
            val state = _state.value
            _state.value = when (answer) {
                is FileIndexAnswer.Entries -> state.copy(entries = answer.entries, remote = false, truncatedAt = null)
                is FileIndexAnswer.TooLarge -> state.copy(entries = emptyList(), remote = true, truncatedAt = answer.count.takeIf { answer.truncated })
            }.copy(status = Status.READY, revision = state.revision + 1, stale = changes != changesSeen)
        }
        loading = job
        return job
    }

    /** Reads the list if it is missing, failed or stale: for a view about to show it. */
    fun ensure(project: String) {
        val state = _state.value
        if (state.project == project && state.status == Status.READY && !state.stale) return
        load(project)
    }

    /** For a view showing the list for as long as it is open: [ensure], and a rebuild on the server is read at once until the returned close is called. */
    fun openReader(project: String): () -> Unit {
        readers++
        ensure(project)
        var open = true
        return {
            if (open) {
                open = false
                readers--
            }
        }
    }

    /** `files:index-changed`: the server rebuilt [project]'s list and it names other paths. */
    fun rebuilt(project: String) {
        markStale(project)
        if (readers == 0 || project != _state.value.project) return
        // A read already on its way may carry the list from before the rebuild: it lands stale.
        val running = loading?.takeIf { it.isActive }
        if (running == null) {
            load(project)
            return
        }
        scope.launch {
            running.join()
            if (readers > 0 && project == _state.value.project) ensure(project)
        }
    }

    /** `file:changed`: keep the list, but read it again before it is next shown. */
    fun markStale(project: String) {
        if (project != _state.value.project) return
        changes++
        if (!_state.value.stale) _state.value = _state.value.copy(stale = true)
    }

    /** Another project was opened: its list is not this one. */
    fun reset() {
        epoch++
        loading = null
        _state.value = State(revision = _state.value.revision)
    }

    /**
     * The best entries for [query] from the server, for a list too long to hold; null when the search failed, so what is shown stays.
     * The `@` picker lists folders too ([directories], `kind=all`); the command palette's files do not.
     */
    suspend fun searchRemote(query: String, directories: Boolean = true): List<FileEntry>? {
        val state = _state.value
        val project = state.project ?: return null
        if (!state.remote) return null
        return try {
            api.searchFileIndex(project, query, directories = directories, limit = REMOTE_LIMIT)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        /** From this many entries the list is searched on the server (`REMOTE_FILE_SEARCH_FROM_ENTRIES`). */
        const val REMOTE_FROM = 50_000

        /** How many entries a search on the server answers (`REMOTE_FILE_SEARCH_LIMIT`). */
        const val REMOTE_LIMIT = 100
    }
}
