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
import dev.ohmyoops.ppm.app.ui.phone.files.PhoneFileTabHost
import dev.ohmyoops.ppm.app.ui.phone.files.PhoneFileTabScreen
import dev.ohmyoops.ppm.app.ui.phone.files.PhoneFilesTreeScreen
import dev.ohmyoops.ppm.app.ui.phone.files.PhoneSearchScreen
import dev.ohmyoops.ppm.app.ui.phone.files.PhoneFilesPanelTab
import dev.ohmyoops.ppm.app.ui.phone.files.isPhoneFilesPanelTab
import dev.ohmyoops.ppm.app.ui.phone.files.isPhoneSearchTab
import dev.ohmyoops.ppm.app.ui.phone.files.copyTextToClipboard
import dev.ohmyoops.ppm.app.phoneSearch
import androidx.activity.compose.BackHandler
import dev.ohmyoops.ppm.app.ui.phone.git.PhoneSourceControlScreen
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
internal fun PhoneFilesAreaHost(
    model: AppModel,
    tab: WorkspaceTab?,
    nav: PhoneNav,
) {
    if (tab != null && isPhoneFilesPanelTab(tab)) {
        PhoneFilesPanelTab(model = model, tab = tab)
        return
    }
    if (tab == null || tab.type == "files" || isPhoneSearchTab(tab)) {
        val search = model.phoneSearch
        val searchOpen = search?.open?.collectAsState()?.value == true
        LaunchedEffect(search, tab?.id) { if (isPhoneSearchTab(tab)) search?.setOpen(true) }
        if (search != null && searchOpen) {
            val context = LocalContext.current
            BackHandler { search.setOpen(false) }
            PhoneSearchScreen(
                controller = search,
                project = model.selectedProject,
                onBack = { search.setOpen(false) },
                onOpenMatch = { file, line ->
                    val project = model.selectedProject
                    if (project != null) {
                        model.openFileTab(project, file, line = line.toLong())
                        model.activeTabId?.let(nav::visitTab)
                    }
                },
                onCopyPath = { file ->
                    val root = model.currentProject?.path
                    copyTextToClipboard(context, "Path", if (root.isNullOrEmpty()) file else root.trimEnd('/') + "/" + file)
                },
            )
            return
        }
        PhoneFilesTreeScreen(
            model = model,
            onNavigate = {
                model.activeTabId?.let(nav::visitTab)
            },
            recentTabIds = nav.history.asReversed(),
            onSearch = search?.let { { it.setOpen(true) } },
        )
        return
    }

    PhoneFileTabHost(model = model, tab = tab)
}
