package dev.ohmyoops.ppm.app.ui.settings.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.assistant.CardButton
import dev.ohmyoops.ppm.app.ui.assistant.CardButtonVariant
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.MANAGER_SPEC_ACTIONS_CHANGED_EVENT
import dev.ohmyoops.ppm.client.ManagerSpecAction
import dev.ohmyoops.ppm.client.ManagerSpecHistory
import dev.ohmyoops.ppm.client.managerSpecActions
import dev.ohmyoops.ppm.client.revokeManagerSpecs
import dev.ohmyoops.ppm.client.undoManagerSpecAction
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private fun errorText(e: Exception) = e.message ?: e.toString()

/** "Nov 28, 07:56" (`when` of manager-spec-history-dialog.tsx). */
internal fun managerActionTime(at: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
    Instant.ofEpochMilli(at).atZone(zone).format(DateTimeFormatter.ofPattern("MMM d, HH:mm", locale))

/** The line under an action's summary: when, which spec, and whether it was taken back. */
internal fun managerActionMeta(a: ManagerSpecAction, zone: ZoneId = ZoneId.systemDefault()): String =
    managerActionTime(a.at, zone) + (a.specSlug.takeIf { it.isNotEmpty() }?.let { " · specs/$it" } ?: "") + (if (a.undoneAt != null) " · taken back" else "")

/**
 * "Spec history" of a project's manager chat (`manager-spec-history-dialog.tsx`): whether it
 * manages the project's specs for the user (allowed once, on a card in the manager chat; revoked
 * here), and every Spec mode action it took with its reason, newest first. An approval it gave can
 * be taken back while nothing after it was approved: the document then waits for the user again.
 * Re-reads on `assistant:manager_spec_actions_changed`.
 */
@Composable
internal fun ManagerSpecHistoryDialog(model: AppModel, api: ApiClient, projectName: String, onChanged: () -> Unit, onClose: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    var data by remember(projectName) { mutableStateOf<ManagerSpecHistory?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var reads by remember { mutableIntStateOf(0) }

    LaunchedEffect(api, projectName, reads) {
        try {
            data = api.managerSpecActions(projectName)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            model.toast(ErrorToastMessage("Could not load the spec history", errorText(e)))
        }
    }
    val events = model.events
    DisposableEffect(events, projectName) {
        val off = events?.onAssistantEvent { type, frame ->
            if (type != MANAGER_SPEC_ACTIONS_CHANGED_EVENT) return@onAssistantEvent
            val p = frame["projectName"].string
            if (p == null || p == projectName) reads++
        }
        onDispose { off?.invoke() }
    }

    fun undo(a: ManagerSpecAction) {
        busy = "a${a.id}"
        scope.launch {
            try {
                val message = api.undoManagerSpecAction(projectName, a.id)
                model.toast(ErrorToastMessage("Approval taken back", message, kind = ErrorToastMessage.Kind.SUCCESS))
                reads++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage("Could not take it back", errorText(e)))
            } finally {
                busy = null
            }
        }
    }

    fun revoke() {
        busy = "revoke"
        scope.launch {
            try {
                api.revokeManagerSpecs(projectName)
                model.toast(ErrorToastMessage("Revoked", "The manager chat asks you again before its next spec action.", kind = ErrorToastMessage.Kind.SUCCESS))
                reads++
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage("Could not revoke", errorText(e)))
            } finally {
                busy = null
            }
        }
    }

    val d = data
    AsstDialog(
        title = "Spec history — $projectName",
        description = "What the manager chat did in Spec mode for you, with its reasons.",
        onClose = onClose,
        footer = {
            if (d?.approves == true) {
                Box(Modifier.weight(1f).testTag("manager-spec-revoke")) {
                    CardButton(if (busy == "revoke") "Revoking…" else "Revoke", ::revoke, Modifier.fillMaxWidth(), variant = CardButtonVariant.DANGER, enabled = busy == null)
                }
            }
            Box(Modifier.weight(1f).testTag("manager-spec-close")) {
                CardButton("Close", onClose, Modifier.fillMaxWidth(), variant = CardButtonVariant.PRIMARY)
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().testTag("manager-spec-history"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (d == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PpmIcon(ProductIcon.Loader2, 14.dp, tokens.text3.color, spinning = true)
                    BasicText("Loading…", style = asstNote())
                }
                return@Column
            }
            BasicText(
                if (d.approves) {
                    "The manager chat manages this project's specs for you: it approves, runs and resets like the Spec pane's buttons."
                } else {
                    "The manager chat does not manage specs now. The first time it tries, it asks you on a card in its chat."
                },
                Modifier.testTag("manager-spec-approves-" + if (d.approves) "on" else "off"),
                ppmText(14f, lineHeight = 20f).copy(color = tokens.text2.color),
            )
            if (d.actions.isEmpty()) {
                BasicText("Nothing yet.", Modifier.testTag("manager-spec-empty"), ppmText(14f, lineHeight = 20f).copy(color = tokens.text3.color))
            } else {
                val shape = RoundedCornerShape(6.dp)
                Column(Modifier.fillMaxWidth().clip(shape).cssBorder(tokens.border.color, shape)) {
                    d.actions.forEachIndexed { i, a ->
                        if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
                        ActionRow(a, busy, onUndo = { undo(a) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionRow(a: ManagerSpecAction, busy: String?, onUndo: () -> Unit) {
    val tokens = LocalPpmTokens.current
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).testTag("manager-spec-action:${a.id}"),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(
                a.summary,
                style = ppmText(14f, lineHeight = 20f).copy(
                    color = if (a.undoneAt != null) tokens.text3.color else tokens.text.color,
                    textDecoration = if (a.undoneAt != null) TextDecoration.LineThrough else null,
                ),
            )
            BasicText(managerActionMeta(a), style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color))
            a.reason.takeIf { it.isNotEmpty() }?.let {
                BasicText("“$it”", style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
            }
        }
        if (a.canUndo) {
            Box(Modifier.testTag("manager-spec-undo:${a.id}")) {
                CardButton(
                    "Undo",
                    onUndo,
                    icon = if (busy == "a${a.id}") ProductIcon.Loader2 else ProductIcon.Undo2,
                    enabled = busy == null,
                )
            }
        }
    }
}
