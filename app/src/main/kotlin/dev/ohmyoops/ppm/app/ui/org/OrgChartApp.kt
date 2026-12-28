package dev.ohmyoops.ppm.app.ui.org

import dev.ohmyoops.ppm.state.org.OrgLayoutPref
import dev.ohmyoops.ppm.state.org.OrgLayoutView
import dev.ohmyoops.ppm.state.org.defaultExpanded
import dev.ohmyoops.ppm.state.org.resolveOrgLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.AppOrg
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.rememberOrgFeed
import dev.ohmyoops.ppm.app.ui.BottomSheet
import dev.ohmyoops.ppm.app.ui.SelectField
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.app.ui.tasks.txt
import dev.ohmyoops.ppm.client.updateOrgMember
import dev.ohmyoops.ppm.client.OrgMemberPatch
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.state.org.OrgNodeKind
import dev.ohmyoops.ppm.state.org.OrgProjectChip
import dev.ohmyoops.ppm.state.org.OrgTreeCounts
import dev.ohmyoops.ppm.state.org.buildOrgTree
import dev.ohmyoops.ppm.state.org.countTree
import dev.ohmyoops.ppm.state.org.levelAt
import dev.ohmyoops.ppm.state.org.orgProjectFilter
import dev.ohmyoops.ppm.state.org.projectChips

/**
 * The agent team chart (`OrgChartApp`). On a tablet (a window, or a tab) it is the tree on a
 * pan-and-zoom canvas with the selected node's detail beside it; on a phone (the `org-chart` tab) one
 * level of the tree at a time with the detail in a bottom sheet. Both read [AppOrg], which re-reads
 * `/api/org` on every `org:changed`, so a change from anywhere shows without a refresh.
 */
