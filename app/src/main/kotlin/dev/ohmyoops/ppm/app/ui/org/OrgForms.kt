package dev.ohmyoops.ppm.app.ui.org

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.FormInput
import dev.ohmyoops.ppm.app.ui.FormTextArea
import dev.ohmyoops.ppm.app.ui.SelectField
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.app.ui.tasks.IconBtn
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.app.ui.tasks.txt
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.ORG_DEFAULT_ICON
import dev.ohmyoops.ppm.client.ORG_DEPARTMENT_NAME_MAX
import dev.ohmyoops.ppm.client.ORG_ICONS
import dev.ohmyoops.ppm.client.ORG_MAX_DEPARTMENTS_PER_PROJECT
import dev.ohmyoops.ppm.client.ORG_TITLE_MAX
import dev.ohmyoops.ppm.client.OrgDepartment
import dev.ohmyoops.ppm.client.OrgMemberPatch
import dev.ohmyoops.ppm.client.addOrgMember
import dev.ohmyoops.ppm.client.createOrgAgent
import dev.ohmyoops.ppm.client.createOrgDepartment
import dev.ohmyoops.ppm.client.deleteOrgDepartment
import dev.ohmyoops.ppm.client.orgErrorText
import dev.ohmyoops.ppm.client.removeOrgMember
import dev.ohmyoops.ppm.client.updateOrgDepartment
import dev.ohmyoops.ppm.client.updateOrgMember
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ProviderLogo
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.protocol.ProviderInfo
import dev.ohmyoops.ppm.protocol.SessionInfo
import dev.ohmyoops.ppm.state.org.OrgNodeKind
import dev.ohmyoops.ppm.state.org.OrgTreeModel
import dev.ohmyoops.ppm.state.org.validSuperiors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/*
 * The chart's forms (`org-add-agent-dialog.tsx`, `org-member-dialogs.tsx`, `org-departments-dialog.tsx`,
 * `org-icon-picker.tsx`, `org-reporting-fields.tsx`). Each is a panel (the body, tested on its own)
 * inside [OrgSheet]. Every write goes to `/api/org`; the server checks every rule again and its
 * refusal stays on the form. Success closes the form and shows nothing: the chart redraws from `org:changed`.
 */

private fun titleOk(text: String): Boolean = text.trim().let { it.isNotEmpty() && it.codePointCount(0, it.length) <= ORG_TITLE_MAX }

/** Runs one write; the server's refusal comes back as text. */
private suspend fun write(api: ApiClient?, block: suspend (ApiClient) -> Unit): String? {
    val client = api ?: return "Not connected"
    return try {
        block(client)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        orgErrorText(e)
    }
}

/** The grid of icons an agent may carry (`OrgIconPicker`), one pressed at a time. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrgIconPicker(value: String, onChange: (String) -> Unit) {
    val tokens = LocalPpmTokens.current
    FlowRow(Modifier.fillMaxWidth().testTag("org-icon-picker"), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (name in ORG_ICONS) {
            val on = name == value
            val shape = RoundedCornerShape(6.dp)
            Box(
                Modifier.size(32.dp).clip(shape)
                    .border(1.dp, if (on) tokens.accent.color else tokens.border.color, shape)
                    .background(if (on) tokens.accentWash.color else Color.Transparent)
                    .ppmClickable(shape = shape, onClickLabel = name.replace('-', ' ')) { onChange(name) }
                    .semantics { contentDescription = name.replace('-', ' ') }
                    .testTag("org-icon-$name"),
                contentAlignment = Alignment.Center,
            ) { PpmIcon(orgIconVector(name), 14.dp, if (on) tokens.text.color else tokens.text2.color) }
        }
    }
}

/** "Reports to": only the choices the server accepts (`SuperiorField`). */
@Composable
fun OrgSuperiorField(model: OrgTreeModel, project: String, value: String?, onChange: (String?) -> Unit, selfId: String? = null, isManager: Boolean = false) {
    val choices = remember(model, project, selfId, isManager) { validSuperiors(model, project, selfId, isManager) }
    val current = choices.firstOrNull { it.value == value } ?: choices.first()
    OrgField("Reports to", current.hint) {
        SelectField(
            current.value ?: "",
            choices.map { SelectOption(it.value ?: "", if (it.value == null) "Default · ${it.hint}" else it.label) },
            { onChange(it.ifEmpty { null }) },
            Modifier.fillMaxWidth().testTag("org-field-superior"),
        )
    }
}

