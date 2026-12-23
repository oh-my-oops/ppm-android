package dev.ohmyoops.ppm.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.chat.CodeBlockHost
import dev.ohmyoops.ppm.chat.ShellCodeActions
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.ShellRunResult
import dev.ohmyoops.ppm.client.runShellCommand
import dev.ohmyoops.ppm.protocol.isAssistantProject

/**
 * What a chat's shell code blocks may do (`canRun`): nothing in minimal mode, without a project,
 * or in the PPM Assistant's chat (`assistantContent`); otherwise Run and Run in terminal.
 */
internal fun shellCodeActions(
    project: String?,
    minimalMode: Boolean,
    runInTerminal: (String) -> Unit,
    run: suspend (String) -> ShellRunResult,
): ShellCodeActions? =
    if (minimalMode || project.isNullOrEmpty() || isAssistantProject(project)) null else ShellCodeActions(runInTerminal, run)

/** [shellCodeActions] for a chat of [project], as ChatPane and the phone's chat provide it. */
@Composable
internal fun rememberShellCodeActions(model: AppModel, project: String): ShellCodeActions? {
    val minimal = model.info?.minimalMode == true
    return remember(model, project, minimal) {
        shellCodeActions(
            project,
            minimal,
            runInTerminal = { command -> model.runInTerminal(command, project) },
            run = { command -> (model.api ?: throw PpmError.Unreachable("Not connected.")).runShellCommand(project, command) },
        )
    }
}

/** What the code blocks of the chat in [tabId] need to know of it: the Assistant's opens no file. */
@Composable
internal fun rememberCodeBlockHost(tabId: String, project: String): CodeBlockHost =
    remember(tabId, project) { CodeBlockHost(tabId, files = !isAssistantProject(project)) }
