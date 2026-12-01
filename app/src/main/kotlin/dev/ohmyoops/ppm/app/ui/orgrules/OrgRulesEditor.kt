package dev.ohmyoops.ppm.app.ui.orgrules

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.PpmTextField
import dev.ohmyoops.ppm.app.ui.org.OrgButton
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.app.ui.tasks.txt
import dev.ohmyoops.ppm.client.OrgRulesLayerDetail
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.org.layerSaveNote
import dev.ohmyoops.ppm.state.org.layerSizeLine
import dev.ohmyoops.ppm.state.org.measureLayerEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

/**
 * The editor for one layer (`LayerEditor`): the user types the rules, sees which lines the save adds
 * and removes against the rules in force, how big the layer is against its limit, and who will
 * receive the change. Saving is approving: it applies at once, with no card. Starts from the rules
 * in force whole, so a line an AI added and the user keeps becomes approved by saving.
 *
 * The text lives in a [TextFieldState] and is measured (bytes, diff) off the main thread once per
 * change, so typing in a 16 KB layer never waits on the diff.
 */
@Composable
fun OrgRulesLayerEditor(
    detail: OrgRulesLayerDetail,
    busy: Boolean,
    error: String?,
    onSave: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val layer = detail.layer
    val accepted = layer.accepted
    // Starts again when the layer being edited is another one, never on a refresh of the same one.
    val state = remember(layer.scope) { TextFieldState(accepted) }
    var measure by remember(layer.scope) { mutableStateOf(measureLayerEdit(accepted, accepted, layer.scope.kind)) }
    LaunchedEffect(state, accepted) {
        snapshotFlow { state.text.toString() }.collectLatest { text ->
            measure = withContext(Dispatchers.Default) { measureLayerEdit(accepted, text, layer.scope.kind) }
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(layer.scope) { runCatching { focus.requestFocus() } }

    Column(modifier.fillMaxWidth().testTag("org-rules-editor"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.width(3.dp).heightIn(min = 16.dp).clip(RoundedCornerShape(2.dp)).background(layerSwatch(tokens, layer.scope.kind)))
            T("Edit ${layer.label}", 14f, tokens.text.color, weight = FontWeight.Bold)
            T(layer.who, 11f, tokens.text3.color, Modifier.weight(1f))
        }
        val shape = RoundedCornerShape(8.dp)
        Box(
            Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(min = 160.dp, max = if (mobile) 320.dp else 420.dp)
                .clip(shape).background(tokens.panel2.color).cssBorder(tokens.border.color, shape),
        ) {
            PpmTextField(
                state = state,
                placeholder = "",
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp).padding(12.dp).testTag("org-rules-textarea"),
                style = ppmText(13f, kind = FontKind.MONO, lineHeight = 20f),
                desktopStyle = ppmText(12f, kind = FontKind.MONO, lineHeight = 19f),
                lineLimits = TextFieldLineLimits.MultiLine(),
                focusRequester = focus,
            )
        }
        T(layerSizeLine(measure.bytes, measure.over, layer.scope.kind), 11f, if (measure.over) tokens.error.color else tokens.text3.color, Modifier.testTag("org-rules-size"))
        if (!measure.edited.isEmpty) {
            Column(Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState()).testTag("org-rules-diff")) {
                BasicText(
                    "Changes against the rules in force",
                    Modifier.fillMaxWidth().background(tokens.surfaceHover.color).padding(horizontal = 12.dp, vertical = 4.dp),
                    style = txt(11f, tokens.text2.color, FontWeight.SemiBold),
                )
                ChangedLines(measure.edited.added, measure.edited.removed, "org-rules-diff-lines")
            }
        }
        val noteShape = RoundedCornerShape(8.dp)
        Row(
            Modifier.fillMaxWidth().clip(noteShape).background(tokens.panel2.color).cssBorder(tokens.borderSoft.color, noteShape).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PpmIcon(ProductIcon.Info, 14.dp, tokens.text2.color, Modifier.padding(top = 2.dp))
            BasicText(layerSaveNote(layer.scope, detail.receivers), Modifier.weight(1f), style = txt(12f, tokens.text2.color, lineHeight = 18f))
        }
        error?.let { T(it, 12f, tokens.error.color, Modifier.testTag("org-rules-error"), maxLines = 4) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)) {
            OrgButton("Cancel", modifier = Modifier.testTag("org-rules-cancel"), enabled = !busy, onClick = onCancel)
            OrgButton(
                "Save", ProductIcon.Check, Modifier.testTag("org-rules-save"), primary = true,
                enabled = !busy && !measure.over && !measure.unchanged,
            ) {
                // The shown measure may trail the last keystroke by a frame: judge the text as it is now.
                val text = state.text.toString()
                val now = measureLayerEdit(accepted, text, layer.scope.kind)
                if (!now.over && !now.unchanged) onSave(text)
            }
        }
    }
}
