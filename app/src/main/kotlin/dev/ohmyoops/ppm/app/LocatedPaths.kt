package dev.ohmyoops.ppm.app

import dev.ohmyoops.ppm.chat.FileTargets
import dev.ohmyoops.ppm.chat.LocalPathLinks
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.fsLocate
import dev.ohmyoops.ppm.protocol.LocatedPath
import dev.ohmyoops.ppm.state.LocateVerdicts
import dev.ohmyoops.ppm.state.workspace.SourceLine
import dev.ohmyoops.ppm.state.workspace.relativeProjectPath
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The paths in AI answers as links (`markdown-local-paths.tsx`, `file-browser-locate.ts`), over
 * [api]: one shared cache of the server's answers, and what a tap does.
 */
internal fun AppModel.localPathLinks(api: ApiClient): LocalPathLinks =
    LocalPathLinks(LocateVerdicts(scope) { paths, project -> api.fsLocate(paths, project) }) { entry, line, project ->
        openLocatedPath(api, entry, line, project)
    }

/**
 * A checked path tapped (`useOpenChecked`): a text or code file of the chat's [project] opens in
 * the editor, as an explicit file link does; anything else opens the file browser, checked again
 * first since the disk may have changed since the link was drawn.
 */
internal fun AppModel.openLocatedPath(api: ApiClient, entry: LocatedPath.Found, line: SourceLine?, project: String?) {
    val root = project?.let { name -> projects.firstOrNull { it.name == name }?.path }
    if (project != null && locatedPathOpensInEditor(entry, root)) {
        openFileOrSearch(project, entry.select!!, line)
        return
    }
    scope.launch { openFileBrowserAt(api, if (entry.folder) entry.dir else entry.select ?: entry.dir) }
}

/** Whether a checked path opens in the editor (`opensInEditor`): a text or code file inside the chat's project folder [root]. */
internal fun locatedPathOpensInEditor(entry: LocatedPath.Found, root: String?): Boolean {
    val select = entry.select ?: return false
    if (entry.folder || root.isNullOrEmpty()) return false
    return relativeProjectPath(root, select) != null && FileTargets.opensInEditor(select)
}

/**
 * Opens the file browser at [path] (`openFileBrowserAt`): a folder, or a file's folder with the
 * file selected, after the server has checked it. What went wrong is a toast.
 */
internal suspend fun AppModel.openFileBrowserAt(api: ApiClient, path: String) {
    val entry = try {
        api.fsLocate(listOf(path)).firstOrNull()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        toast(ErrorToastMessage(e.message ?: "PPM could not check that path."))
        return
    }
    when (entry) {
        is LocatedPath.Found -> openExplorer(entry.dir, entry.select)
        is LocatedPath.Refused -> toast(ErrorToastMessage(entry.error))
        null -> toast(ErrorToastMessage("PPM could not open $path."))
    }
}
