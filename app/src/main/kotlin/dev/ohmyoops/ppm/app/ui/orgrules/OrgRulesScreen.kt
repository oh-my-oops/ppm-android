package dev.ohmyoops.ppm.app.ui.orgrules

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.BottomSheet
import dev.ohmyoops.ppm.app.ui.org.OrgButton
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.app.ui.tasks.txt
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.OrgRuleScope
import dev.ohmyoops.ppm.client.OrgRulesLayerDetail
import dev.ohmyoops.ppm.client.OrgRulesLayerView
import dev.ohmyoops.ppm.client.OrgRulesMergedView
import dev.ohmyoops.ppm.client.decideOrgRulesLayer
import dev.ohmyoops.ppm.client.orgRulesErrorText
import dev.ohmyoops.ppm.client.orgRulesLayer
import dev.ohmyoops.ppm.client.orgRulesMerged
import dev.ohmyoops.ppm.client.saveOrgRulesLayer
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.state.org.OrgRulesRequest
import dev.ohmyoops.ppm.state.org.actorName
import dev.ohmyoops.ppm.state.org.historyScopeOf
import dev.ohmyoops.ppm.state.org.lastChangeOf
import dev.ohmyoops.ppm.state.org.mergedQueryOf
import dev.ohmyoops.ppm.state.org.mergedSections
import dev.ohmyoops.ppm.state.org.orgRulesRequestOf
import dev.ohmyoops.ppm.state.org.shortTime
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The screen is split into a layer rail and the page from this width of its own (`@3xl`), never the device's. */
private val RAIL_MIN_WIDTH = 768.dp

/**
 * The `org-rules` tab (`OrgRulesTab`): the Rules screen in the grid, in its floating window, or as
 * the phone's tab. What it shows comes from the tab's metadata ([dev.ohmyoops.ppm.app.AppOrgRules]).
 */
@Composable
fun OrgRulesTab(model: AppModel, tab: WorkspaceTab, phone: Boolean = LocalPpmMobile.current) {
    val request = remember(tab.metadata) { orgRulesRequestOf(tab.metadata) }
    OrgRulesScreen(model, request, phone)
}

private enum class RulesPage { MERGED, HISTORY }

/** One answer that stays on screen while the next one loads, so a refresh never blanks the page. */
private class Loaded<T>(val data: T?, val error: String?, val loading: Boolean)

/**
 * The Rules screen (`OrgRulesScreen`): what one chat is told (or, for a project, what its agents
 * are told), layer by layer, in merge order and in the words it reads. The user edits any layer
 * (applied at once), approves or keeps the rules against a change an AI held, and reads each
 * layer's history. Rule writes announce nothing, so the screen reads again when it is shown, when
 * the app comes back to the front and after each of its own writes.
 */