/** "Department": the project's departments, or none (`DepartmentField`). */
@Composable
fun OrgDepartmentField(model: OrgTreeModel, project: String, value: String?, onChange: (String?) -> Unit) {
    val departments = model.projects.firstOrNull { it.name == project }?.departments.orEmpty()
    OrgField("Department", if (departments.isEmpty()) "This project has no departments yet. Create them from the Departments button." else null) {
        SelectField(
            value?.takeIf { v -> departments.any { it.id == v } } ?: "",
            listOf(SelectOption("", "No department")) + departments.map { SelectOption(it.id, it.name) },
            { onChange(it.ifEmpty { null }) },
            Modifier.fillMaxWidth().testTag("org-field-department"),
        )
    }
}

@Composable
private fun Segmented(options: List<Pair<String, String>>, value: String, enabled: Boolean, onChange: (String) -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(50)
    Row(Modifier.fillMaxWidth().clip(shape).border(1.dp, tokens.border.color, shape)) {
        for ((key, label) in options) {
            val on = key == value
            Box(
                Modifier.weight(1f).heightIn(min = 30.dp).background(if (on) tokens.accentWash.color else Color.Transparent)
                    .ppmClickable(enabled = enabled, onClickLabel = label) { onChange(key) }
                    .testTag("org-source-$key"),
                contentAlignment = Alignment.Center,
            ) { T(label, 12f, if (on) tokens.text.color else tokens.text2.color) }
        }
    }
}

