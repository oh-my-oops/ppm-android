package dev.ohmyoops.ppm.app.ui.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.BottomSheet
import dev.ohmyoops.ppm.app.ui.PpmTextField
import dev.ohmyoops.ppm.app.ui.icon
import dev.ohmyoops.ppm.app.ui.osexplorer.HostExplorerDialog
import dev.ohmyoops.ppm.client.aiSettings
import dev.ohmyoops.ppm.client.projectPermissions
import dev.ohmyoops.ppm.client.revokeProjectBypass
import dev.ohmyoops.ppm.client.saveProjectPermissions
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.cssScrollY
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.ApprovalStrictness
import dev.ohmyoops.ppm.protocol.CHAT_MODE_LABELS
import dev.ohmyoops.ppm.protocol.CHAT_PERMISSION_MODES
import dev.ohmyoops.ppm.protocol.isChatPermissionMode
import dev.ohmyoops.ppm.protocol.splitProductionMarkers
import dev.ohmyoops.ppm.state.PermissionMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What each mode does, under its name (`DESCRIPTIONS` in project-chat-mode-dialog.tsx). */
private val DESCRIPTIONS = mapOf(
    "plan" to "Plans first; makes no changes until you approve the plan.",
    "default" to "Asks you before each edit and each command.",
    "acceptEdits" to "Edits files without asking; asks before commands.",
    "bypassPermissions" to "Runs every tool without asking, except the calls that always ask.",
)

private const val BYPASS_NOTE = "Every new chat here, and every chat they open, will run commands and edit files without asking you first. " +
    "Messages to people, production, hard-to-undo deletes, money, secrets and permission changes still ask."

private const val ALWAYS_ASK = "Messages to people, production, hard-to-undo deletes, money, secrets and permission changes always ask."

/** The Bypass approval's date as `new Date(at).toLocaleDateString()` writes it; the raw value when it does not parse. */
internal fun bypassApprovalDate(at: String, zone: ZoneId = ZoneId.systemDefault()): String =
    try {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).format(Instant.parse(at).atZone(zone))
    } catch (_: Exception) {
        at
    }

/**
 * Project menu → Permissions (`project-chat-mode-dialog.tsx`): the mode every new chat of one project
 * starts in, "Provider's default" keeping today's behaviour; the Bypass approval a mode card recorded,
 * with Revoke; and Smart's strictness and production words and hosts there. Existing chats keep their
 * own mode. A centred dialog on a tablet, a bottom sheet on a phone with its buttons stacked at the
 * bottom. A server without the route shows its error in the dialog and saves nothing.
 */
