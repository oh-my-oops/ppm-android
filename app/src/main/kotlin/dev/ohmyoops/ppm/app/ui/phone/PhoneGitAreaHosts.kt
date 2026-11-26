package dev.ohmyoops.ppm.app.ui.phone

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.app.ui.HistoryByDay
import dev.ohmyoops.ppm.app.ui.PhoneSessionHistoryList
import dev.ohmyoops.ppm.app.ui.TerminalBody
import dev.ohmyoops.ppm.app.ui.TerminalMobileToolbar
import dev.ohmyoops.ppm.app.ui.database.DatabaseQueryTabBody
import dev.ohmyoops.ppm.app.ui.database.DatabaseSidebarPane
import dev.ohmyoops.ppm.app.ui.database.DatabaseTableTabBody
import dev.ohmyoops.ppm.app.ui.database.DbSqlObjectTabBody
import dev.ohmyoops.ppm.app.ui.database.SqliteViewerTabBody
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneAttachSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneChangedFileItem
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneChatScreen
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneModelEffortSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneModelOption
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneModesSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneProviderOption
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneSessionChangesSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneSessionInfoData
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneSessionInfoSheet
import dev.ohmyoops.ppm.app.ui.phone.files.PhoneDiffScreen
import dev.ohmyoops.ppm.app.ui.phone.files.PhoneFileTabScreen
import dev.ohmyoops.ppm.app.ui.phone.files.PhoneFilesTreeScreen
import dev.ohmyoops.ppm.app.ui.phone.git.PhoneGitDiffTabHost
import dev.ohmyoops.ppm.app.ui.phone.git.PhoneGitTabBodyHost
import dev.ohmyoops.ppm.app.ui.phone.git.isPhoneGitTabBody
import dev.ohmyoops.ppm.app.ui.phone.git.rememberPhoneGitTabActions
import dev.ohmyoops.ppm.app.ui.phone.git.PhoneSourceControlScreen
import dev.ohmyoops.ppm.client.gitStageHunks
import dev.ohmyoops.ppm.client.gitUnstageHunks
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneSettingsScreen
import dev.ohmyoops.ppm.app.ui.phone.settings.resolvePhoneSettingsRoute
import dev.ohmyoops.ppm.app.ui.phone.terminal.PhoneTerminalActionsSheet
import dev.ohmyoops.ppm.app.ui.phone.terminal.PhoneTerminalStatusBar
import dev.ohmyoops.ppm.app.ui.phone.terminal.resolvePhoneTerminalTab
import dev.ohmyoops.ppm.app.ui.phone.tools.PhoneCloudShareSheet
import dev.ohmyoops.ppm.app.ui.phone.tools.PhoneCloudShareState
import dev.ohmyoops.ppm.app.ui.phone.tools.PhoneLogsScreen
import dev.ohmyoops.ppm.app.ui.phone.tools.PhoneLogsState
import dev.ohmyoops.ppm.app.ui.phone.tools.PhoneMonitorState
import dev.ohmyoops.ppm.app.ui.phone.tools.PhoneMonitorTab
import dev.ohmyoops.ppm.app.ui.phone.tools.PhonePortForwardingScreen
import dev.ohmyoops.ppm.app.ui.phone.tools.PhonePortForwardingState
import dev.ohmyoops.ppm.app.ui.phone.tools.PhoneSchedulesScreen
import dev.ohmyoops.ppm.app.ui.phone.tools.PhoneSchedulesState
import dev.ohmyoops.ppm.app.ui.phone.tools.PhoneSystemMonitorScreen
import dev.ohmyoops.ppm.app.ui.projects.ProjectSwitcherSheet
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.client.gitCommitMessage
import dev.ohmyoops.ppm.client.namedTunnelStatus
import dev.ohmyoops.ppm.client.queryLogs
import dev.ohmyoops.ppm.client.schedulesList
import dev.ohmyoops.ppm.client.schedulesRunNow
import dev.ohmyoops.ppm.client.schedulesUpdate
import dev.ohmyoops.ppm.client.tunnelStart
import dev.ohmyoops.ppm.client.tunnelStop
import dev.ohmyoops.ppm.client.tunnelsList
import dev.ohmyoops.ppm.client.tunnelsTransports
import dev.ohmyoops.ppm.design.kit.Sheet
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.state.Effort
import dev.ohmyoops.ppm.state.ModelNames
import dev.ohmyoops.ppm.protocol.ProviderInfo
import dev.ohmyoops.ppm.state.PermissionMode
import dev.ohmyoops.ppm.state.logs.LogEntry
import dev.ohmyoops.ppm.state.logs.LogFilter
import dev.ohmyoops.ppm.state.logs.LogQueryResult
import dev.ohmyoops.ppm.state.logs.logsQueryPairs
import dev.ohmyoops.ppm.state.logs.rangeStart
import dev.ohmyoops.ppm.state.settings.parseSchedulesList
import dev.ohmyoops.ppm.state.terminal.TerminalState
import dev.ohmyoops.ppm.state.tunnels.NamedTunnelStatus
import dev.ohmyoops.ppm.state.tunnels.TailscaleAvailability
import dev.ohmyoops.ppm.state.tunnels.TunnelEntry
import dev.ohmyoops.ppm.state.tunnels.TunnelsModel
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