/**
 * Add agent (`OrgAddAgentDialog`): an existing chat of a project, or a new one started here with an
 * optional first message; then its title, icon, superior and department. "Add subordinate" and
 * "Turn into agent" open it with a superior or a chat already chosen ([seed]).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OrgAddAgentPanel(appModel: AppModel, model: OrgTreeModel, agentIds: Set<String>, seed: OrgDialog.Add, onClose: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    val names = remember(appModel.projects, seed.project) { (appModel.projects.map { it.name } + listOfNotNull(seed.project)).distinct() }
    var project by remember { mutableStateOf(seed.project ?: names.firstOrNull().orEmpty()) }
    var sessions by remember { mutableStateOf<List<SessionInfo>>(emptyList()) }
    var providers by remember { mutableStateOf<List<ProviderInfo>?>(null) }
    var source by remember { mutableStateOf(if (seed.sessionId != null) "existing" else "new") }
    var chatId by remember { mutableStateOf(seed.sessionId.orEmpty()) }
    var providerId by remember { mutableStateOf("") }
    val title = rememberTextFieldState(seed.title?.trim()?.take(ORG_TITLE_MAX).orEmpty())
    var seededTitle by remember { mutableStateOf(title.text.toString()) }
    var icon by remember { mutableStateOf(ORG_DEFAULT_ICON) }
    var superior by remember { mutableStateOf(seed.superiorSessionId) }
    var department by remember { mutableStateOf<String?>(null) }
    val firstMessage = rememberTextFieldState()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(project) {
        val api = appModel.api ?: return@LaunchedEffect
        if (project.isEmpty()) return@LaunchedEffect
        providers = null
        try {
            val list = api.providers(project)
            providers = list
            if (list.none { it.id == providerId }) providerId = list.firstOrNull()?.id.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            providers = emptyList()
        }
        try {
            sessions = api.sessions(project, limit = 200).sessions
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            sessions = emptyList()
        }
    }
    // A superior or department of another project means nothing here: back to the default.
    LaunchedEffect(project) {
        if (project != seed.project) {
            superior = null
            department = null
        }
    }
    val chosen = sessions.firstOrNull { it.id == chatId }
    // The chat's own title is the starting point for the agent's, until the user types one.
    LaunchedEffect(source, chosen) {
        if (source == "existing" && chosen != null && title.text.toString() == seededTitle) {
            val next = chosen.title.take(ORG_TITLE_MAX)
            seededTitle = next
            title.setTextAndPlaceCursorAtEnd(next)
        }
    }
    var titleText by remember { mutableStateOf(title.text.toString()) }
    LaunchedEffect(title) { snapshotFlow { title.text.toString() }.collect { titleText = it } }
    val candidates = sessions.filter { it.id !in agentIds && it.designSlug == null && !it.manager }
    val ready = project.isNotEmpty() && titleOk(titleText) && if (source == "new") providerId.isNotEmpty() else chatId.isNotEmpty()

    fun submit() {
        if (!ready || busy) return
        busy = true
        error = null
        val t = titleText.trim()
        scope.launch {
            var warning: String? = null
            val refused = write(appModel.api) { api ->
                if (source == "existing") {
                    // The manager stays where it is: under the Assistant, in no department.
                    api.addOrgMember(
                        project, chatId, chosen?.providerId ?: seed.providerId, t, icon,
                        if (seed.manager) null else superior, if (seed.manager) null else department,
                    )
                } else {
                    val made = api.createOrgAgent(project, providerId, t, icon, superior, department, firstMessage.text.toString().trim())
                    if (made.firstMessageSent == false) {
                        warning = "The agent was created, but its first message was not sent: ${made.firstMessageError ?: "unknown reason"}"
                    }
                }
            }
            if (refused != null) {
                error = refused
                busy = false
            } else {
                warning?.let { appModel.toast(ErrorToastMessage(it, kind = ErrorToastMessage.Kind.WARNING)) }
                onClose()
            }
        }
    }

    Column(Modifier.fillMaxWidth().testTag("org-add-agent")) {
        OrgField("Project") {
            SelectField(
                project, names.map { SelectOption(it, it) }, { project = it },
                Modifier.fillMaxWidth().testTag("org-field-project"),
                enabled = seed.sessionId == null && !(seed.superiorSessionId != null && seed.project != null),
            )
        }
        if (seed.manager) {
            T(
                "The manager chat keeps its role and its place under the Assistant; it only takes a title and an icon of its own.",
                12f, tokens.text2.color, Modifier.padding(bottom = 12.dp).testTag("org-manager-note"),
            )
        } else {
            OrgField("Chat") {
                Segmented(listOf("new" to "New chat", "existing" to "Existing chat"), source, enabled = seed.sessionId == null) { source = it }
            }
        }
        if (seed.manager) {
            // Nothing to choose: the chat is the manager the form was opened for.
        } else if (source == "existing") {
            OrgField("Which chat") {
                val options = buildList {
                    if (chatId.isEmpty()) add(SelectOption("", "Choose a chat…"))
                    if (seed.sessionId != null && chosen == null) add(SelectOption(seed.sessionId, seed.title?.takeIf { it.isNotEmpty() } ?: "This chat"))
                    candidates.forEach { add(SelectOption(it.id, it.title.ifEmpty { "Untitled" })) }
                    if (chosen != null && candidates.none { it.id == chosen.id }) add(SelectOption(chosen.id, chosen.title.ifEmpty { "Untitled" }))
                }
                SelectField(chatId, options, { chatId = it }, Modifier.fillMaxWidth().testTag("org-field-chat"), enabled = seed.sessionId == null)
            }
        } else {
            OrgField("AI provider") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val list = providers
                    if (list.isNullOrEmpty()) T("Loading providers…", 11f, tokens.text3.color)
                    list?.forEach { p ->
                        val on = providerId == p.id
                        val shape = RoundedCornerShape(50)
                        Row(
                            Modifier.heightIn(min = 30.dp).clip(shape).border(1.dp, if (on) tokens.accent.color else tokens.border.color, shape)
                                .background(if (on) tokens.accentWash.color else Color.Transparent)
                                .ppmClickable(shape = shape, onClickLabel = p.name) { providerId = p.id }
                                .padding(horizontal = 10.dp).testTag("org-provider-${p.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ProviderLogo(p.id, 14.dp, if (on) tokens.text.color else tokens.text2.color)
                            T(p.name, 12f, if (on) tokens.text.color else tokens.text2.color)
                        }
                    }
                }
            }
        }
        OrgField("Title", "What this agent is for, in a few words ($ORG_TITLE_MAX characters at most).") {
            FormInput(title, "Review PR agent", Modifier.fillMaxWidth().testTag("org-field-title"), height = 32.dp)
        }
        OrgField("Icon") { OrgIconPicker(icon) { icon = it } }
        if (project.isNotEmpty() && !seed.manager) {
            OrgSuperiorField(model, project, superior, { superior = it })
            OrgDepartmentField(model, project, department) { department = it }
        }
        if (source == "new") {
            OrgField("First message", "Optional. Sent to the new chat as its first task.") {
                FormTextArea(firstMessage, "", Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("org-field-first-message"))
            }
        }
        OrgError(error)
        OrgFormButtons {
            OrgButton("Cancel", onClick = onClose)
            OrgButton(if (seed.manager) "Save" else "Create agent", if (busy) ProductIcon.Loader2 else ProductIcon.UserPlus, Modifier.testTag("org-submit-add-agent"), primary = true, enabled = ready && !busy) { submit() }
        }
    }
}

/** The small edit forms of one agent (`OrgMemberDialog`): title and icon, superior, department, removing the role. */
@Composable
fun OrgMemberPanel(appModel: AppModel, dialog: OrgDialog, model: OrgTreeModel, onClose: () -> Unit) {
    val node = when (dialog) {
        is OrgDialog.Profile -> model.nodes[dialog.id]
        is OrgDialog.Superior -> model.nodes[dialog.id]
        is OrgDialog.Department -> model.nodes[dialog.id]
        is OrgDialog.Remove -> model.nodes[dialog.id]
        else -> null
    } ?: return
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(block: suspend (ApiClient) -> Unit) {
        busy = true
        error = null
        scope.launch {
            val refused = write(appModel.api, block)
            if (refused == null) onClose() else {
                error = refused
                busy = false
            }
        }
    }

    @Composable
    fun Footer(label: String, ready: Boolean = true, destructive: Boolean = false, onSubmit: () -> Unit) {
        OrgError(error)
        OrgFormButtons {
            OrgButton("Cancel", onClick = onClose)
            OrgButton(label, if (busy) ProductIcon.Loader2 else null, Modifier.testTag("org-submit-$label"), primary = !destructive, danger = destructive, enabled = ready && !busy, onClick = onSubmit)
        }
    }

    Column(Modifier.fillMaxWidth().testTag("org-member-form")) {
        when (dialog) {
            is OrgDialog.Profile -> {
                val title = rememberTextFieldState(node.member?.title ?: node.subtitle.orEmpty())
                var icon by remember { mutableStateOf(node.icon ?: ORG_DEFAULT_ICON) }
                var text by remember { mutableStateOf(title.text.toString()) }
                LaunchedEffect(title) { snapshotFlow { title.text.toString() }.collect { text = it } }
                OrgField("Title") { FormInput(title, "", Modifier.fillMaxWidth().testTag("org-field-title"), height = 32.dp) }
                OrgField("Icon") { OrgIconPicker(icon) { icon = it } }
                Footer("Save", ready = titleOk(text)) { run { it.updateOrgMember(node.id, OrgMemberPatch(title = text.trim(), icon = icon)) } }
            }
            is OrgDialog.Superior -> {
                val isManager = node.kind == OrgNodeKind.MANAGER
                // A stored superior that is no longer a valid choice (archived, say) starts as Default.
                var value by remember {
                    val stored = node.member?.superiorSessionId
                    mutableStateOf(stored?.takeIf { s -> validSuperiors(model, node.projectName.orEmpty(), node.id, isManager).any { it.value == s } })
                }
                OrgSuperiorField(model, node.projectName.orEmpty(), value, { value = it }, selfId = node.id, isManager = isManager)
                Footer("Change superior") { run { it.updateOrgMember(node.id, OrgMemberPatch(changeSuperior = true, superior = value)) } }
            }
            is OrgDialog.Department -> {
                var value by remember { mutableStateOf(node.departmentId) }
                OrgDepartmentField(model, node.projectName.orEmpty(), value) { value = it }
                Footer("Change department") { run { it.updateOrgMember(node.id, OrgMemberPatch(changeDepartment = true, department = value)) } }
            }
            is OrgDialog.Remove -> {
                val tokens = LocalPpmTokens.current
                androidx.compose.foundation.text.BasicText(
                    removeRoleText(node.name, tokens.text.color),
                    Modifier.padding(bottom = 12.dp),
                    style = txt(12f, tokens.text2.color),
                )
                Footer("Remove role", destructive = true) { run { it.removeOrgMember(node.id) } }
            }
            else -> Unit
        }
    }
}

