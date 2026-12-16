package dev.ohmyoops.ppm.app.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.learning
import dev.ohmyoops.ppm.app.org
import dev.ohmyoops.ppm.app.rememberOrgFeed
import dev.ohmyoops.ppm.app.schedules
import dev.ohmyoops.ppm.app.ui.CloudSharePopover
import dev.ohmyoops.ppm.app.ui.ContextMenuPopup
import dev.ohmyoops.ppm.app.ui.FeatureBadge
import dev.ohmyoops.ppm.app.ui.FeatureBadgeKind
import dev.ohmyoops.ppm.app.ui.MenuItem
import dev.ohmyoops.ppm.app.ui.MenuSeparator
import dev.ohmyoops.ppm.app.ui.PlacedPopup
import dev.ohmyoops.ppm.app.ui.PpmSwitch
import dev.ohmyoops.ppm.app.ui.contextMenuGesture
import dev.ohmyoops.ppm.app.ui.unreadSessions
import dev.ohmyoops.ppm.app.ui.assistant.AssistantRailButton
import dev.ohmyoops.ppm.app.ui.assistant.assistantWaitingCount
import dev.ohmyoops.ppm.app.ui.org.OrgRailButton
import dev.ohmyoops.ppm.app.ui.schedules.SchedulesRailButton
import dev.ohmyoops.ppm.app.ui.schedules.schedulesRailSummary
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmShadow
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.formatShortcut
import dev.ohmyoops.ppm.state.rail.RailEntry
import dev.ohmyoops.ppm.state.rail.RailGroup
import dev.ohmyoops.ppm.state.rail.RailModel
import dev.ohmyoops.ppm.state.rail.RailPlacement
import dev.ohmyoops.ppm.state.schedules.railLabel

/*
 * The rail since ppm/164 (`nav-rail-pinned.tsx`): the everyday items pinned, the rest one tap away
 * in "⋯ More", and what does not fit a short rail moved into More as well. A long press (or a right
 * click) on an item hides it, moves it into More, opens Customize rail or brings back the classic rail.
 */

/** One item the rail can show: a sidebar section (panel) or something that opens a window. */
internal class RailItem(
    override val id: String,
    override val group: RailGroup,
    val label: String,
    val icon: ProductIcon,
    val featureId: String? = null,
    val active: Boolean = false,
    val badge: Int = 0,
    val badgeMuted: Boolean = false,
    val dot: Boolean = false,
    val dotError: Boolean = false,
    /** A red count: what waits on the user. */
    val alert: Int = 0,
    val shortcut: String? = null,
    val open: () -> Unit,
) : RailEntry {
    /** The name without its live tail ("PPM Assistant · 2 waiting" → "PPM Assistant"). */
    val name: String get() = label.substringBefore(" · ")
}

/**
 * Heights in dp of the rail's parts here: a section button is 48 with a 4 gap, a window button 48 with
 * a 2 gap; `fixed` is what never moves (paddings, More, the divider, the bell and Settings).
 */
internal val RAIL_FIT_SIZES = RailModel.Sizes(panel = 52, window = 50, fixed = 12 + 52 + 1 + 12 + 34 + 50)

