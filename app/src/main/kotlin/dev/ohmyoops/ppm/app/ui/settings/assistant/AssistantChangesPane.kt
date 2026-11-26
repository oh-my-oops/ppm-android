package dev.ohmyoops.ppm.app.ui.settings.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.PpmSwitch
import dev.ohmyoops.ppm.app.ui.assistant.CardButton
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.setAssistantSettingsTools
import dev.ohmyoops.ppm.client.settingChanges
import dev.ohmyoops.ppm.client.undoSettingChange
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.SETTING_CHANGES_EVENT
import dev.ohmyoops.ppm.protocol.SettingChange
import dev.ohmyoops.ppm.protocol.SettingChangesFilter
import dev.ohmyoops.ppm.protocol.SettingChangesList
import dev.ohmyoops.ppm.protocol.filterSettingChanges
import dev.ohmyoops.ppm.protocol.settingChangeBadges
import dev.ohmyoops.ppm.protocol.settingUndoNote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal const val SETTINGS_TOOLS_LABEL = "Let the Assistant change settings"
internal const val SETTINGS_TOOLS_NOTE = "It can change PPM's settings and install Whisper, language servers and drivers. In Full mode ordinary " +
    "settings change without a card; permissions, security, accounts and installs always ask. Tokens and passwords are never read or written."

private val CHANGE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM d, HH:mm", Locale.ENGLISH)

/** A change's time, as the list shows it ("Nov 21, 04:12"). */
internal fun changeTime(at: Long, zone: ZoneId = ZoneId.systemDefault()): String = CHANGE_TIME.format(Instant.ofEpochMilli(at).atZone(zone))

/**
 * Settings → PPM Assistant → Changes (`assistant-settings-changes-section.tsx`): the switch that lets
 * the Assistant change settings, and every setting it changed (installs and removals too), newest
 * first, each with Undo while the value is still the one it set. Undo here is the user's own press,
 * so it needs no card. Reads again on `assistant:settings_changes_changed` and after `/ws/global`
 * reconnects. A server without the route shows its error in the pane.
 */
@Composable
internal fun AssistantChangesPane(model: AppModel, api: ApiClient) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    var view by remember(api) { mutableStateOf<SettingChangesList?>(null) }
    var error by remember(api) { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf(SettingChangesFilter.ALL) }
    var loads by remember { mutableIntStateOf(0) }
    LaunchedEffect(api, loads) {
        try {
            view = api.settingChanges()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }
    val events = model.events
    DisposableEffect(events) {
        val offEvent = events?.onAssistantEvent { type, _ -> if (type == SETTING_CHANGES_EVENT) loads++ }
        val offReady = events?.onGlobalReady { loads++ }
        onDispose {
            offEvent?.invoke()
            offReady?.invoke()
        }
    }

    fun act(failure: String, work: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage(failure, e.message ?: e.toString()))
            } finally {
                try {
                    view = api.settingChanges()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                busy = false
            }
        }
    }

    val v = view
    if (v == null) {
        AsstLoading(error)
        return
    }
    Column(Modifier.fillMaxWidth().testTag("assistant-settings-changes"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AsstCard(ProductIcon.History, "Settings the Assistant changes") {
            AsstLine(SETTINGS_TOOLS_LABEL, SETTINGS_TOOLS_NOTE, Modifier.testTag("settings-tools-line")) {
                PpmSwitch(v.enabled, { on -> act("Could not save") { api.setAssistantSettingsTools(on) } }, enabled = !busy)
            }
        }
        AsstCard(ProductIcon.History, "Changes", aside = { BasicText("Kept 90 days", style = asstNote()) }) {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (f in SettingChangesFilter.entries) FilterChip(f.label, f == filter, "changes-filter-" + f.id) { filter = f }
            }
            val shown = filterSettingChanges(v.changes, filter)
            AsstDivider()
            if (shown.isEmpty()) {
                BasicText(
                    if (v.changes.isNotEmpty()) "Nothing here." else "The Assistant has not changed any setting yet.",
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 24.dp).testTag("changes-empty"),
                    style = ppmText(13f).copy(color = tokens.text3.color, textAlign = androidx.compose.ui.text.style.TextAlign.Center),
                )
            } else {
                shown.forEachIndexed { i, c ->
                    if (i > 0) AsstDivider()
                    ChangeRow(c, busy) { act("Could not undo") { api.undoSettingChange(c.id) } }
                }
            }
            AsstDivider()
            BasicText(
                "Secrets are never listed here: a change that removed one says so, without its value.",
                Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                style = asstNote(),
            )
        }
    }
}

@Composable
private fun FilterChip(label: String, on: Boolean, tag: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(999.dp)
    Box(
        Modifier
            .heightIn(min = if (mobile) 36.dp else 30.dp)
            .background(if (on) tokens.accent.opacity(0.15).color else androidx.compose.ui.graphics.Color.Transparent, shape)
            .cssBorder((if (on) tokens.accent else tokens.border).color, shape)
            .ppmClickable(shape = shape, role = Role.Tab, onClick = onClick)
            .semantics { selected = on }
            .padding(horizontal = 12.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = ppmText(12f).copy(color = (if (on) tokens.text else tokens.text2).color))
    }
}

@Composable
private fun ChangeRow(change: SettingChange, busy: Boolean, onUndo: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val note = settingUndoNote(change) { changeTime(it) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).testTag("setting-change-row-${change.id}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(change.label, Modifier.weight(1f), style = ppmText(14f, FontWeight.Medium).copy(color = tokens.text.color))
            BasicText(changeTime(change.at), style = ppmText(12f).copy(color = tokens.text3.color))
        }
        if (change.kind == "setting") {
            BasicText(
                buildAnnotatedString {
                    withStyle(SpanStyle(color = tokens.text2.color, textDecoration = TextDecoration.LineThrough)) { append(change.beforeText.orEmpty()) }
                    withStyle(SpanStyle(color = tokens.text3.color)) { append("  →  ") }
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(change.afterText.orEmpty()) }
                },
                style = ppmText(14f).copy(color = tokens.text.color),
            )
        } else {
            BasicText(change.afterText.orEmpty(), style = ppmText(14f).copy(color = tokens.text.color))
        }
        change.note?.let { BasicText(it, style = ppmText(12f).copy(color = tokens.text2.color, fontStyle = FontStyle.Italic)) }
        note?.let { BasicText(it, Modifier.testTag("setting-change-undo-note-${change.id}"), style = ppmText(12f).copy(color = tokens.text3.color)) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (b in settingChangeBadges(change)) AsstPill(b.label, warning = b.tone == "full", accent = b.tone == "card")
            }
            if (change.undo == null) {
                CardButton("Undo", onUndo, Modifier.testTag("undo-setting-change-${change.id}"), icon = ProductIcon.Undo2, enabled = !busy)
            }
        }
    }
}