@Composable
fun OrgChartApp(model: AppModel, modifier: Modifier = Modifier, phone: Boolean = LocalPpmMobile.current) {
    val tokens = LocalPpmTokens.current
    val context = LocalContext.current
    val org = rememberOrgFeed(model)
    remember(org) { org.attachPrefs(PrefsStore(context)) }
    val view = org.view
    // Chats are always folded: the chart shows agents, and a node's chats open only when its pill is tapped.
    var openChats by remember { mutableStateOf<Set<String>>(emptySet()) }
    val toggleChats: (String) -> Unit = { id -> openChats = if (id in openChats) openChats - id else openChats + id }
    var showArchived by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var path by remember { mutableStateOf<List<String>>(emptyList()) }
    // The vertical tree: what was folded by hand (for one project filter), and whose older chats are listed.
    var folded by remember { mutableStateOf<Pair<String, Set<String>>?>(null) }
    var allChats by remember { mutableStateOf<Set<String>>(emptySet()) }
    var dialog by remember { mutableStateOf<OrgDialog?>(null) }

    // Something asked for while the chart was closed ("Turn into agent" in a chat's menu).
    LaunchedEffect(org.pending) {
        val request = org.pending ?: return@LaunchedEffect
        org.pending = null
        request.select?.let { selectedId = it }
        request.addAgent?.let { dialog = OrgDialog.Add(it.project, it.sessionId, it.superiorSessionId, it.title, it.providerId, manager = it.manager) }
    }

    val full = remember(view, showArchived) { view?.let { buildOrgTree(it, showArchived = showArchived) } }
    // A project that no longer has anything on the chart reads as "all", rather than as an empty page.
    val project = orgProjectFilter(org.savedProject, view)
    val shown = remember(view, full, project, showArchived) {
        if (view == null || full == null) null else if (project != null) buildOrgTree(view, project, showArchived) else full
    }
    val agentIds = remember(view) { view?.projects?.flatMap { p -> p.members.map { it.sessionId } }?.toSet().orEmpty() }
    val selected = selectedId?.let { shown?.nodes?.get(it) }
    val layout = shown?.let { resolveOrgLayout(org.layoutPref, it, phone) }
    val treeKey = "${project ?: "*"}|$showArchived"
    val expanded = folded?.takeIf { it.first == treeKey }?.second ?: remember(shown) { shown?.let(::defaultExpanded).orEmpty() }

    fun chooseProject(name: String?) {
        org.saveProject(name)
        path = emptyList()
        selectedId = null
    }
    // A node asked for ("Show on chart") that the project filter hides: show its project instead.
    LaunchedEffect(selectedId, full, shown) {
        val id = selectedId ?: return@LaunchedEffect
        if (full == null || shown == null || id in shown.nodes) return@LaunchedEffect
        full.nodes[id]?.let { hidden ->
            org.saveProject(hidden.projectName)
            path = emptyList()
        }
    }
    val actions = remember(org) {
        OrgNodeActions(openChat = org::openChat, openTask = org::openTask, archive = org::archive, restore = org::restore)
    }
    val rulesOpener = org.openMergedRules
    val viewMergedRules: ((dev.ohmyoops.ppm.state.org.OrgNode) -> Unit)? = rulesOpener?.let { open ->
        { node -> open(if (node.kind != OrgNodeKind.ASSISTANT) node.sessionId else null) }
    }

    Box(modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(tokens.bgSolid.color).testTag("org-chart-app")) {
        if (view?.enabled == true && shown != null) {
            OrgToolbar(
                phone = phone,
                projects = projectChips(view),
                project = project,
                onProject = ::chooseProject,
                showArchived = showArchived,
                onShowArchived = { showArchived = it },
                layoutPref = org.layoutPref,
                layout = layout,
                onLayout = org::saveLayout,
                counts = countTree(shown),
                onAdd = { dialog = OrgDialog.Add(project = project) },
                onDepartments = { dialog = OrgDialog.Departments(project ?: view.projects.firstOrNull()?.name.orEmpty()) },
            )
        }
        when {
            org.error != null && view == null -> Notice { T(org.error.orEmpty(), 12f, tokens.error.color, maxLines = 3) }
            view == null || full == null || shown == null -> Notice { T("Loading…", 12f, tokens.text3.color) }
            !view.enabled || org.unsupported -> Notice(icon = true) {
                T("The agent team is turned off.", 12f, tokens.text3.color, maxLines = 2)
                if (!org.unsupported) OrgButton("Turn on", modifier = Modifier.testTag("org-turn-on"), primary = true) { org.turnOn() }
            }
            layout == OrgLayoutView.LEVELS -> OrgPhoneLevels(
                level = levelAt(shown, path, showChats = false),
                onPath = { path = it },
                openChats = openChats,
                onToggleChats = toggleChats,
                onDetail = { selectedId = it },
                onDialog = { dialog = it },
                actions = actions,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            else -> Row(Modifier.weight(1f).fillMaxWidth()) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    if (layout == OrgLayoutView.VERTICAL) OrgOutline(
                        model = shown,
                        expanded = expanded,
                        onToggle = { id -> folded = treeKey to if (id in expanded) expanded - id else expanded + id },
                        allChats = allChats,
                        onToggleAllChats = { id -> allChats = if (id in allChats) allChats - id else allChats + id },
                        selectedId = selectedId,
                        onSelect = { selectedId = it },
                        onDialog = { dialog = it },
                        phone = phone,
                        modifier = Modifier.fillMaxSize(),
                    ) else OrgTreeCanvas(
                        model = shown,
                        openChats = openChats,
                        onToggleChats = toggleChats,
                        selectedId = selectedId,
                        fitKey = "${project ?: "*"}|$showArchived",
                        onSelect = { selectedId = it },
                        onReparent = { id, superior ->
                            org.attempt({ it.updateOrgMember(id, OrgMemberPatch(changeSuperior = true, superior = superior)) })
                        },
                    )
                }
                // A phone shows the details in the bottom sheet below, never beside the tree.
                if (selected != null && !phone) {
                    Box(Modifier.fillMaxHeight().width(1.dp).background(tokens.border.color))
                    Column(Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(14.dp).testTag("org-panel")) {
                        androidx.compose.runtime.key(selected.id) {
                            OrgNodeDetail(selected, full, actions, onDialog = { dialog = it }, onSelect = { selectedId = it }, onViewMergedRules = viewMergedRules)
                        }
                    }
                }
            }
        }
    }
    // The phone's main action floats at the bottom, in the thumb zone; the toolbar keeps its own too.
    if (phone && view?.enabled == true && shown != null && !org.unsupported) {
        OrgButton(
            "Add agent", ProductIcon.UserPlus,
            Modifier.align(Alignment.BottomEnd).padding(16.dp).shadow(6.dp, RoundedCornerShape(8.dp)).testTag("org-add-agent-floating"),
            primary = true,
        ) { dialog = OrgDialog.Add(project = project) }
    }
    }

    if (phone && full != null && selected != null) {
        BottomSheet(onDismiss = { selectedId = null }) {
            Column(Modifier.fillMaxWidth().heightIn(max = 620.dp).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp)) {
                androidx.compose.runtime.key(selected.id) {
                    OrgNodeDetail(
                        selected, full, actions,
                        onDialog = { selectedId = null; dialog = it },
                        onSelect = { selectedId = it },
                        onViewMergedRules = viewMergedRules,
                    )
                }
            }
        }
    }
    val d = dialog
    if (d != null && view != null && full != null) {
        OrgDialogHost(model, d, full, agentIds) { dialog = null }
    }
}

