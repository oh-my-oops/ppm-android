package dev.ohmyoops.ppm.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.ohmyoops.ppm.protocol.LocatedPath
import dev.ohmyoops.ppm.protocol.isAssistantProject
import dev.ohmyoops.ppm.state.LocateVerdicts
import dev.ohmyoops.ppm.state.workspace.SourceLine

/**
 * Folder and file paths in an AI answer as links (`markdown-local-paths.tsx`): a folder opens the
 * file browser there; a text or code file of the chat's project opens in the editor; any other file
 * opens the file browser with the file selected. Nothing is a link until the server has said the
 * path exists and may be shown ([verdicts]); a missing path, PPM's own folder or a store of logins
 * and keys stays text. [open] checks again on a tap, since the disk may have changed.
 */
class LocalPathLinks(
    val verdicts: LocateVerdicts,
    /** Opens what [entry] names; [project] is the chat's (relative paths resolve against it), never the Assistant's. */
    val open: (entry: LocatedPath.Found, line: SourceLine?, project: String?) -> Unit,
)

/** None: every path stays text. */
val LocalLocalPathLinks = staticCompositionLocalOf<LocalPathLinks?> { null }

/** A path a block's text may link, from running text or an inline code span. */
internal data class PathAsk(val path: String, val line: SourceLine?)

/** The paths [text] would link: those found in its running text, and inline code spans that quote a path but no code file. */
internal fun pathAsks(text: RichText): List<PathAsk> {
    val asks = text.paths.map { PathAsk(it.path, it.line) }.toMutableList()
    for (code in text.codes) {
        val file = code.file ?: continue
        // A code file's name keeps the older rule: clickable at once, with the palette as the fallback.
        if (FileTargets.inlineCode(file) != null) continue
        LocalPathDetect.inlineCodePath(file)?.let { asks += PathAsk(it.path, it.line) }
    }
    return asks
}

/**
 * The checked answers for [text]'s paths, asked for once the message has finished streaming and
 * read from the shared cache: the path → its answer, only for those the server let through.
 */
@Composable
internal fun checkedPaths(text: RichText): Map<String, LocatedPath.Found> {
    val links = LocalLocalPathLinks.current ?: return emptyMap()
    val asks = remember(text) { pathAsks(text) }
    if (asks.isEmpty()) return emptyMap()
    val streaming = LocalMarkdownStreaming.current
    val project = LocalAgentSessionOpener.current?.identity?.projectName?.takeIf { it.isNotEmpty() && !isAssistantProject(it) }
    LaunchedEffect(asks, project, streaming, links) {
        if (!streaming) for (ask in asks) links.verdicts.request(ask.path, project)
    }
    val held by links.verdicts.verdicts.collectAsState()
    return remember(asks, held, project) {
        asks.mapNotNull { ask -> (held[LocateVerdicts.key(project, ask.path)]?.entry as? LocatedPath.Found)?.let { ask.path to it } }.toMap()
    }
}