@Composable
internal fun ProjectPermissionsDialog(model: AppModel, project: String, onClose: () -> Unit) {
    val api = model.api ?: return
    val mobile = LocalPpmMobile.current
    // The dialog's own: it cannot be closed while a save runs, and a revoke left running has nothing to update.
    val scope = rememberCoroutineScope()
    var loading by remember(project) { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var revoking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var saved by remember(project) { mutableStateOf<String?>(null) }
    var choice by remember(project) { mutableStateOf<String?>(null) }
    var providerDefault by remember(project) { mutableStateOf<String?>(null) }
    var bypassAllowedAt by remember(project) { mutableStateOf<String?>(null) }
    var strictness by remember(project) { mutableStateOf(ApprovalStrictness.DEFAULT) }
    var savedStrictness by remember(project) { mutableStateOf(ApprovalStrictness.DEFAULT) }
    var savedKeywords by remember(project) { mutableStateOf("") }
    var savedHosts by remember(project) { mutableStateOf("") }
    val keywords = rememberTextFieldState()
    val hosts = rememberTextFieldState()
    LaunchedEffect(project) {
        loading = true
        error = null
        try {
            val settings = api.projectPermissions(project)
            val ai = try {
                api.aiSettings()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            saved = settings.defaultMode
            choice = settings.defaultMode
            bypassAllowedAt = settings.bypassApprovedAt
            strictness = settings.strictness
            savedStrictness = settings.strictness
            savedKeywords = settings.productionKeywords.joinToString(", ")
            savedHosts = settings.productionHosts.joinToString(", ")
            keywords.setTextAndPlaceCursorAtEnd(savedKeywords)
            hosts.setTextAndPlaceCursorAtEnd(savedHosts)
            providerDefault = ai?.providers?.get(ai.defaultProvider)?.permissionMode?.takeIf(::isChatPermissionMode)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "Could not load the project's settings"
        } finally {
            loading = false
        }
    }
    val changed = choice != saved || strictness != savedStrictness ||
        keywords.text.toString() != savedKeywords || hosts.text.toString() != savedHosts
    fun close() {
        if (!saving) onClose()
    }
    fun save() {
        if (saving || loading || !changed) return
        saving = true
        error = null
        scope.launch {
            try {
                api.saveProjectPermissions(
                    project, choice, strictness,
                    splitProductionMarkers(keywords.text.toString()), splitProductionMarkers(hosts.text.toString()),
                )
                model.toast(ErrorToastMessage("Saved permissions for $project", kind = ErrorToastMessage.Kind.SUCCESS))
                onClose()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Could not save"
            } finally {
                saving = false
            }
        }
    }
    fun revoke() {
        if (revoking) return
        revoking = true
        error = null
        scope.launch {
            try {
                api.revokeProjectBypass(project)
                bypassAllowedAt = null
                model.toast(ErrorToastMessage("Moving a chat in $project to Bypass asks you again", kind = ErrorToastMessage.Kind.SUCCESS))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: "Could not revoke"
            } finally {
                revoking = false
            }
        }
    }

    val title = "Project permissions"
    val description = "How chats in $project ask you. Chats that already exist keep their own mode."
    val body: @Composable ColumnScope.() -> Unit = {
        PermissionsBody(
            choice = choice,
            onChoice = { choice = it },
            providerDefault = providerDefault,
            bypassAllowedAt = bypassAllowedAt,
            revoking = revoking,
            onRevoke = ::revoke,
            strictness = strictness,
            onStrictness = { strictness = it },
            keywords = keywords,
            hosts = hosts,
            error = error,
        )
    }
    val canSave = !saving && !loading && changed
    val saveLabel = if (saving) "Saving…" else "Save"
    if (mobile) {
        val tokens = LocalPpmTokens.current
        val screen = LocalConfiguration.current.screenHeightDp
        BottomSheet(onDismiss = ::close, dismissible = !saving) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = (screen * 0.85f).dp).padding(16.dp).testTag("project-permissions"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column {
                    BasicText(title, style = ppmText(16f, FontWeight.SemiBold).copy(color = tokens.text.color))
                    BasicText(description, Modifier.padding(top = 4.dp), style = ppmText(14f).copy(color = tokens.text2.color))
                }
                Column(Modifier.fillMaxWidth().heightIn(max = (screen * 0.55f).dp).cssScrollY()) { body() }
                // The web's `flex-col-reverse`: Save above Cancel, each the sheet's width.
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DialogButton(saveLabel, primary = true, enabled = canSave, modifier = Modifier.fillMaxWidth(), onClick = ::save)
                    DialogButton("Cancel", enabled = !saving, modifier = Modifier.fillMaxWidth(), onClick = ::close)
                }
            }
        }
    } else {
        HostExplorerDialog(title, description, ::close) {
            Column(Modifier.fillMaxWidth().testTag("project-permissions")) { body() }
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                DialogButton("Cancel", enabled = !saving, onClick = ::close)
                DialogButton(saveLabel, primary = true, enabled = canSave, onClick = ::save)
            }
        }
    }
}

@Composable
private fun PermissionsBody(
    choice: String?,
    onChoice: (String?) -> Unit,
    providerDefault: String?,
    bypassAllowedAt: String?,
    revoking: Boolean,
    onRevoke: () -> Unit,
    strictness: ApprovalStrictness,
    onStrictness: (ApprovalStrictness) -> Unit,
    keywords: TextFieldState,
    hosts: TextFieldState,
    error: String?,
) {
    val tokens = LocalPpmTokens.current
    Column(Modifier.fillMaxWidth().semantics { contentDescription = "New chats start in" }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText("New chats start in", style = ppmText(13f, FontWeight.Medium).copy(color = tokens.text.color))
        ModeOption(
            selected = choice == null,
            icon = ProductIcon.Hand,
            title = "Provider's default",
            description = "Whatever Settings → AI Provider says" + (providerDefault?.let { " (now " + CHAT_MODE_LABELS[it] + ")" } ?: "") + ".",
        ) { onChoice(null) }
        for (mode in CHAT_PERMISSION_MODES) {
            ModeOption(
                selected = choice == mode,
                icon = PermissionMode.of(mode)?.icon ?: ProductIcon.Hand,
                title = CHAT_MODE_LABELS[mode] ?: mode,
                description = DESCRIPTIONS[mode].orEmpty(),
            ) { onChoice(mode) }
        }
        if (choice == "bypassPermissions") {
            BasicText(
                BYPASS_NOTE, Modifier.padding(top = 4.dp).testTag("project-bypass-note"),
                style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.warning.color),
            )
        }
        BasicText(
            "A chat another chat opens takes the higher of its creator's mode and this one.",
            Modifier.padding(top = 4.dp),
            style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color),
        )
        if (bypassAllowedAt != null) {
            val shape = RoundedCornerShape(6.dp)
            Row(
                Modifier
                    .padding(top = 4.dp)
                    .fillMaxWidth()
                    .testTag("project-bypass-approval")
                    .background(tokens.warning.opacity(0.1).color, shape)
                    .cssBorder(tokens.warning.opacity(0.4).color, shape)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicText(
                    "You allowed Bypass for this project's chats on " + bypassApprovalDate(bypassAllowedAt) +
                        ": PPM Assistant and the manager chat move a chat here to Bypass without asking.",
                    Modifier.weight(1f),
                    style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text.color),
                )
                DialogButton(if (revoking) "Revoking…" else "Revoke", enabled = !revoking, onClick = onRevoke)
            }
        }
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(1.dp).background(tokens.border.color))
        Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ApprovalFields(strictness, onStrictness, keywords, hosts)
        }
        error?.let { BasicText(it, Modifier.testTag("project-permissions-error"), style = ppmText(12f, lineHeight = 16f).copy(color = tokens.error.color)) }
    }
}