@Composable
private fun Notice(icon: Boolean = false, content: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    Column(
        Modifier.fillMaxSize().padding(40.dp).testTag("org-notice"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        if (icon) PpmIcon(ProductIcon.Users, 32.dp, tokens.text3.opacity(0.5).color)
        content()
    }
}

/**
 * The chart's toolbar (`OrgChartToolbar`): project filter, the Archived toggle, Departments, Add agent,
 * and the counts. There is no toggle for chats: they are always folded under their node.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OrgToolbar(
    phone: Boolean,
    projects: List<OrgProjectChip>,
    project: String?,
    onProject: (String?) -> Unit,
    showArchived: Boolean,
    onShowArchived: (Boolean) -> Unit,
    layoutPref: OrgLayoutPref,
    layout: OrgLayoutView?,
    onLayout: (OrgLayoutPref) -> Unit,
    counts: OrgTreeCounts,
    onAdd: () -> Unit,
    onDepartments: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val total = projects.sumOf { it.count }
    Column(Modifier.fillMaxWidth().padding(start = if (phone) 10.dp else 12.dp, end = if (phone) 10.dp else 12.dp, top = 10.dp, bottom = 8.dp).testTag("org-toolbar")) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (phone) {
                SelectField(
                    project.orEmpty(),
                    listOf(SelectOption("", "All projects")) + projects.map { SelectOption(it.name, it.name) },
                    { onProject(it.ifEmpty { null }) },
                    Modifier.widthIn(max = 160.dp).testTag("org-project-select"),
                )
            } else {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OrgChip("All", project == null, Modifier.testTag("org-project-all"), count = total) { onProject(null) }
                    for (p in projects) OrgChip(p.name, project == p.name, Modifier.testTag("org-project-${p.name}"), count = p.count) { onProject(p.name) }
                }
            }
            OrgChip("Archived", showArchived, Modifier.testTag("org-toggle-archived"), icon = ProductIcon.Archive) { onShowArchived(!showArchived) }
            // Pressing the one already shown keeps it, so a chart that grows does not switch under the reader.
            // A phone cannot fit a horizontal tree: its other choice is the level-by-level list.
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (phone) {
                    OrgChip("Tree", layout == OrgLayoutView.VERTICAL, Modifier.testTag("org-layout-vertical"), icon = ProductIcon.IndentIncrease) { onLayout(OrgLayoutPref.VERTICAL) }
                    OrgChip("Levels", layout == OrgLayoutView.LEVELS, Modifier.testTag("org-layout-horizontal"), icon = ProductIcon.Columns3) { onLayout(OrgLayoutPref.HORIZONTAL) }
                } else {
                    OrgChip("Horizontal", layout == OrgLayoutView.HORIZONTAL, Modifier.testTag("org-layout-horizontal"), icon = ProductIcon.Columns3) { onLayout(OrgLayoutPref.HORIZONTAL) }
                    OrgChip("Vertical", layout == OrgLayoutView.VERTICAL, Modifier.testTag("org-layout-vertical"), icon = ProductIcon.IndentIncrease) { onLayout(OrgLayoutPref.VERTICAL) }
                    if (layoutPref == OrgLayoutPref.AUTO) T("auto", 10.5f, tokens.text3.color)
                }
            }
            Spacer(Modifier.weight(1f))
            OrgButton("Departments", ProductIcon.FolderTree, Modifier.testTag("org-departments-button"), onClick = onDepartments)
            OrgButton("Add agent", ProductIcon.UserPlus, Modifier.testTag("org-add-agent-button"), primary = true, onClick = onAdd)
        }
        val summary = buildAnnotatedString {
            withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.SemiBold)) { append("${counts.members}") }
            append(" member" + if (counts.members == 1) "" else "s")
            append(" · ")
            withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.SemiBold)) { append("${counts.working}") }
            append(" working")
            if (counts.needs > 0) {
                withStyle(SpanStyle(color = tokens.error.color)) {
                    append(" · ")
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("${counts.needs}") }
                    append(" waiting on you")
                }
            }
        }
        BasicText(summary, Modifier.padding(top = 8.dp).testTag("org-summary"), style = txt(11.5f, tokens.text2.color))
    }
    Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(tokens.border.color))
}