@Composable
fun OrgRulesScreen(model: AppModel, request: OrgRulesRequest, phone: Boolean = LocalPpmMobile.current) {
    val tokens = LocalPpmTokens.current
    val api = model.api
    val scope = rememberCoroutineScope()
    val query = mergedQueryOf(request, model.selectedProject)

    // Re-read when the app comes back to the front: another device or an AI may have changed a layer.
    var tick by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        var started = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (started) tick++ else started = true
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    var merged by remember { mutableStateOf(Loaded<OrgRulesMergedView>(null, null, query != null)) }
    LaunchedEffect(api, query, tick, request.requestedAt) {
        if (api == null || query == null) {
            merged = Loaded(null, null, false)
            return@LaunchedEffect
        }
        merged = Loaded(merged.data, merged.error, true)
        merged = try {
            Loaded(api.orgRulesMerged(sessionId = query.first, project = query.second), null, false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Loaded(merged.data, orgRulesErrorText(e), false)
        }
    }

    var page by remember { mutableStateOf(RulesPage.MERGED) }
    var only by remember { mutableStateOf<OrgRuleScope?>(null) }
    var selected by remember { mutableStateOf(request.layer) }
    var editing by remember { mutableStateOf(request.layer) }
    // A card asking for one layer opens its held change at once (the sheet shows only if that layer holds one).
    var sheetFor by remember { mutableStateOf(request.layer) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }

    // Asked again (the chart's button, a card): start from what was asked for.
    LaunchedEffect(request) {
        editing = request.layer
        selected = request.layer
        only = null
        error = null
        page = RulesPage.MERGED
        sheetFor = request.layer
    }

    val view = merged.data
    val layers = view?.layers.orEmpty()
    val historyScope = historyScopeOf(selected, layers)
    val detailScope = editing ?: if (page == RulesPage.HISTORY) historyScope else null
    var detail by remember { mutableStateOf(Loaded<OrgRulesLayerDetail>(null, null, false)) }
    LaunchedEffect(api, detailScope, tick) {
        if (api == null || detailScope == null) {
            detail = Loaded(null, null, false)
            return@LaunchedEffect
        }
        detail = Loaded(detail.data, null, true)
        detail = try {
            Loaded(api.orgRulesLayer(detailScope), null, false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Loaded(detail.data, orgRulesErrorText(e), false)
        }
    }

    // On a phone a card's layer opens both its held change and its editor: the held change is shown
    // first, and closing it closes the editor it was opened with too, so two sheets never stack.
    fun closeHeld() {
        if (phone && editing != null && editing == sheetFor) editing = null
        sheetFor = null
    }

    fun act(work: suspend (ApiClient) -> Unit, done: () -> Unit) {
        val client = model.api ?: return
        busy = true
        error = null
        scope.launch {
            try {
                work(client)
                done()
                tick++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = orgRulesErrorText(e)
            } finally {
                busy = false
            }
        }
    }
    val decide: (OrgRulesLayerView, Boolean) -> Unit = { layer, approve ->
        val hash = layer.held?.hash
        if (hash != null) act({ it.decideOrgRulesLayer(layer.scope, approve, hash) }) { closeHeld() }
    }
    // An earlier version, saved again as your own edit: how an AI's change is undone.
    val restore: (OrgRuleScope, String) -> Unit = { target, text -> act({ it.saveOrgRulesLayer(target, text) }) {} }
    val save: (String) -> Unit = { text ->
        editing?.let { target -> act({ it.saveOrgRulesLayer(target, text) }) { editing = null } }
    }
    val cancelEdit = {
        editing = null
        error = null
    }
    val edit: (OrgRuleScope) -> Unit = { s ->
        error = null
        selected = s
        editing = s
    }

    if (view == null) {
        Box(Modifier.fillMaxSize().background(tokens.panel.color).padding(24.dp).testTag("org-rules-state"), contentAlignment = Alignment.Center) {
            when {
                merged.loading -> T("Loading…", 13f, tokens.text3.color)
                else -> T(merged.error ?: "No chat or project was named.", 13f, if (merged.error != null) tokens.error.color else tokens.text3.color, maxLines = 4)
            }
        }
        return
    }

    val total = view.lines
    val last = lastChangeOf(layers)
    val sections = remember(layers) { mergedSections(layers) }
    val historyEntries = detail.data?.takeIf { historyScope != null && it.layer.scope == historyScope }?.history.orEmpty()
    val editingDetail = detail.data?.takeIf { editing != null && it.layer.scope == editing }
    val listState = rememberLazyListState()
    val context = LocalContext.current

    val held = layers.filter { it.held != null }
    val refreshError = merged.error

    BoxWithConstraints(Modifier.fillMaxSize().background(tokens.panel.color).testTag("org-rules")) {
        val wide = maxWidth >= RAIL_MIN_WIDTH
        val shown = if (only == null) sections else sections.filter { it.layer.scope == only }
        // Where each layer's section starts in the merged list, for the rail's picks.
        val lead = listOf(refreshError != null, page == RulesPage.MERGED && !wide, held.isNotEmpty(), true, total == 0).count { it }
        val sectionStart = HashMap<OrgRuleScope, Int>().apply {
            var i = lead
            for (section in shown) {
                put(section.layer.scope, i)
                i += 2 + maxOf(1, section.rows.size)
            }
        }
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                Column(
                    Modifier.width(288.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(12.dp).testTag("org-rules-rail"),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        PpmIcon(ProductIcon.Layers, 14.dp, tokens.text3.color)
                        T("${layers.size} LAYERS · OUTER WINS", 11f, tokens.text3.color, weight = FontWeight.SemiBold)
                    }
                    for (layer in layers) {
                        LayerCard(layer, layer.scope == selected) { s ->
                            selected = s
                            if (page == RulesPage.MERGED && editing == null) sectionStart[s]?.let { i -> scope.launch { listState.animateScrollToItem(i) } }
                        }
                    }
                    val shape = RoundedCornerShape(8.dp)
                    BasicText(
                        "A lower layer may only add caution, never relax a higher one. Changing a layer restarts no chat: the next turn reads the new version.",
                        Modifier.fillMaxWidth().clip(shape).background(tokens.panel2.color).cssBorder(tokens.borderSoft.color, shape).padding(10.dp),
                        style = txt(12f, tokens.text2.color, lineHeight = 18f),
                    )
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(tokens.border.color))
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Header(view, total, page, copied, onPage = { p -> page = p; editing = null }) {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    cm?.setPrimaryClip(ClipData.newPlainText("PPM rules", view.text))
                    copied = true
                    scope.launch {
                        delay(1_500)
                        copied = false
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
                @Composable
                fun HeldCards() {
                    for (l in held) {
                        if (phone) {
                            HeldChangeStrip(l, l.scope == sheetFor, onOpen = { sheetFor = l.scope }, onClose = ::closeHeld, busy = busy, error = error, onDecide = decide)
                        } else {
                            HeldChangeCard(l, busy, error, decide)
                        }
                    }
                }
                if (page == RulesPage.MERGED && editing != null && !phone) {
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        refreshError?.let { RefreshError(it) }
                        HeldCards()
                        if (editingDetail != null) {
                            OrgRulesLayerEditor(editingDetail, busy, error, onSave = save, onCancel = cancelEdit)
                        } else {
                            detail.error?.let { T(it, 12f, tokens.error.color, Modifier.testTag("org-rules-error"), maxLines = 4) } ?: RulesLoading()
                        }
                    }
                } else {
                    LazyColumn(
                        Modifier.weight(1f).fillMaxWidth().testTag("org-rules-page"),
                        state = listState,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    ) {
                        refreshError?.let { item(key = "refresh-error") { Gap { RefreshError(it) } } }
                        if (page == RulesPage.MERGED && !wide) {
                            item(key = "chips") { Gap { LayerChips(layers, only, { only = it }, total) } }
                        }
                        if (held.isNotEmpty()) item(key = "held") { Gap { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { HeldCards() } } }
                        if (page == RulesPage.HISTORY) {
                            item(key = "history-chips") { Gap { LayerChips(layers, historyScope, { s -> if (s != null) selected = s }, total, hideAll = true) } }
                            val current = detail.data?.takeIf { it.layer.scope == historyScope }?.layer?.accepted
                            historyItems(historyEntries, detail.loading, detail.error, current, busy, error, historyScope?.let { s -> { text: String -> restore(s, text) } })
                        } else {
                            item(key = "order") {
                                Gap {
                                    BasicText(
                                        "Order: ${layers.joinToString(" → ") { it.label }}. A line badged “AI added” was written by an AI and is in force; saving its layer approves it, and History can restore an earlier version.",
                                        style = txt(12f, tokens.text3.color, lineHeight = 18f),
                                    )
                                }
                            }
                            if (total == 0) {
                                item(key = "none") {
                                    Gap { T("No layer holds a rule for this ${if (view.isProject) "project" else "chat"} yet.", 12f, tokens.text3.color, Modifier.testTag("org-rules-none"), maxLines = 2) }
                                }
                            }
                            // Header, its rows (or one "no rules" line), then a gap: what [sectionStart] counts.
                            for (section in shown) {
                                val layer = section.layer
                                val on = layer.scope == selected
                                item(key = "h:${layer.scope.key}") { LayerSectionHeader(layer, on, edit) }
                                if (section.rows.isEmpty()) {
                                    item(key = "e:${layer.scope.key}") { EmptyLayerLine(on) }
                                } else {
                                    val rows = section.rows
                                    items(rows.size, key = { i -> "r:${layer.scope.key}:$i" }) { i -> RuleLine(layer.scope.kind, rows[i], on, last = i == rows.lastIndex) }
                                }
                                item(key = "g:${layer.scope.key}") { Spacer(Modifier.height(10.dp)) }
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    T("${layers.size} layers, outermost first", 11f, tokens.text3.color)
                    last?.let { T("Last change ${shortTime(it.at)} · ${actorName(it.actor)}", 11f, tokens.text3.color, Modifier.testTag("org-rules-last-change")) }
                }
            }
        }
    }

    if (phone && editing != null && held.none { it.scope == sheetFor }) {
        BottomSheet(onDismiss = cancelEdit) {
            Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(16.dp).testTag("org-rules-edit-sheet")) {
                if (editingDetail != null) {
                    OrgRulesLayerEditor(editingDetail, busy, error, onSave = save, onCancel = cancelEdit)
                } else {
                    detail.error?.let { T(it, 12f, tokens.error.color, Modifier.testTag("org-rules-error"), maxLines = 4) } ?: RulesLoading()
                }
            }
        }
    }
}

@Composable
private fun Gap(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(bottom = 12.dp)) { content() }
}

@Composable
private fun RefreshError(message: String) {
    T("Could not refresh the rules: $message", 12f, LocalPpmTokens.current.error.color, Modifier.testTag("org-rules-refresh-error"), maxLines = 3)
}

private fun LazyListScope.historyItems(
    entries: List<dev.ohmyoops.ppm.client.OrgRulesHistoryEntry>,
    loading: Boolean,
    error: String?,
    current: String? = null,
    busy: Boolean = false,
    actionError: String? = null,
    onRestore: ((String) -> Unit)? = null,
) {
    actionError?.takeIf { entries.isNotEmpty() }?.let { message ->
        item(key = "history-action-error") {
            T(message, 12f, LocalPpmTokens.current.error.color, Modifier.padding(bottom = 6.dp).testTag("org-rules-history-error"), maxLines = 4)
        }
    }
    when {
        entries.isEmpty() && loading -> item(key = "history-loading") { RulesLoading() }
        entries.isEmpty() && error != null -> item(key = "history-error") {
            T(error, 12f, LocalPpmTokens.current.error.color, Modifier.testTag("org-rules-error"), maxLines = 4)
        }
        entries.isEmpty() -> item(key = "history-empty") {
            T("Nothing has been written to this layer yet.", 12f, LocalPpmTokens.current.text3.color, Modifier.padding(12.dp).testTag("org-rules-history-empty"), maxLines = 2)
        }
        else -> {
            item(key = "history-list") { Box(Modifier.testTag("org-rules-history")) }
            items(entries, key = { "hist:${it.id}" }) { entry -> Box(Modifier.padding(bottom = 6.dp)) { HistoryEntry(entry, current, busy, onRestore) } }
        }
    }
}

@Composable
private fun Header(
    view: OrgRulesMergedView,
    total: Int,
    page: RulesPage,
    copied: Boolean,
    onPage: (RulesPage) -> Unit,
    onCopy: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f)) {
            T(
                if (view.isProject) "Rules of ${view.subject.name}" else "Rules for ${view.subject.name}",
                14f, tokens.text.color, Modifier.testTag("org-rules-title"), weight = FontWeight.SemiBold,
            )
            T(
                "$total line${if (total == 1) "" else "s"} · exactly what ${if (view.isProject) "this project's agents read" else "this chat reads"}",
                11f, tokens.text3.color, Modifier.testTag("org-rules-summary"),
            )
        }
        val pill = RoundedCornerShape(50)
        Row(Modifier.clip(pill).cssBorder(tokens.border.color, pill)) {
            for (p in RulesPage.entries) {
                val on = p == page
                Box(
                    Modifier.heightIn(min = if (mobile) 36.dp else 28.dp).clip(pill).background(if (on) tokens.accentWash.color else Color.Transparent)
                        .semantics { selected = on }
                        .ppmClickable(shape = pill, onClickLabel = p.name) { onPage(p) }
                        .padding(horizontal = if (mobile) 8.dp else 10.dp)
                        .testTag("org-rules-page-${p.name.lowercase()}"),
                    contentAlignment = Alignment.Center,
                ) {
                    T(if (p == RulesPage.MERGED) "Merged" else "History", 11.5f, if (on) tokens.text.color else tokens.text3.color)
                }
            }
        }
        OrgButton(if (copied) "Copied" else "Copy", if (copied) ProductIcon.Check else ProductIcon.Copy, Modifier.testTag("org-rules-copy"), onClick = onCopy)
    }
}