@Composable
internal fun PhoneSourceControlAreaHost(
    model: AppModel,
    tab: WorkspaceTab?,
    nav: PhoneNav,
) {
    if (tab != null && tab.type == "git-diff") {
        PhoneGitDiffTabHost(
            model = model,
            tab = tab,
            onOpenFile = { project, path ->
                model.openFileTab(project, path)
                model.activeTabId?.let(nav::visitTab)
            },
        )
        return
    }
    // Resolving a conflict, Review changes, Branch review, the commit list and the Git Graph: the
    // tablet's own tab body, full screen (`TabBody`), as the web below `md` shows each of them.
    if (tab != null && isPhoneGitTabBody(tab)) {
        PhoneGitTabBodyHost(model = model, tab = tab)
        return
    }

    val project = model.selectedProject.orEmpty()
    val initialStatus = model.gitBranches[project]
    val initialChanges = model.cachedGitChanges(project)
        ?: model.gitChangesCache[model.gitChangesKey(project, null)]

    // While this screen is up it is what reads the project's changes, as the old panel was: watchGit
    // stands down, and the drawer badge, the tree's letters and the chat's changes chip follow its reads.
    DisposableEffect(model, project) {
        if (project.isNotEmpty()) model.onGitStatusPanelMounted(project)
        onDispose { if (project.isNotEmpty()) model.onGitStatusPanelUnmounted(project) }
    }
    LaunchedEffect(model.api, project) {
        if (project.isNotEmpty()) model.loadGitRepos(project)
    }
    val refreshEvents = remember(model, project) { phoneGitRefreshEvents(model, project) }
    val repo = dev.ohmyoops.ppm.state.git.GitRepoScope.resolveRepo(model.gitDiscovery[project], model.gitChosenRepoPath[project])
    val linesTarget = remember(project) { mutableStateOf<Pair<dev.ohmyoops.ppm.state.git.FileChange, String>?>(null) }
    val tabActions = rememberPhoneGitTabActions(model, project, repo, nav, onPickLines = { change, scope -> linesTarget.value = change to scope })

    PhoneSourceControlScreen(
        projectName = project,
        api = model.api,
        initialStatus = initialStatus,
        initialChanges = initialChanges,
        aiAvailable = model.info?.minimalMode != true,
        onWriteWithAi = { repo ->
            model.api?.gitCommitMessage(project, repo)
        },
        onOpenFile = { path ->
            if (project.isNotEmpty()) {
                model.openFileTab(project, path)
                model.activeTabId?.let(nav::visitTab)
            }
        },
        onDrawerClick = { nav.openDrawer() },
        onTitleClick = { nav.pushSheet(SheetKey.TabSwitcher) },
        refreshEvents = refreshEvents,
        onChangesLoaded = { repo, changes -> model.applyGitChanges(project, repo, changes) },
        commitDrafts = model.commitDrafts,
        chosenRepoPath = model.gitChosenRepoPath[project],
        onRepoChosen = { repo -> model.chooseGitRepo(project, repo.path) },
        onStageHunks = { change, hunks ->
            val client = model.api ?: error("Not connected")
            val repo = dev.ohmyoops.ppm.state.git.GitRepoScope.resolveRepo(model.gitDiscovery[project], model.gitChosenRepoPath[project])
            val items = hunks.map { dev.ohmyoops.ppm.client.HunkSelectionItem(hunk = it.index, id = it.id) }
            if (change.isStaged) {
                client.gitUnstageHunks(project, change.path, items, repo)
            } else {
                client.gitStageHunks(project, change.path, items, repo)
            }
        },
        tabActions = tabActions,
        onNotice = { text -> model.toast(dev.ohmyoops.ppm.app.ErrorToastMessage(text, kind = dev.ohmyoops.ppm.app.ErrorToastMessage.Kind.SUCCESS)) },
        onDraftNotUsed = {
            model.toast(
                dev.ohmyoops.ppm.app.ErrorToastMessage(
                    dev.ohmyoops.ppm.state.git.WriteWithAi.DRAFT_NOT_USED_TITLE,
                    dev.ohmyoops.ppm.state.git.WriteWithAi.DRAFT_NOT_USED_DESCRIPTION,
                    kind = dev.ohmyoops.ppm.app.ErrorToastMessage.Kind.PLAIN,
                ),
            )
        },
    )

    // "Stage lines…" / "Unstage lines…": the tablet's line picker, a bottom sheet on a phone (`hunk-stage-dialog.tsx`).
    linesTarget.value?.let { (change, scope) ->
        dev.ohmyoops.ppm.app.ui.git.GitHunkStageDialog(
            model = model,
            project = project,
            repo = repo,
            filePath = change.path,
            scope = scope,
            onClose = { linesTarget.value = null },
            onApplied = { model.refreshGitStatus(project) },
        )
    }
}

/**
 * When the phone Source Control reads the changes again (the old panel's three triggers): PPM wrote to the
 * project's repository or one of its files changed (`gitChangedEvents`, which the app bar's Refresh status
 * also sends), the app came back to the front, and every 5 s while it is in front.
 */
internal fun phoneGitRefreshEvents(model: AppModel, project: String): Flow<Unit> = merge(
    model.gitChangedEvents.filter { it == project }.map { },
    snapshotFlow { model.windowVisible }.drop(1).filter { it }.map { },
    flow {
        while (true) {
            delay(5_000)
            if (model.windowVisible) emit(Unit)
        }
    },
)