/** One choice (`ModeOption`): a bordered row, lit when chosen, with a check. */
@Composable
private fun ModeOption(selected: Boolean, icon: ProductIcon, title: String, description: String, onSelect: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (selected) Modifier.background(tokens.accentWash.color) else Modifier)
            .cssBorder(if (selected) tokens.accent.color else tokens.border.color, shape)
            .ppmClickable(pressedColor = tokens.panel2.color, role = Role.RadioButton, onClick = onSelect)
            .semantics(mergeDescendants = true) { this.selected = selected }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.padding(top = 2.dp)) { PpmIcon(icon, 16.dp, tokens.text2.color) }
        Column(Modifier.weight(1f)) {
            BasicText(title, style = ppmText(13f, FontWeight.Medium).copy(color = tokens.text.color))
            BasicText(description, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
        }
        if (selected) Box(Modifier.padding(top = 2.dp)) { PpmIcon(ProductIcon.Check, 16.dp, tokens.accent.color) }
    }
}

/** `ProjectApprovalFields`: Smart's strictness in three pills, then the production words and hosts. */
@Composable
private fun ApprovalFields(strictness: ApprovalStrictness, onStrictness: (ApprovalStrictness) -> Unit, keywords: TextFieldState, hosts: TextFieldState) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText("Smart judge", style = ppmText(13f, FontWeight.Medium).copy(color = tokens.text.color))
        Row(Modifier.fillMaxWidth().semantics { contentDescription = "Smart judge strictness" }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (level in ApprovalStrictness.entries) {
                val on = level == strictness
                val shape = RoundedCornerShape(999.dp)
                Box(
                    Modifier
                        .weight(1f)
                        .height(if (mobile) 26.dp else 28.dp)
                        .clip(shape)
                        .then(if (on) Modifier.background(tokens.accentWash.color) else Modifier)
                        .cssBorder(if (on) tokens.accent.color else tokens.border.color, shape)
                        .ppmClickable(pressedColor = tokens.panel2.color, role = Role.RadioButton) { onStrictness(level) }
                        .semantics(mergeDescendants = true) { selected = on }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(level.label, style = ppmText(11.5f, FontWeight.Medium).copy(color = if (on) tokens.accent.color else tokens.text2.color), maxLines = 1)
                }
            }
        }
        BasicText(strictness.description + " " + ALWAYS_ASK, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
    }
    MarkerField("Production words", "prod, live, customer-a", keywords, null)
    MarkerField(
        "Production hosts", "db.example.com, api.example.com", hosts,
        "A call that names one of these always asks in Smart and Ask, and in Bypass when Settings → Approvals says so.",
    )
}

@Composable
private fun MarkerField(label: String, placeholder: String, state: TextFieldState, note: String?) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(label, style = ppmText(13f, FontWeight.Medium).copy(color = tokens.text.color))
        PpmTextField(
            state, placeholder,
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(tokens.bgSolid.color)
                .cssBorder(tokens.border.color, shape)
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .semantics { contentDescription = label },
            style = ppmText(13f, lineHeight = 18f),
        )
        note?.let { BasicText(it, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color)) }
    }
}

/** The dialog's buttons (`TEXT_BUTTON`): 28 dp, 26 on a phone, fully rounded; primary filled, others outlined. */
@Composable
private fun DialogButton(label: String, primary: Boolean = false, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(999.dp)
    val fg = if (primary) tokens.accentFg.color else tokens.text.color
    Box(
        modifier
            .height(if (LocalPpmMobile.current) 26.dp else 28.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(shape)
            .then(if (primary) Modifier.background(tokens.accent.color) else Modifier.cssBorder(tokens.border.color, shape))
            .ppmClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            label,
            style = ppmText(11.5f, FontWeight.Medium).copy(color = fg, textAlign = TextAlign.Center),
            maxLines = 1,
        )
    }
}
