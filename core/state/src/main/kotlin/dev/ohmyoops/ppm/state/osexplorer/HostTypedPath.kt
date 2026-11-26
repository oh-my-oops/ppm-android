package dev.ohmyoops.ppm.state.osexplorer

import dev.ohmyoops.ppm.client.FsStat
import dev.ohmyoops.ppm.client.PpmError
import kotlinx.coroutines.CancellationException

/**
 * Splitting a host path for the few places that need its parent or a comparison without asking
 * the server (`host-path-parts.ts`). The host may be Windows while the device is not, so the
 * separator is read off the path itself.
 */
object HostPaths {
    private val WINDOWS = Regex("""^[A-Za-z]:[\\/]""")
    private val DRIVE = Regex("""^[A-Za-z]:$""")
    private val DRIVE_ROOT = Regex("""^[A-Za-z]:[\\/]$""")

    fun isWindows(p: String) = WINDOWS.containsMatchIn(p) || '\\' in p
    fun sepOf(p: String) = if (isWindows(p)) "\\" else "/"

    /** Windows paths compare without case; POSIX ones exactly. */
    fun same(a: String, b: String) = if (isWindows(a) || isWindows(b)) a.equals(b, ignoreCase = true) else a == b

    /** [p] without trailing separators, keeping a root (`/`, `C:\`) whole. */
    fun trimEnd(p: String): String {
        val trimmed = p.trimEnd('/', '\\')
        if (trimmed.isEmpty()) return "/"
        return if (DRIVE.matches(trimmed)) trimmed + sepOf(p) else trimmed
    }

    /** The folder holding [p], or null for a root. */
    fun parentOf(p: String): String? {
        val path = trimEnd(p)
        if (DRIVE_ROOT.matches(path)) return null
        val index = maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\'))
        if (index < 0) return null
        val parent = path.substring(0, index)
        if (parent.isEmpty()) return if (path == "/") null else "/"
        return if (DRIVE.matches(parent)) parent + sepOf(path) else parent
    }
}

/** Where a typed path goes (`useTypedPath`): a folder, or a file's folder with the file selected; else why not. */
sealed interface TypedPathResult {
    data class Go(val dir: String, val select: String? = null) : TypedPathResult

    data class Refused(val message: String) : TypedPathResult
}

private val ABSOLUTE = Regex("""^(?:[A-Za-z]:[\\/]|[\\/]|~(?:[\\/]|$))""")

/** How many links in a row are followed before giving up (a cycle, or a very long chain). */
private const val MAX_LINK_HOPS = 8

/** [raw] as the server should read it: a relative path is taken from the folder on screen. */
fun typedPathTarget(raw: String, currentDir: String): String {
    if (ABSOLUTE.containsMatchIn(raw) || currentDir.isEmpty()) return raw
    return currentDir.trimEnd('/', '\\') + HostPaths.sepOf(currentDir) + raw.removePrefix("./").removePrefix(".\\")
}

/** Plain words for why a typed path cannot be opened (`typedPathError`). */
fun typedPathError(raw: String, error: Exception): String {
    val code = (error as? PpmError.Server)?.code
    return when (code) {
        "ENOENT" -> "No folder or file at $raw."
        // Both a path off this machine's drives and PPM's own folder answer EDENIED.
        "EDENIED", "EPROTECTED" -> "PPM does not open $raw."
        "EACCES", "EPERM" -> "PPM is not allowed to read $raw."
        else -> error.message?.takeIf { it.isNotEmpty() }?.let { "$raw: $it" } ?: "PPM could not open $raw."
    }
}

/**
 * A path the user typed or pasted into the explorer's path field (`useTypedPath`): a folder opens;
 * a file opens its folder with the file selected; a link is followed to what it names, one hop at a
 * time through [stat]; a relative path is read from [currentDir]; anything else says why.
 */