private fun removeRoleText(name: String, strong: Color): AnnotatedString = buildAnnotatedString {
    withStyle(SpanStyle(color = strong, fontWeight = FontWeight.Bold)) { append(name) }
    append(" stops being an agent: it leaves the chart and its department, and whoever reported to it moves up. The chat itself, with its history, stays where it is.")
}

/** The title of a member form (`TITLES`): "Change superior · Reviewer". */
fun orgMemberDialogTitle(dialog: OrgDialog, model: OrgTreeModel): String? {
    val (label, id) = when (dialog) {
        is OrgDialog.Profile -> "Edit title and icon" to dialog.id
        is OrgDialog.Superior -> "Change superior" to dialog.id
        is OrgDialog.Department -> "Change department" to dialog.id
        is OrgDialog.Remove -> "Remove role" to dialog.id
        else -> return null
    }
    val node = model.nodes[id] ?: return null
    return "$label · ${node.name}"
}

@Composable
private fun DepartmentRow(appModel: AppModel, department: OrgDepartment, heads: List<Pair<String, String>>) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    val name = rememberTextFieldState(department.name)
    var nameText by remember { mutableStateOf(department.name) }
    LaunchedEffect(name) { snapshotFlow { name.text.toString() }.collect { nameText = it } }
    var head by remember { mutableStateOf(department.headSessionId.orEmpty()) }
    var confirming by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val dirty = nameText.trim() != department.name || head != department.headSessionId.orEmpty()
    fun run(block: suspend (ApiClient) -> Unit) {
        busy = true
        error = null
        scope.launch {
            error = write(appModel.api, block)
            busy = false
            confirming = false
        }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag("org-department-row-${department.id}"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FormInput(name, "", Modifier.weight(1f).testTag("org-department-name"), height = 32.dp)
            IconBtn(ProductIcon.Trash2, "Delete ${department.name}", Modifier.testTag("org-department-delete")) { confirming = true }
        }
        SelectField(head, listOf(SelectOption("", "No head")) + heads.map { SelectOption(it.first, it.second) }, { head = it }, Modifier.fillMaxWidth().testTag("org-department-head"))
        error?.let { T(it, 12f, tokens.error.color, maxLines = 3) }
        if (confirming) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                T("Delete this department? Its agents stay, in no department.", 12f, tokens.text2.color, Modifier.weight(1f), maxLines = 3)
                OrgButton("Keep") { confirming = false }
                OrgButton("Delete", modifier = Modifier.testTag("org-department-confirm-delete"), danger = true, enabled = !busy) { run { it.deleteOrgDepartment(department.id) } }
            }
        } else if (dirty) {
            OrgButton("Save", if (busy) ProductIcon.Loader2 else null, Modifier.testTag("org-department-save"), primary = true, enabled = !busy && nameText.isNotBlank()) {
                run { it.updateOrgDepartment(department.id, name = nameText.trim(), changeHead = true, headSessionId = head.ifEmpty { null }) }
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.borderSoft.color))
}