/** Every item the rail can show here, in the order it lists them. */
@Composable
internal fun railItems(model: AppModel): List<RailItem> {
    val unread = model.unreadSessions()
    val sections = effectiveSidebarSections(model, LocalTabletShellState.current?.railOrderOverride)
    val contribs = model.extensions?.contributions?.collectAsState()?.value
    val waiting = assistantWaitingCount(model)
    val org = rememberOrgFeed(model)
    val schedules = schedulesRailSummary(model, enabled = model.info?.minimalMode != true)
    val panels = sections.map { section ->
        val spec = railSectionSpec(model, section, unread)
        RailItem(
            id = section, group = RailGroup.PANEL, label = spec.label, icon = spec.icon, featureId = spec.featureId,
            active = !model.sidebarCollapsed && model.sidebarSection == section,
            badge = spec.badge, badgeMuted = spec.badgeMuted, dot = spec.dot, shortcut = spec.shortcut,
        ) { model.pickSidebarSection(section) }
    } + (contribs?.views?.get("sidebar") ?: contribs?.views?.get("explorer")).orEmpty().map { view ->
        val id = "ext:" + view.id
        RailItem(id, RailGroup.PANEL, view.name, ProductIcon.Puzzle, active = !model.sidebarCollapsed && model.sidebarSection == id) {
            model.pickSidebarSection(id)
        }
    }
    val bugs = if (model.showLogsBadgeDot) model.logsLikelyBugs else 0
    val windows = buildList {
        add(RailItem("w:cloud", RailGroup.WINDOW, "Cloud & Share", ProductIcon.Cloud, active = model.cloudShareOpen) { model.cloudShareOpen = true })
        add(RailItem("w:files", RailGroup.WINDOW, "File Explorer", ProductIcon.FolderTree) { model.openExplorer() })
        if (model.remoteDesktopAvailable) {
            add(RailItem("w:remote-desktop", RailGroup.WINDOW, "Remote Desktop", ProductIcon.MonitorSmartphone, featureId = "remote-desktop") { model.openRemoteDesktop() })
        }
        if (model.webBrowserAvailable) {
            add(RailItem("w:browser", RailGroup.WINDOW, "Browser", ProductIcon.Globe, featureId = "web-browser") { model.openWebBrowser() })
        }
        if (model.androidAvailable) {
            add(RailItem("w:android", RailGroup.WINDOW, "Android", ProductIcon.Smartphone, featureId = "android") { model.openAndroid() })
        }
        add(
            RailItem(
                "w:assistant", RailGroup.WINDOW, if (waiting > 0) "PPM Assistant · $waiting waiting" else "PPM Assistant",
                ProductIcon.BotMessageSquare, featureId = "assistant", alert = waiting,
            ) { model.assistant.toggle() },
        )
        if (org.enabled) {
            add(
                RailItem("w:team", RailGroup.WINDOW, if (org.needs > 0) "Agent team · " + org.needs + " waiting on you" else "Agent team", ProductIcon.Users, alert = org.needs) {
                    model.org.open()
                },
            )
        }
        add(
            RailItem("w:schedules", RailGroup.WINDOW, railLabel(schedules), ProductIcon.CalendarClock, dot = schedules.attention > 0, dotError = true) {
                model.schedules.open()
            },
        )
        add(RailItem("w:learning", RailGroup.WINDOW, "Learning", ProductIcon.Gauge) { model.learning.open() })
        add(
            RailItem(
                "w:logs", RailGroup.WINDOW, if (bugs > 0) "Logs · $bugs likely " + (if (bugs == 1) "bug" else "bugs") else "Logs",
                ProductIcon.ScrollText, dot = bugs > 0, dotError = true,
            ) { model.openLogs() },
        )
    }
    return panels + windows
}

/** Opening an item spends its NEW/BETA tag. */
private fun AppModel.openRailItem(item: RailItem) {
    markFeatureSeen(item.featureId)
    item.open()
}

