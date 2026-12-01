package dev.ohmyoops.ppm.app.ui.orgrules

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.BottomSheet
import dev.ohmyoops.ppm.app.ui.org.OrgButton
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.app.ui.tasks.txt
import dev.ohmyoops.ppm.client.OrgRuleScope
import dev.ohmyoops.ppm.client.OrgRulesHeldChange
import dev.ohmyoops.ppm.client.OrgRulesHistoryEntry
import dev.ohmyoops.ppm.client.OrgRulesLayerView
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ThemeTokens
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.state.org.RuleRow
import dev.ohmyoops.ppm.state.org.actorName
import dev.ohmyoops.ppm.state.org.canRestore
import dev.ohmyoops.ppm.state.org.changeLabel
import dev.ohmyoops.ppm.state.org.countRuleLines
import dev.ohmyoops.ppm.state.org.headingText
import dev.ohmyoops.ppm.state.org.heldTitle
import dev.ohmyoops.ppm.state.org.shortTime

/*
 * The Rules screen's pieces (`org-rules-layer-nav.tsx`, `org-rules-sections.tsx`,
 * `org-rules-held-change.tsx`, `org-rules-history.tsx`): the colour bar that marks which layer a
 * line came from, a layer's card in the rail and its chip, one merged line, a held change and one
 * history entry.
 */

/** The colour bar of a layer kind (`LAYER_SWATCH`): the app's own tokens, so every theme tells the five apart. */
fun layerSwatch(tokens: ThemeTokens, kind: String): Color = when (kind) {
    "global" -> tokens.accent2
    "project" -> tokens.accent
    "dept" -> tokens.info
    "reports" -> tokens.warning
    else -> tokens.success
}.color

/** A row under the section's header: no top edge, so each line between rows is drawn once. */
private val ROW_SIDES = CssSides.Horizontal + CssSides.Bottom