/** A project's departments (`OrgDepartmentsDialog`): create, rename, choose the head, delete. */
@Composable
fun OrgDepartmentsPanel(appModel: AppModel, model: OrgTreeModel, initial: String, onClose: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    // Registered projects too: one with no manager, agent or department is not on the chart yet.
    val names = remember(appModel.projects, model, initial) {
        (appModel.projects.map { it.name } + model.projects.map { it.name } + initial).filter { it.isNotEmpty() }.distinct()
    }
    var picked by remember { mutableStateOf(initial) }
    val project = picked.ifEmpty { names.firstOrNull().orEmpty() }
    val departments = model.projects.firstOrNull { it.name == project }?.departments.orEmpty()
    val heads = model.nodes.values
        .filter { it.projectName == project && (it.kind == OrgNodeKind.MANAGER || (it.kind == OrgNodeKind.AGENT && !it.archived)) }
        .map { it.id to it.name }
    val name = rememberTextFieldState()
    var nameText by remember { mutableStateOf("") }
    LaunchedEffect(name) { snapshotFlow { name.text.toString() }.collect { nameText = it } }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxWidth().testTag("org-departments")) {
        OrgField("Project") { SelectField(project, names.map { SelectOption(it, it) }, { picked = it }, Modifier.fillMaxWidth().testTag("org-dept-project")) }
        if (departments.isEmpty()) T("No departments in $project yet.", 12f, tokens.text3.color, Modifier.padding(vertical = 12.dp))
        for (d in departments) {
            androidx.compose.runtime.key(d.id + ":" + d.name + ":" + d.headSessionId) { DepartmentRow(appModel, d, heads) }
        }
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FormInput(name, "New department", Modifier.weight(1f).testTag("org-new-department"), height = 32.dp)
            OrgButton(
                "Add", if (busy) ProductIcon.Loader2 else ProductIcon.Plus, Modifier.testTag("org-submit-add-department"), primary = true,
                enabled = nameText.isNotBlank() && !busy && departments.size < ORG_MAX_DEPARTMENTS_PER_PROJECT &&
                    nameText.trim().length <= ORG_DEPARTMENT_NAME_MAX * 2,
            ) {
                busy = true
                error = null
                scope.launch {
                    val refused = write(appModel.api) { it.createOrgDepartment(project, nameText.trim()) }
                    if (refused == null) name.setTextAndPlaceCursorAtEnd("") else error = refused
                    busy = false
                }
            }
        }
        error?.let { T(it, 12f, tokens.error.color, Modifier.padding(top = 8.dp).testTag("org-form-error"), maxLines = 3) }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End) { OrgButton("Close", onClick = onClose) }
    }
}

/** The form for [dialog] in its shell; [onClose] when it is done or dismissed. */
@Composable
fun OrgDialogHost(appModel: AppModel, dialog: OrgDialog, model: OrgTreeModel, agentIds: Set<String>, onClose: () -> Unit) {
    when (dialog) {
        is OrgDialog.Add -> OrgSheet(if (dialog.manager) "Title and icon for the manager" else "Add agent", onClose) { OrgAddAgentPanel(appModel, model, agentIds, dialog, onClose) }
        is OrgDialog.Departments -> OrgSheet("Departments", onClose) { OrgDepartmentsPanel(appModel, model, dialog.project, onClose) }
        else -> {
            val title = orgMemberDialogTitle(dialog, model)
            if (title == null) {
                // The node left the chart while its form was asked for.
                LaunchedEffect(dialog) { onClose() }
                return
            }
            OrgSheet(title, onClose) { OrgMemberPanel(appModel, dialog, model, onClose) }
        }
    }
}