suspend fun resolveTypedPath(input: String, currentDir: String, stat: suspend (String) -> FsStat): TypedPathResult {
    val raw = input.trim()
    if (raw.isEmpty()) return TypedPathResult.Refused("Type a folder or file path.")
    return try {
        val first = stat(typedPathTarget(raw, currentDir))
        var entry = first
        var hop = 0
        while (entry.kind == "symlink" && !entry.target.isNullOrEmpty() && hop < MAX_LINK_HOPS) {
            val target = entry.target!!
            entry = stat(if (ABSOLUTE.containsMatchIn(target)) target else typedPathTarget(target, HostPaths.parentOf(entry.path) ?: ""))
            hop++
        }
        // The path as typed: a link stays a link, as its folder lists it.
        when (entry.kind) {
            "file" -> HostPaths.parentOf(first.path)?.let { TypedPathResult.Go(it, first.path) } ?: TypedPathResult.Refused("PPM could not open $raw.")
            "directory" -> TypedPathResult.Go(first.path)
            else -> TypedPathResult.Refused("$raw is not a folder or a file PPM can open.")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        TypedPathResult.Refused(typedPathError(raw, e))
    }
}

/**
 * Labels for the places list (`place-labels.ts`): a place is labelled by its folder's name, and
 * when two different folders share one (Quick Access pins both `D:\Projects` and
 * `C:\Users\<you>\Projects`) each name is followed by where that folder sits (`Projects · D:`,
 * `Projects · ~`). The same folder listed twice is one place, kept once at its first position.
 */
object HostPlaceLabels {
    private val DRIVE_ROOT = Regex("""^([A-Za-z]:)[\\/]$""")

    /** Where a folder sits, short: `~` for the home folder, `~\x` inside it, `D:` for a drive root. */
    fun locationHint(path: String, home: String?): String {
        val parent = HostPaths.parentOf(path) ?: return HostPaths.trimEnd(path)
        if (home != null) {
            val h = HostPaths.trimEnd(home)
            if (HostPaths.same(parent, h)) return "~"
            val sep = HostPaths.sepOf(parent)
            val prefix = if (h.endsWith(sep)) h else h + sep
            if (parent.length > prefix.length && HostPaths.same(parent.substring(0, prefix.length), prefix)) return "~" + sep + parent.substring(prefix.length)
        }
        return parent.replace(DRIVE_ROOT, "$1")
    }

    /** [places] once each, paired with its label. */
    fun <T> label(places: List<T>, home: String?, name: (T) -> String, path: (T) -> String): List<Pair<T, String>> {
        val unique = ArrayList<T>()
        for (place in places) if (unique.none { HostPaths.same(path(it), path(place)) }) unique += place
        val count = unique.groupingBy { name(it).lowercase() }.eachCount()
        return unique.map { place ->
            place to if ((count[name(place).lowercase()] ?: 0) > 1) name(place) + " · " + locationHint(path(place), home) else name(place)
        }
    }

    /** Label by path for PPM's pins and the host's own pinned folders, judged as one list (`placeLabelMap`). */
    fun byPath(pins: List<dev.ohmyoops.ppm.protocol.HostPlace>, host: dev.ohmyoops.ppm.protocol.HostFilesystem?): Map<String, String> =
        label(pins + host?.pinned.orEmpty(), host?.home, { it.name }, { it.path }).associate { (place, text) -> place.path to text }
}

/**
 * Goes where a typed path leads (`useTypedPath`'s submit): the folder, or a file's folder with the
 * file selected once listed. Answers the words to show when it cannot, or null when it went.
 */
suspend fun ExplorerSession.goTyped(input: String, stat: suspend (String) -> FsStat): String? =
    when (val result = resolveTypedPath(input, state.value.path, stat)) {
        is TypedPathResult.Refused -> result.message
        is TypedPathResult.Go -> {
            go(result.dir)
            // `go` clears the selection; set after, it stays, in the row's own spelling once listed.
            result.select?.let(::selectWhenListed)
            null
        }
    }
