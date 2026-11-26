package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.LocatedPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * The server's answers about the paths drawn in AI answers (`file-browser-locate.ts`): nothing is
 * a link until `POST /api/fs/locate` said the path exists and may be shown. Asks wait
 * [BATCH_DELAY_MS] to go out together, one request per project, and an answer is trusted for
 * [TTL_MS], so a finished message costs one round trip and a redraw none. A failed ask leaves the
 * path as text, and a later draw may ask again. Driven from one thread, as every controller here is.
 */
class LocateVerdicts(
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    private val locate: suspend (paths: List<String>, project: String?) -> List<LocatedPath>,
) {
    data class Held(val entry: LocatedPath, val at: Long)

    private val _verdicts = MutableStateFlow<Map<String, Held>>(emptyMap())

    /** The answers held, keyed by [key]. */
    val verdicts: StateFlow<Map<String, Held>> = _verdicts.asStateFlow()

    private val queued = LinkedHashMap<String, Pair<String?, String>>()
    private val inFlight = HashSet<String>()
    private var timer: Job? = null

    /** Queues [path] to be checked unless a fresh answer is held or on its way. */
    fun request(path: String, project: String?) {
        val key = key(project, path)
        val held = _verdicts.value[key]
        if ((held != null && now() - held.at < TTL_MS) || key in inFlight || key in queued) return
        queued[key] = project to path
        if (timer?.isActive != true) timer = scope.launch {
            delay(BATCH_DELAY_MS)
            flush()
        }
    }

    /** The held answer for [path], or null while none is. */
    fun verdict(path: String, project: String?): LocatedPath? = _verdicts.value[key(project, path)]?.entry

    private suspend fun flush() {
        timer = null
        val byProject = LinkedHashMap<String?, MutableList<String>>()
        for ((key, asked) in queued) {
            inFlight += key
            byProject.getOrPut(asked.first) { mutableListOf() } += asked.second
        }
        queued.clear()
        for ((project, paths) in byProject) {
            try {
                val results = locate(paths, project)
                val at = now()
                // Answers past their time are dropped here, so a long session does not keep every path it ever drew.
                val next = _verdicts.value.filterValues { at - it.at < TTL_MS }.toMutableMap()
                for (entry in results) next[key(project, entry.input)] = Held(entry, at)
                _verdicts.value = next
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No answer means no link.
            } finally {
                for (path in paths) inFlight -= key(project, path)
            }
        }
    }

    companion object {
        /** How long an answer is trusted for drawing a link. */
        const val TTL_MS = 5 * 60_000L

        /** How long asks wait to be sent together. */
        const val BATCH_DELAY_MS = 30L

        fun key(project: String?, path: String) = "${project.orEmpty()}\u0000$path"
    }
}