private fun plural(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"

@Composable
private fun Swatch(kind: String, height: Int = 14) {
    Box(Modifier.width(3.dp).height(height.dp).clip(RoundedCornerShape(2.dp)).background(layerSwatch(LocalPpmTokens.current, kind)))
}

@Composable
private fun Badge(text: String, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    BasicText(
        text,
        modifier.clip(RoundedCornerShape(4.dp)).background(tokens.warning.opacity(0.15).color).padding(horizontal = 6.dp, vertical = 1.dp),
        style = txt(10f, tokens.warning.color, FontWeight.SemiBold),
        maxLines = 1,
    )
}

/** A layer in the rail: its name, line count, who it reaches, who may change it, and a change that waits (`LayerCard`). */
@Composable
fun LayerCard(layer: OrgRulesLayerView, on: Boolean, onPick: (OrgRuleScope) -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(tokens.panel2.color)
            .border(if (on) 2.dp else 1.dp, if (on) tokens.accent.color else tokens.border.color, shape)
            .semantics { selected = on }
            .ppmClickable(shape = shape, onClickLabel = layer.label) { onPick(layer.scope) }
            .testTag("org-rules-layer-card-${layer.scope.kind}"),
    ) {
        Box(Modifier.padding(vertical = 8.dp).width(3.dp).heightIn(min = 40.dp).background(layerSwatch(tokens, layer.scope.kind)))
        Column(Modifier.weight(1f).padding(start = 11.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(layer.label, 12.5f, tokens.text.color, Modifier.weight(1f), weight = FontWeight.SemiBold)
                T(plural(layer.lines, "line"), 11f, tokens.text3.color, weight = FontWeight.Medium)
            }
            T(layer.who, 11f, tokens.text3.color)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                PpmIcon(if (layer.scope.kind == "global") ProductIcon.Lock else ProductIcon.Pencil, 12.dp, tokens.text3.color, Modifier.padding(top = 2.dp))
                T(layer.edit, 11f, tokens.text3.color, maxLines = 2)
            }
            if (layer.held != null) Badge("1 change waits", Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun Chip(label: String, on: Boolean, tag: String, kind: String?, count: Int, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(50)
    val mobile = LocalPpmMobile.current
    Row(
        Modifier.heightIn(min = if (mobile) 36.dp else 26.dp).clip(shape)
            .border(1.dp, if (on) tokens.accent.color else tokens.border.color, shape)
            .background(if (on) tokens.accentWash.color else Color.Transparent)
            .semantics { selected = on }
            .ppmClickable(shape = shape, onClickLabel = label, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 9.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        kind?.let { Swatch(it, 12) }
        BasicText(label, Modifier.widthIn(max = 112.dp), style = txt(11.5f, if (on) tokens.text.color else tokens.text2.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
        T("$count", 11.5f, tokens.text3.color)
    }
}

/** The layers as filter chips (`LayerChips`): picking one shows just that layer; [hideAll] for a page that always shows one. */
@Composable
fun LayerChips(layers: List<OrgRulesLayerView>, only: OrgRuleScope?, onOnly: (OrgRuleScope?) -> Unit, total: Int, hideAll: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("org-rules-chips"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (!hideAll) Chip("All", only == null, "org-rules-chip-all", null, total) { onOnly(null) }
        for (layer in layers) {
            Chip(layer.label, layer.scope == only, "org-rules-chip-${layer.scope.kind}", layer.scope.kind, layer.lines) { onOnly(layer.scope) }
        }
    }
}

/** A layer's heading in the merged view: name, who, "only you" for the global layer, a change that waits, and Edit. */
@Composable
fun LayerSectionHeader(layer: OrgRulesLayerView, selected: Boolean, onEdit: (OrgRuleScope) -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(tokens.surfaceHover.color)
            .cssBorder(if (selected) tokens.accent.color else tokens.borderSoft.color, shape)
            .heightIn(min = 32.dp).padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag("org-rules-section-${layer.scope.kind}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Swatch(layer.scope.kind)
        T(layer.label, 12f, tokens.text.color, weight = FontWeight.SemiBold)
        T(layer.who, 12f, tokens.text3.color, Modifier.weight(1f))
        if (layer.scope.kind == "global") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                PpmIcon(ProductIcon.Lock, 12.dp, tokens.text3.color)
                T("only you", 12f, tokens.text3.color)
            }
        }
        if (layer.held != null) Badge("1 waiting")
        OrgButton("Edit", ProductIcon.Pencil, Modifier.testTag("org-rules-edit-${layer.scope.kind}")) { onEdit(layer.scope) }
    }
}

/** One merged line with its running number and its layer's bar; a line an AI added carries a badge until approved. */
@Composable
fun RuleLine(kind: String, row: RuleRow, selected: Boolean, last: Boolean) {
    val tokens = LocalPpmTokens.current
    val shape = if (last) RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp) else RoundedCornerShape(0.dp)
    val border = if (selected) tokens.accent.color else tokens.borderSoft.color
    if (row.heading) {
        BasicText(
            headingText(row.text),
            Modifier.fillMaxWidth().clip(shape).background(tokens.panel.color).cssBorder(border, shape, sides = ROW_SIDES).padding(horizontal = 12.dp, vertical = 6.dp),
            style = txt(12f, tokens.text2.color, FontWeight.SemiBold),
        )
        return
    }
    Row(
        Modifier.fillMaxWidth().clip(shape).background(tokens.panel.color).cssBorder(border, shape, sides = ROW_SIDES)
            .testTag(if (row.added) "org-rules-line-added" else "org-rules-line"),
    ) {
        Box(Modifier.width(3.dp).heightIn(min = 28.dp).background(layerSwatch(tokens, kind)))
        Row(Modifier.weight(1f).padding(start = 9.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            T("${row.number ?: ""}", 10.5f, tokens.text3.color, Modifier.width(20.dp).padding(top = 1.dp).testTag("org-rules-line-no"), mono = true)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText(row.text, style = txt(12f, tokens.text.color, lineHeight = 18f))
                if (row.added) Badge("AI added · not approved", Modifier.testTag("org-rules-ai-added"))
            }
        }
    }
}

/** A layer with no rule lines. */
@Composable
fun EmptyLayerLine(selected: Boolean) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)
    BasicText(
        "No rules in this layer.",
        Modifier.fillMaxWidth().clip(shape).background(tokens.panel.color).cssBorder(if (selected) tokens.accent.color else tokens.borderSoft.color, shape, sides = ROW_SIDES).padding(horizontal = 12.dp, vertical = 8.dp),
        style = txt(12f, tokens.text3.color),
    )
}

/** Lines removed then added, each marked; [tag] names the list. */
@Composable
fun ChangedLines(added: List<String>, removed: List<String>, tag: String, emptyText: String? = null) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(tokens.panel.color).cssBorder(tokens.borderSoft.color, shape).testTag(tag)) {
        for (line in removed) {
            BasicText(
                "− $line",
                Modifier.fillMaxWidth().background(tokens.error.opacity(0.1).color).padding(horizontal = 12.dp, vertical = 5.dp).testTag("org-rules-diff-remove"),
                style = txt(12f, tokens.text2.color).copy(textDecoration = TextDecoration.LineThrough),
            )
        }
        for (line in added) {
            BasicText(
                "+ $line",
                Modifier.fillMaxWidth().background(tokens.success.opacity(0.1).color).padding(horizontal = 12.dp, vertical = 5.dp).testTag("org-rules-diff-add"),
                style = txt(12f, tokens.text.color),
            )
        }
        if (added.isEmpty() && removed.isEmpty() && emptyText != null) {
            BasicText(emptyText, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), style = txt(12f, tokens.text3.color))
        }
    }
}

@Composable
private fun DecideButtons(layer: OrgRulesLayerView, busy: Boolean, onDecide: (OrgRulesLayerView, Boolean) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OrgButton("Approve", ProductIcon.Check, Modifier.testTag("org-rules-approve"), primary = true, enabled = !busy) { onDecide(layer, true) }
        OrgButton("Keep rules", ProductIcon.Undo2, Modifier.testTag("org-rules-keep"), enabled = !busy) { onDecide(layer, false) }
    }
}