@Composable
internal fun PinnedRail(model: AppModel, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val items = railItems(model)
    // The open section stays on the rail whatever its placement, or nothing on the rail could close it.
    val keep = if (model.sidebarCollapsed) emptySet() else setOf(model.sidebarSection)
    val split = RailModel.split(items, model.railPlacements, keep)
    var moreOpen by remember { mutableStateOf(false) }
    var itemMenu by remember { mutableStateOf<Pair<RailItem, Offset>?>(null) }
    var customizeOpen by remember { mutableStateOf(false) }

    BoxWithConstraints(Modifier.width(RAIL_WIDTH).then(modifier).fillMaxHeight().background(tokens.rail.color).testTag("rail-pinned")) {
        val fit = RailModel.fit(split.rail, maxHeight.value.toInt(), RAIL_FIT_SIZES, keep)
        val inMore = fit.overflow + split.more
        val panels = fit.shown.filter { it.group == RailGroup.PANEL }
        val windows = fit.shown.filter { it.group == RailGroup.WINDOW }
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (item in panels) {
                    NavItem(
                        icon = item.icon,
                        label = item.label,
                        active = item.active,
                        badge = item.badge,
                        featureBadge = railFeatureBadge(model, item.featureId),
                        shortcut = item.shortcut,
                        badgeMuted = item.badgeMuted,
                        dot = item.dot,
                        dotError = item.dotError,
                        modifier = Modifier.testTag("rail-item-" + item.id),
                        onContextMenu = { at -> itemMenu = item to at },
                    ) { model.openRailItem(item) }
                }
                Box {
                    NavItem(
                        icon = ProductIcon.MoreHorizontal,
                        label = if (inMore.isEmpty()) "More" else "More · " + inMore.size + " items",
                        description = "More",
                        active = moreOpen,
                        badge = 0,
                        dot = RailModel.moreNeedsAttention(inMore.map { it.alert to (it.dot && it.dotError) }),
                        dotError = true,
                        modifier = Modifier.testTag("rail-more"),
                        onContextMenu = { customizeOpen = true },
                    ) { moreOpen = !moreOpen }
                    if (moreOpen) {
                        val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
                        val place = remember(gap) {
                            { anchor: IntRect, window: IntSize, box: IntSize ->
                                IntOffset(anchor.right + gap, anchor.top.coerceAtMost(window.height - box.height - gap).coerceAtLeast(gap))
                            }
                        }
                        PlacedPopup(place, onDismiss = { moreOpen = false }) {
                            RailMoreMenu(
                                overflow = fit.overflow,
                                more = split.more,
                                seen = { railFeatureBadge(model, it) },
                                onOpen = { item ->
                                    moreOpen = false
                                    model.openRailItem(item)
                                },
                                onPin = { item -> model.setRailPlacement(item.id, RailPlacement.RAIL) },
                                onCustomize = {
                                    moreOpen = false
                                    customizeOpen = true
                                },
                            )
                        }
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().cssBorder(tokens.border.color, sides = CssSides.Top).padding(horizontal = 6.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                NotificationBell(model)
                for (item in windows) {
                    val menu: (Offset) -> Unit = { at -> itemMenu = item to at }
                    when (item.id) {
                        // These keep their own buttons: the Assistant's window toggle, the team's and Schedules' signals.
                        "w:assistant" -> Box(Modifier.contextMenuOn(menu)) { AssistantRailButton(model) }
                        "w:team" -> Box(Modifier.contextMenuOn(menu)) { OrgRailButton(model) }
                        "w:schedules" -> Box(Modifier.contextMenuOn(menu)) { SchedulesRailButton(model) }
                        "w:cloud" -> Box(Modifier.contextMenuOn(menu)) { CloudShareButton(model) }
                        else -> FooterUtil(
                            item.icon,
                            item.label,
                            modifier = Modifier.testTag(windowTag(item.id)),
                            dot = item.dot,
                            featureBadge = railFeatureBadge(model, item.featureId),
                            active = item.active,
                            alert = item.alert,
                            onContextMenu = menu,
                        ) { model.openRailItem(item) }
                    }
                }
                val settingsShortcut = formatShortcut(model.keyBindings.binding("open-settings")).ifEmpty { "Ctrl+," }
                FooterUtil(ProductIcon.Settings, "Settings", shortcut = settingsShortcut) { model.openSettings() }
            }
        }
        // Cloud & Share opened from More hangs off the rail's foot.
        if (model.cloudShareOpen && "w:cloud" !in windows.map { it.id }) {
            val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
            val place = remember(gap) {
                { anchor: IntRect, _: IntSize, box: IntSize -> IntOffset(anchor.right + gap, anchor.bottom - box.height) }
            }
            PlacedPopup(place, onDismiss = { model.cloudShareOpen = false }) {
                CloudSharePopover(model, onClose = { model.cloudShareOpen = false })
            }
        }
    }

    itemMenu?.let { (item, at) ->
        ContextMenuPopup(at, onDismiss = { itemMenu = null }) {
            RailItemMenu(
                onHide = { model.setRailPlacement(item.id, RailPlacement.HIDDEN) },
                onMoveToMore = { model.setRailPlacement(item.id, RailPlacement.MORE) },
                onCustomize = { customizeOpen = true },
                onClassic = { model.setRailClassicPref(true) },
                onClose = { itemMenu = null },
            )
        }
    }
    if (customizeOpen) {
        Dialog(onDismissRequest = { customizeOpen = false }) {
            RailCustomize(model, items, onClose = { customizeOpen = false })
        }
    }
}

/** The tags existing tests and the classic rail give these windows' buttons. */
private fun windowTag(id: String): String = when (id) {
    "w:learning" -> "rail-learning"
    "w:remote-desktop" -> "sidebar-remote-desktop"
    "w:browser" -> "sidebar-web-browser"
    else -> "rail-item-$id"
}

@Composable
private fun Modifier.contextMenuOn(open: (Offset) -> Unit): Modifier = this.then(Modifier.contextMenuGesture(open))

/** A long press or right click on a rail item (`rail-item-menu.tsx`). */
@Composable
internal fun ColumnScope.RailItemMenu(
    onHide: () -> Unit,
    onMoveToMore: () -> Unit,
    onCustomize: () -> Unit,
    onClassic: () -> Unit,
    onClose: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val rows = listOf(
        Triple(ProductIcon.EyeOff, "Hide from rail", onHide),
        Triple(ProductIcon.MoreHorizontal, "Move to More", onMoveToMore),
        Triple(ProductIcon.SlidersHorizontal, "Customize rail…", onCustomize),
        Triple(ProductIcon.LayoutGrid, "Show all (classic rail)", onClassic),
    )
    for ((icon, text, run) in rows) {
        MenuItem(
            text,
            onClick = {
                onClose()
                run()
            },
            icon = { PpmIcon(icon, 16.dp, tokens.text3.color) },
        )
    }
}

/** What a More row shows at its right edge: the red count, the dot, or the grey or accent count. */
@Composable
private fun RowSignal(item: RailItem) {
    val tokens = LocalPpmTokens.current
    when {
        item.alert > 0 -> Pill(if (item.alert > 9) "9+" else "${item.alert}", tokens.error.color, Color.White)
        item.dot -> Box(Modifier.size(8.dp).clip(CircleShape).background((if (item.dotError) tokens.error else tokens.accent).color).testTag("rail-more-dot-" + item.id))
        item.badge > 0 -> Pill(
            if (item.badge > 99) "99+" else "${item.badge}",
            (if (item.badgeMuted) tokens.panel else tokens.accent).color,
            (if (item.badgeMuted) tokens.text2 else tokens.accentFg).color,
        )
    }
}

@Composable
private fun Pill(text: String, fill: Color, ink: Color) {
    Box(Modifier.height(16.dp).widthIn(min = 16.dp).clip(CircleShape).background(fill).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
        BasicText(text, style = ppmText(10f, FontWeight.SemiBold, lineHeight = 14f).copy(color = ink))
    }
}

/**
 * "⋯ More" (`rail-more-menu.tsx`): every item not on the rail, Panels then Windows, each with a pin that
 * puts it back. Items a short rail pushed in are listed too, without a pin: they are pinned already.
 */
@Composable
internal fun RailMoreMenu(
    overflow: List<RailItem>,
    more: List<RailItem>,
    seen: (String?) -> FeatureBadgeKind?,
    onOpen: (RailItem) -> Unit,
    onPin: (RailItem) -> Unit,
    onCustomize: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val all = overflow + more
    val pinned = overflow.map { it.id }.toSet()
    val shape = RoundedCornerShape(10.dp)
    Column(
        Modifier.width(256.dp).heightIn(max = 560.dp).ppmShadow(tokens.shadowFloat, shape).clip(shape)
            .background(tokens.bgSolid.color).cssBorder(tokens.border.color, shape)
            .verticalScroll(rememberScrollState()).padding(6.dp).testTag("rail-more-menu"),
    ) {
        for ((title, group) in listOf("Panels" to RailGroup.PANEL, "Windows" to RailGroup.WINDOW)) {
            val rows = all.filter { it.group == group }
            if (rows.isEmpty()) continue
            BasicText(
                title.uppercase(),
                Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                style = ppmText(10.5f, FontWeight.SemiBold, lineHeight = 14f).copy(color = tokens.text3.color),
            )
            for (item in rows) {
                val rowShape = RoundedCornerShape(6.dp)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(rowShape)
                        .semantics { contentDescription = item.name }
                        .ppmClickable(hoverColor = tokens.panel2.color, shape = rowShape, onClickLabel = item.name) { onOpen(item) }
                        .padding(horizontal = 8.dp)
                        .testTag("rail-more-item-" + item.id),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PpmIcon(item.icon, 16.dp, tokens.text3.color)
                    BasicText(
                        item.label,
                        Modifier.weight(1f),
                        style = ppmText(13f, lineHeight = 18f).copy(color = (if (item.active) tokens.accent else tokens.text).color),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    seen(item.featureId)?.let { FeatureBadge(it) }
                    RowSignal(item)
                    if (item.id !in pinned) {
                        Box(
                            Modifier.size(32.dp).clip(RoundedCornerShape(4.dp))
                                .semantics { contentDescription = "Pin " + item.name + " to the rail" }
                                .ppmClickable(hoverColor = tokens.panel.color, onClickLabel = "Pin to the rail") { onPin(item) }
                                .testTag("rail-more-pin-" + item.id),
                            contentAlignment = Alignment.Center,
                        ) { PpmIcon(ProductIcon.Pin, 14.dp, tokens.text3.color) }
                    }
                }
            }
        }
        if (all.isEmpty()) {
            BasicText(
                "Everything is on the rail.",
                Modifier.padding(8.dp),
                style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color),
            )
        }
        Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(tokens.border.color))
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(6.dp))
                .ppmClickable(hoverColor = tokens.panel2.color, onClickLabel = "Customize rail") { onCustomize() }
                .padding(horizontal = 8.dp)
                .testTag("rail-more-customize"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PpmIcon(ProductIcon.SlidersHorizontal, 16.dp, tokens.text3.color)
            BasicText("Customize rail…", style = ppmText(13f, lineHeight = 18f).copy(color = tokens.text.color))
        }
    }
}

