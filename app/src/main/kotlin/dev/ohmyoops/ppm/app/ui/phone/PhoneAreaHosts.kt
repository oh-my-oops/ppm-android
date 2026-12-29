package dev.ohmyoops.ppm.app.ui.phone

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.TabBody
import dev.ohmyoops.ppm.app.ui.phone.specs.PhoneSpecsAreaHost
import dev.ohmyoops.ppm.app.ui.projects.ProjectSwitcherSheet
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab

/**
 * Routes a [PhoneArea] (either from an active [WorkspaceTab] or a synthetic phone area ID) to its
 * dedicated redesigned phone screen composable wired to [AppModel].
 */
@Composable
internal fun PhoneWorkspaceAreaBody(
    model: AppModel,
    area: PhoneArea,
    tab: WorkspaceTab?,
    nav: PhoneNav,
    showChatHistoryInitially: Boolean = false,
) {
    when (area) {
        PhoneArea.CHAT -> PhoneChatAreaHost(
            model = model,
            tab = tab,
            nav = nav,
            showHistoryInitially = showChatHistoryInitially,
        )
        PhoneArea.PROJECTS -> ProjectSwitcherSheet(
            model = model,
            onDismiss = { nav.closeSheet(SheetKey.ProjectSwitcher) },
            asFlyoutCard = false,
        )
        PhoneArea.FILES -> PhoneFilesAreaHost(
            model = model,
            tab = tab,
            nav = nav,
        )
        PhoneArea.SOURCE_CONTROL -> PhoneSourceControlAreaHost(
            model = model,
            tab = tab,
            nav = nav,
        )
        PhoneArea.TERMINAL -> PhoneTerminalAreaHost(
            model = model,
            tab = tab,
            nav = nav,
        )
        PhoneArea.DATABASE -> PhoneDatabaseAreaHost(
            model = model,
            tab = tab,
            nav = nav,
        )
        PhoneArea.MONITOR -> PhoneMonitorAreaHost(
            model = model,
            tab = tab,
        )
        PhoneArea.LOGS -> PhoneLogsAreaHost(
            model = model,
            tab = tab,
        )
        PhoneArea.SCHEDULES -> dev.ohmyoops.ppm.app.ui.schedules.SchedulesApp(model, phone = true)
        PhoneArea.LEARNING -> dev.ohmyoops.ppm.app.ui.learning.LearningApp(model, phone = true)
        // An `org-rules` tab (a node's "View merged rules", a rules card, the manager rules dialog) shows the Rules screen.
        PhoneArea.ORG_CHART -> if (tab?.type == "org-rules") {
            dev.ohmyoops.ppm.app.ui.orgrules.OrgRulesTab(model, tab, phone = true)
        } else {
            dev.ohmyoops.ppm.app.ui.org.OrgChartApp(model, phone = true)
        }
        // "Open in a tab" makes a `web-preview` tab: it shows the forwarded page itself, as `TabBody` does.
        PhoneArea.PORT_FORWARDING -> if (tab?.type == "web-preview") {
            TabBody(model = model, tab = tab)
        } else {
            PhonePortForwardingAreaHost(
                model = model,
                nav = nav,
            )
        }
        PhoneArea.CLOUD_AND_SHARE -> PhoneCloudShareAreaHost(
            model = model,
            onDismiss = { nav.closeSheet(SheetKey.CloudShare) },
        )
        PhoneArea.SETTINGS -> PhoneSettingsAreaHost(
            model = model,
        )
        PhoneArea.SPECS -> PhoneSpecsAreaHost(
            model = model,
            nav = nav,
        )
        // A `task` tab (the palette, `?openTask`, Full screen) shows the task's page; the area itself the list.
        PhoneArea.TASKS -> if (tab?.type == "task") {
            dev.ohmyoops.ppm.app.ui.tasks.TaskTabBody(model, tab, onBack = { nav.visitTab(PhoneNav.areaTabId(PhoneArea.TASKS)) })
        } else {
            dev.ohmyoops.ppm.app.ui.tasks.TasksPanel(model)
        }
        // A `journal` tab (a day tapped, a tool card's Journal button) shows its days and pages; the area itself the recent days.
        PhoneArea.JOURNAL -> if (tab?.type == "journal") {
            dev.ohmyoops.ppm.app.ui.journal.JournalTabBody(model, tab)
        } else {
            dev.ohmyoops.ppm.app.ui.journal.JournalSidebarPanel(model)
        }
        PhoneArea.ASSISTANT, PhoneArea.WAITING -> tab?.let {
            // The web's chat pane assumes a page that ends above the system bars: lift it over the
            // navigation bar and the keyboard, as `BottomActionCard` lifts an ordinary phone chat's
            // composer. The pane's footer adds its own 6 dp, so this makes the 12 dp under that one.
            Box(
                Modifier
                    .fillMaxSize()
                    .background(LocalPpmTokens.current.panel.color)
                    .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                    .padding(bottom = 6.dp),
            ) {
                TabBody(model = model, tab = it)
            }
        }
        PhoneArea.JIRA -> dev.ohmyoops.ppm.app.ui.jira.JiraPanel(model)
        PhoneArea.DESIGNS, PhoneArea.TEAMS, PhoneArea.AI_RESOURCES, PhoneArea.EXTENSIONS,
        PhoneArea.REMOTE_DESKTOP, PhoneArea.ANDROID, PhoneArea.WEB_BROWSER,
        -> dev.ohmyoops.ppm.app.ui.phone.areas.PhoneFeatureAreaBody(model, area, tab, nav)
    }
}