@Composable
private fun HeldLines(held: OrgRulesHeldChange) =
    ChangedLines(held.added, held.removed, "org-rules-held-lines", emptyText = "Only spacing or order changes.")

/** Tablet: the whole held change inline at the top of the page (`HeldChangeCard`). */
@Composable
fun HeldChangeCard(layer: OrgRulesLayerView, busy: Boolean, error: String?, onDecide: (OrgRulesLayerView, Boolean) -> Unit) {
    val held = layer.held ?: return
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(tokens.warning.opacity(0.07).color).cssBorder(tokens.warning.opacity(0.45).color, shape)
            .padding(12.dp).testTag("org-rules-held-${layer.scope.kind}"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PpmIcon(ProductIcon.TriangleAlert, 14.dp, tokens.warning.color)
            T(heldTitle(layer), 12.5f, tokens.text.color, Modifier.weight(1f), weight = FontWeight.SemiBold, maxLines = 3)
            layer.lastChange?.let { T(shortTime(it.at), 11f, tokens.text3.color) }
        }
        BasicText(
            "Removing or loosening a line never applies by itself, so PPM kept the rules as they were. Nothing changes for the chats that receive this layer until you approve it.",
            style = txt(12f, tokens.text2.color, lineHeight = 18f),
        )
        HeldLines(held)
        error?.let { T(it, 12f, tokens.error.color, Modifier.testTag("org-rules-held-error"), maxLines = 4) }
        DecideButtons(layer, busy, onDecide)
    }
}

/** Phone: a strip that opens the held change in a bottom sheet, its buttons under the thumb (`HeldChangeStrip`). */
@Composable
fun HeldChangeStrip(
    layer: OrgRulesLayerView,
    open: Boolean,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    busy: Boolean,
    error: String?,
    onDecide: (OrgRulesLayerView, Boolean) -> Unit,
) {
    val held = layer.held ?: return
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(shape).background(tokens.warning.opacity(0.07).color).cssBorder(tokens.warning.opacity(0.45).color, shape)
            .ppmClickable(shape = shape, onClickLabel = "View", onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp).testTag("org-rules-held-strip-${layer.scope.kind}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.TriangleAlert, 14.dp, tokens.warning.color)
        T("A change to “${layer.label}” is waiting on you.", 12f, tokens.text.color, Modifier.weight(1f), maxLines = 2)
        T("View", 12f, tokens.accent.color, weight = FontWeight.SemiBold)
    }
    if (open) {
        BottomSheet(onDismiss = onClose) {
            Column(Modifier.fillMaxWidth().padding(16.dp).testTag("org-rules-held-sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                T(heldTitle(layer), 14f, tokens.text.color, weight = FontWeight.SemiBold, maxLines = 3)
                Column(Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState())) { HeldLines(held) }
                T("Applies to every chat that receives this layer. It also shows on Telegram as a card with two buttons.", 12f, tokens.text3.color, maxLines = 3)
                error?.let { T(it, 12f, tokens.error.color, Modifier.testTag("org-rules-held-error"), maxLines = 4) }
                DecideButtons(layer, busy, onDecide)
            }
        }
    }
}

/**
 * One history entry: what changed, by whom, when, and the text it left behind a disclosure
 * (`LayerHistory`). With [onRestore], an entry that was once in force and differs from the rules now
 * offers Restore this version ([canRestore]): its text saved again as the user's own edit.
 */
@Composable
fun HistoryEntry(entry: OrgRulesHistoryEntry, current: String? = null, busy: Boolean = false, onRestore: ((String) -> Unit)? = null) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    var open by remember(entry.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(shape).background(tokens.panel.color).cssBorder(tokens.borderSoft.color, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp).testTag("org-rules-history-${entry.id}"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T(changeLabel(entry.change), 12f, tokens.text.color, weight = FontWeight.Bold)
            T("by ${actorName(entry.actor)}", 12f, tokens.text3.color, Modifier.weight(1f))
            T(shortTime(entry.at), 11f, tokens.text3.color)
        }
        T(
            "${if (open) "▾" else "▸"} ${countRuleLines(entry.text)} lines",
            12f, tokens.text3.color,
            Modifier.padding(top = 4.dp).ppmClickable(onClickLabel = "Show the text") { open = !open }.testTag("org-rules-history-toggle-${entry.id}"),
        )
        if (open) {
            val inner = RoundedCornerShape(6.dp)
            BasicText(
                entry.text.ifEmpty { "(empty)" },
                Modifier.padding(top = 4.dp).fillMaxWidth().heightIn(max = 192.dp).clip(inner).background(tokens.panel2.color)
                    .verticalScroll(rememberScrollState()).padding(8.dp),
                style = txt(11f, tokens.text.color, mono = true),
            )
        }
        if (onRestore != null && canRestore(entry, current)) {
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.End) {
                OrgButton("Restore this version", ProductIcon.Undo2, Modifier.testTag("org-rules-history-restore-${entry.id}"), enabled = !busy) { onRestore(entry.text) }
            }
        }
    }
}

/** A small loader line. */
@Composable
fun RulesLoading(modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    Box(modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { T("Loading…", 12f, tokens.text3.color) }
}
