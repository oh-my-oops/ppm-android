package dev.ohmyoops.ppm.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.MenuItem
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.SessionCollabPairLimits
import dev.ohmyoops.ppm.state.settings.LimitOverrideDraft
import dev.ohmyoops.ppm.state.settings.parseLimitOverrideDraft

/**
 * "Limits for one project or pair" (`SessionCollabPairLimitsList`): a limit on automatic messages
 * in place of the one for everyone. [reads] counts successful reads, so a field takes the server's
 * value again after each. [onSave] gets the `ai.session_collab` map that changed
 * (`projectPairLimits` or `pairLimits`), one entry, null to remove it.
 */
@Composable
internal fun SessionCollabPairLimitsList(
    data: SessionCollabPairLimits?,
    error: String?,
    reads: Int,
    onSave: (map: String, id: String, limit: Int?) -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val note = ppmText(11f, lineHeight = 16f).copy(color = tokens.text3.color)
    val heading = ppmText(11.5f).copy(color = tokens.text3.color)
    if (data == null) {
        BasicText(
            if (error != null) "Could not read the limits: $error" else "Reading the limits…",
            style = if (error != null) note.copy(color = tokens.error.color) else note,
        )
        return
    }
    var added by remember { mutableStateOf(emptySet<String>()) }
    val shown = data.projects.filter { it.limit != null || it.name in added }
    val addable = data.projects.filter { it.limit == null && it.name !in added }
    val everyone = data.global.toString()

    Column(Modifier.fillMaxWidth().testTag("pair-limits"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText("Limits for one project or pair", style = ppmText(13f).copy(color = tokens.text.color))
            BasicText(
                "Automatic messages in ${data.windowMinutes} minutes, in place of the ${data.global} above. 0–200; 0 means no limit. Empty uses the limit above." +
                    if (data.pairLimitOn) "" else " Automatic messages between chats are not limited right now.",
                style = note,
            )
        }

        BasicText("Projects", style = heading)
        for (project in shown) {
            LimitRow(project.name, null, project.limit, everyone, reads, "pair-limit-project-${project.name}") { limit ->
                if (limit == null) added = added - project.name
                if (limit != project.limit) onSave("projectPairLimits", project.name, limit)
            }
        }
        if (addable.isNotEmpty()) {
            var open by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(8.dp)
            BasicText(
                "Set for a project…",
                style = ppmText(12f).copy(color = tokens.text2.color),
                modifier = Modifier
                    .testTag("pair-limit-add-project")
                    .semantics { contentDescription = "Set a limit for a project" }
                    .clip(shape)
                    .cssBorder(tokens.border.color, shape)
                    .clickable { open = !open }
                    .padding(horizontal = 10.dp, vertical = if (LocalPpmMobile.current) 12.dp else 8.dp),
            )
            // Opened in place rather than in a popup: the settings pane already scrolls.
            if (open) {
                Column(Modifier.fillMaxWidth().cssBorder(tokens.border.color, shape).heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    for (project in addable) {
                        MenuItem(project.name, onClick = {
                            open = false
                            added = added + project.name
                        })
                    }
                }
            }
        }

        BasicText("Pairs", style = heading)
        if (data.pairs.isEmpty()) BasicText("No two chats have messaged each other yet.", style = note)
        for (pair in data.pairs) {
            val first = pair.titles.getOrNull(0).orEmpty().ifEmpty { "Untitled chat" }
            val second = pair.titles.getOrNull(1).orEmpty().ifEmpty { "Untitled chat" }
            LimitRow("$first ↔ $second", "${pair.project} · ${pair.used} used in this window", pair.limit, everyone, reads, "pair-limit-pair-${pair.key}") { limit ->
                if (limit != pair.limit) onSave("pairLimits", pair.key, limit)
            }
        }
    }
}

@Composable
private fun LimitRow(
    label: String,
    note: String?,
    limit: Int?,
    placeholder: String,
    reads: Int,
    tag: String,
    onCommit: (Int?) -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val stored = limit?.toString().orEmpty()
    var draft by remember { mutableStateOf(stored) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(stored, reads) { if (!focused) draft = stored }
    val commit = {
        when (val parsed = parseLimitOverrideDraft(draft)) {
            is LimitOverrideDraft.Save -> {
                draft = parsed.limit?.toString().orEmpty()
                onCommit(parsed.limit)
            }
            LimitOverrideDraft.Revert -> draft = stored
        }
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = ppmText(13f).copy(color = tokens.text.color))
            if (note != null) {
                BasicText(note, maxLines = 1, overflow = TextOverflow.Ellipsis, style = ppmText(11f).copy(color = tokens.text3.color))
            }
        }
        val shape = RoundedCornerShape(8.dp)
        val textStyle = ppmText(if (mobile) 16f else 12f).copy(color = tokens.text.color)
        BasicTextField(
            value = draft,
            onValueChange = { draft = it.filter { c -> c.isDigit() || c == '.' || c == '-' } },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { commit() }),
            textStyle = textStyle,
            cursorBrush = SolidColor(tokens.accent.color),
            modifier = Modifier
                .width(72.dp)
                .testTag(tag)
                .semantics { contentDescription = label }
                .onFocusChanged {
                    if (focused && !it.isFocused) commit()
                    focused = it.isFocused
                }
                .clip(shape)
                .background(tokens.bgSolid.color)
                .cssBorder(tokens.border.color, shape)
                .padding(horizontal = 10.dp, vertical = if (mobile) 12.dp else 8.dp),
            decorationBox = { field ->
                Box {
                    if (draft.isEmpty()) BasicText(placeholder, style = textStyle.copy(color = tokens.text3.color))
                    field()
                }
            },
        )
        Box(
            Modifier
                .size(if (mobile) 44.dp else 28.dp)
                .testTag("$tag-clear")
                .semantics { contentDescription = "Use the limit above for $label" }
                .alpha(if (limit == null) 0.3f else 1f)
                .clip(shape)
                .clickable(enabled = limit != null) {
                    draft = ""
                    onCommit(null)
                },
            contentAlignment = Alignment.Center,
        ) {
            BasicText("✕", style = ppmText(12f).copy(color = tokens.text3.color))
        }
    }
}