/**
 * Customize rail (`rail-customize-dialog.tsx`): every item as Rail, More or Hidden — the only place a
 * hidden item shows — the Classic rail switch, and Reset to default.
 */
@Composable
internal fun RailCustomize(model: AppModel, items: List<RailItem>, onClose: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.width(440.dp).heightIn(max = 680.dp).clip(shape).background(tokens.bgSolid.color).cssBorder(tokens.border.color, shape)
            .padding(20.dp).testTag("rail-customize"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BasicText("Customize rail", style = ppmText(17f, FontWeight.SemiBold, lineHeight = 22f).copy(color = tokens.text.color))
        BasicText(
            "Pinned items stay one tap away. The rest wait in More; hidden ones show only here. Notifications and Settings always stay.",
            style = ppmText(13f, lineHeight = 18f).copy(color = tokens.text2.color),
        )
        BasicText(
            "A hidden item's alerts (counts, red dots) are not shown on the rail or on More.",
            Modifier.testTag("rail-customize-hidden-note"),
            style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color),
        )
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            for ((title, group) in listOf("Panels" to RailGroup.PANEL, "Windows" to RailGroup.WINDOW)) {
                val rows = items.filter { it.group == group }
                if (rows.isEmpty()) continue
                BasicText(title.uppercase(), style = ppmText(11f, FontWeight.SemiBold, lineHeight = 14f).copy(color = tokens.text3.color))
                for (item in rows) {
                    val at = RailModel.placementOf(item.id, model.railPlacements)
                    Row(Modifier.fillMaxWidth().testTag("rail-customize-" + item.id), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PpmIcon(item.icon, 16.dp, tokens.text3.color)
                        BasicText(item.name, Modifier.weight(1f), style = ppmText(13f, lineHeight = 18f).copy(color = tokens.text.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.cssBorder(tokens.border.color, RoundedCornerShape(6.dp)).padding(2.dp)) {
                            for (place in RailPlacement.entries) {
                                val on = at == place
                                val label = place.wire.replaceFirstChar { it.uppercase() }
                                BasicText(
                                    label,
                                    Modifier.clip(RoundedCornerShape(4.dp))
                                        .background(if (on) tokens.accentWash.color else Color.Transparent)
                                        .semantics { contentDescription = item.name + " " + label + if (on) " (selected)" else "" }
                                        .ppmClickable(onClickLabel = label) { model.setRailPlacement(item.id, place) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .testTag("rail-place-" + item.id + "-" + place.wire),
                                    style = ppmText(12f, if (on) FontWeight.Medium else FontWeight.Normal, lineHeight = 16f)
                                        .copy(color = (if (on) tokens.accent else tokens.text3).color),
                                )
                            }
                        }
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().cssBorder(tokens.border.color, sides = CssSides.Top).padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText("Classic rail", style = ppmText(13f, FontWeight.Medium, lineHeight = 18f).copy(color = tokens.text.color))
                BasicText("Show every item on the rail, as before.", style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color))
            }
            Box(Modifier.testTag("rail-customize-classic")) { PpmSwitch(model.railClassic, { model.setRailClassicPref(it) }) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            DialogButton("Reset to default", Modifier.testTag("rail-customize-reset")) { model.resetRailPlacements() }
            DialogButton("Done", Modifier.testTag("rail-customize-done"), primary = true, onClick = onClose)
        }
    }
}

@Composable
private fun DialogButton(label: String, modifier: Modifier = Modifier, primary: Boolean = false, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    BasicText(
        label,
        modifier.clip(shape)
            .then(if (primary) Modifier.background(tokens.accent.color) else Modifier.cssBorder(tokens.border.color, shape))
            .ppmClickable(onClickLabel = label, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        style = ppmText(13f, FontWeight.Medium, lineHeight = 18f).copy(color = (if (primary) tokens.accentFg else tokens.text).color),
    )
}
