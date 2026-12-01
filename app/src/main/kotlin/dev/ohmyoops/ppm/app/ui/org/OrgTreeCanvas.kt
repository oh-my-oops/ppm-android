package dev.ohmyoops.ppm.app.ui.org

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.tablet.dashedBorder
import dev.ohmyoops.ppm.app.ui.tasks.IconBtn
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.state.org.CanvasTransform
import dev.ohmyoops.ppm.state.org.ORG_ZOOM_STEP
import dev.ohmyoops.ppm.state.org.OrgLayout
import dev.ohmyoops.ppm.state.org.OrgNode
import dev.ohmyoops.ppm.state.org.OrgPillKind
import dev.ohmyoops.ppm.state.org.OrgTreeModel
import dev.ohmyoops.ppm.state.org.canDragNode
import dev.ohmyoops.ppm.state.org.dropTargets
import dev.ohmyoops.ppm.state.org.fitTransform
import dev.ohmyoops.ppm.state.org.layoutOrgTree
import dev.ohmyoops.ppm.state.org.panBy
import dev.ohmyoops.ppm.state.org.wheelFactor
import dev.ohmyoops.ppm.state.org.zoomAt
import kotlin.math.roundToInt

/**
 * A drag of an agent onto another node (`use-org-reparent.ts`): the nodes it may report to are worked
 * out once when it starts, the one under the finger changes only when the finger crosses into
 * another card, and the finger itself is read only where the ghost is placed — so a drag moves one
 * small layer per frame and recomposes two cards at most when it crosses.
 */
@Stable
internal class OrgDragState {
    var dragId by mutableStateOf<String?>(null)
        private set
    var targets by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var hoverId by mutableStateOf<String?>(null)
        private set

    /** The finger, in content pixels. */
    val pointer = mutableStateOf(Offset.Zero)

    fun start(model: OrgTreeModel, id: String, at: Offset) {
        targets = dropTargets(model, id)
        dragId = id
        hoverId = null
        pointer.value = at
    }

    fun move(layout: OrgLayout, at: Offset, density: Float) {
        pointer.value = at
        val over = layout.cardAt(at.x / density, at.y / density)?.node?.id?.takeIf { it in targets }
        if (over != hoverId) hoverId = over
    }

    /** The drop's new superior and who moves, or null when it is no drop; the drag ends either way. */
    fun end(): Pair<String, String>? {
        val id = dragId
        val superior = hoverId?.let { targets[it] }
        dragId = null
        targets = emptyMap()
        hoverId = null
        return if (id != null && superior != null) id to superior else null
    }

    fun glowOf(id: String): Int = when {
        dragId == null || id !in targets -> 0
        hoverId == id -> 2
        else -> 1
    }
}

/**
 * The tablet chart's canvas (`OrgTreeCanvas`): the tree on a surface that pans (drag the background,
 * scroll) and zooms (pinch, the buttons, or ctrl + wheel around the pointer). It fits the whole tree
 * when it opens and whenever [fitKey] changes, never on a plain refresh. Pan and zoom change one
 * layer's transform, read only in its draw phase, so the tree never recomposes while it moves.
 * [onReparent] receives (agent, new superior) when an agent is long-pressed and dropped on a valid node.
 * Chats are always folded into one pill per node; [openChats] are the nodes the reader unfolded, and a
 * tap on a pill calls [onToggleChats] with its node.
 */
@Composable
fun OrgTreeCanvas(
    model: OrgTreeModel,
    openChats: Set<String>,
    onToggleChats: (String) -> Unit,
    selectedId: String?,
    fitKey: String,
    onSelect: (String?) -> Unit,
    onReparent: ((String, String) -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val density = LocalDensity.current.density
    val layout = remember(model, openChats) { layoutOrgTree(model, openChats, margin = 4f) }
    val transform = remember { mutableStateOf(CanvasTransform(0f, 0f, 1f)) }
    val viewport = remember { mutableStateOf(IntSize.Zero) }
    val fitted = remember { mutableStateOf<String?>(null) }
    val drag = remember { OrgDragState() }
    val currentLayout by rememberUpdatedState(layout)
    val currentModel by rememberUpdatedState(model)
    val select by rememberUpdatedState(onSelect)

    fun fit() {
        val v = viewport.value
        transform.value = fitTransform(currentLayout.width * density, currentLayout.height * density, v.width.toFloat(), v.height.toFloat(), 24f * density)
    }
    // Fit for a new key at once when the canvas has a size; otherwise at its first size.
    LaunchedEffect(fitKey) {
        if (viewport.value.width > 0 && viewport.value.height > 0) {
            fitted.value = fitKey
            fit()
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .clipToBounds()
            .background(tokens.bgSolid.color)
            .testTag("org-canvas")
            .onSizeChanged { size ->
                viewport.value = size
                if (size.width > 0 && size.height > 0 && fitted.value != fitKey) {
                    fitted.value = fitKey
                    fit()
                }
            }
            .pointerInput(Unit) { detectTapGestures(onTap = { select(null) }) }
            .pointerInput(Unit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    if (drag.dragId != null) return@detectTransformGestures
                    var t = panBy(transform.value, pan.x, pan.y)
                    if (zoom != 1f) t = zoomAt(t, zoom, centroid.x, centroid.y)
                    transform.value = t
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type != PointerEventType.Scroll) continue
                        val wheel = event.changes.firstOrNull() ?: continue
                        val dx = wheel.scrollDelta.x
                        val dy = wheel.scrollDelta.y
                        if (dx == 0f && dy == 0f) continue
                        wheel.consume()
                        // A wheel notch is ~one CSS step of 100 px.
                        transform.value = if (event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed) {
                            zoomAt(transform.value, wheelFactor(dy * 100f), wheel.position.x, wheel.position.y)
                        } else {
                            panBy(transform.value, -dx * 100f * density / 2, -dy * 100f * density / 2)
                        }
                    }
                }
            },
    ) {
        Box(
            Modifier
                .wrapContentSize(Alignment.TopStart, unbounded = true)
                .requiredSize(layout.width.dp, layout.height.dp)
                .graphicsLayer {
                    val t = transform.value
                    transformOrigin = TransformOrigin(0f, 0f)
                    translationX = t.x
                    translationY = t.y
                    scaleX = t.scale
                    scaleY = t.scale
                }
                .testTag("org-tree"),
        ) {
            val line = tokens.border.color
            Canvas(Modifier.requiredSize(layout.width.dp, layout.height.dp)) {
                val d = this.density
                for (s in layout.lines) {
                    drawLine(line, Offset(s.x1 * d, s.y1 * d), Offset(s.x2 * d, s.y2 * d), strokeWidth = 1f * d)
                }
            }
            for (zone in layout.departments) {
                key("dept-" + zone.id) { DeptZone(zone.name, zone.id, Modifier.offset(zone.x.dp, zone.y.dp).size(zone.w.dp, zone.h.dp)) }
            }
            for (pill in layout.pills) {
                key("pill-" + pill.ownerId + pill.kind) {
                    ChartPill(
                        pill.text, pill.kind, pill.needs, Modifier.offset(pill.x.dp, pill.y.dp).width(pill.w.dp),
                        open = pill.open, ownerId = pill.ownerId,
                        onToggle = if (pill.kind == OrgPillKind.CHATS) ({ onToggleChats(pill.ownerId) }) else null,
                    )
                }
            }
            for (box in layout.cards) {
                key(box.node.id) {
                    val node = box.node
                    val glow by remember(drag, node.id) { derivedStateOf { drag.glowOf(node.id) } }
                    val dimmed by remember(drag, node.id) { derivedStateOf { drag.dragId == node.id } }
                    val draggable = onReparent != null && canDragNode(node)
                    OrgNodeCard(
                        node,
                        selected = node.id == selectedId,
                        glow = glow,
                        dimmed = dimmed,
                        modifier = Modifier
                            .offset(box.x.dp, box.y.dp)
                            .size(box.w.dp, box.h.dp)
                            .let { if (draggable) it.reparentDrag(node, box.x, box.y, density, drag, { currentModel }, { currentLayout }, onReparent) else it },
                    ) { onSelect(node.id) }
                }
            }
            DragGhost(drag, layout)
        }
        ZoomControls(
            scale = { transform.value.scale },
            onZoom = { factor ->
                val v = viewport.value
                transform.value = zoomAt(transform.value, factor, v.width / 2f, v.height / 2f)
            },
            onFit = ::fit,
            modifier = Modifier.align(Alignment.BottomEnd).padding(12.dp),
        )
    }
}

private fun Modifier.reparentDrag(
    node: OrgNode,
    x: Float,
    y: Float,
    density: Float,
    drag: OrgDragState,
    model: () -> OrgTreeModel,
    layout: () -> OrgLayout,
    onReparent: ((String, String) -> Unit)?,
): Modifier = pointerInput(node.id, x, y) {
    val origin = Offset(x * density, y * density)
    var at = Offset.Zero
    detectDragGesturesAfterLongPress(
        onDragStart = { local ->
            at = origin + local
            drag.start(model(), node.id, at)
        },
        onDrag = { change, amount ->
            change.consume()
            at += amount
            drag.move(layout(), at, density)
        },
        onDragEnd = { drag.end()?.let { (id, superior) -> onReparent?.invoke(id, superior) } },
        onDragCancel = { drag.end() },
    )
}

/** The dragged agent's name following the finger; the finger is read only where it is placed. */
@Composable
private fun DragGhost(drag: OrgDragState, layout: OrgLayout) {
    val id = drag.dragId ?: return
    val node = layout.card(id)?.node ?: return
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier
            .offset { drag.pointer.value.let { IntOffset(it.x.roundToInt() + 12, it.y.roundToInt() + 12) } }
            .clip(shape)
            .background(tokens.panel.color)
            .border(1.dp, tokens.accent2.color, shape)
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("org-drag-ghost"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(orgIconVector(node.icon), 14.dp, tokens.accent2.color)
        T(node.name, 12f, tokens.text.color, weight = FontWeight.Medium)
    }
}

@Composable
private fun DeptZone(name: String, id: String, modifier: Modifier) {
    val tokens = LocalPpmTokens.current
    val info = tokens.info
    Box(modifier.testTag("org-dept-$id")) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(info.opacity(0.05).color)
                .dashedBorder(1.dp, info.opacity(0.45).color, 14.dp),
        )
        Row(
            Modifier.offset(10.dp, (-9).dp).height(18.dp)
                .background(tokens.bgSolid.color, RoundedCornerShape(6.dp))
                .border(1.dp, info.opacity(0.45).color, RoundedCornerShape(6.dp))
                .padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PpmIcon(ProductIcon.FolderTree, 12.dp, info.color)
            T(name, 10.5f, info.color, weight = FontWeight.SemiBold)
        }
    }
}

/**
 * A node's chats pill ("N chats", or "Hide chats" once unfolded; a tap toggles that node) or a
 * "+N more" one (`ChatsPill`).
 */
@Composable
private fun ChartPill(
    text: String,
    kind: OrgPillKind,
    needs: Boolean,
    modifier: Modifier,
    open: Boolean = false,
    ownerId: String = "",
    onToggle: (() -> Unit)? = null,
) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(50)
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.height(22.dp)
                .clip(shape)
                .background(if (kind == OrgPillKind.CHATS) tokens.panel.color else Color.Transparent)
                .dashedBorder(1.dp, tokens.border.color, 11.dp)
                .then(if (onToggle != null) Modifier.ppmClickable(shape = shape, onClickLabel = text, onClick = onToggle) else Modifier)
                .padding(horizontal = 8.dp)
                .testTag(if (kind == OrgPillKind.CHATS) "org-chats-pill-$ownerId" else "org-more-chats"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (kind == OrgPillKind.CHATS) PpmIcon(if (open) ProductIcon.ChevronUp else ProductIcon.MessageSquare, 12.dp, tokens.text3.color)
            T(text, 10.5f, tokens.text3.color)
            if (needs) Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(tokens.error.color))
        }
    }
}

@Composable
private fun ZoomControls(scale: () -> Float, onZoom: (Float) -> Unit, onFit: () -> Unit, modifier: Modifier) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(50)
    Row(
        modifier.clip(shape).background(tokens.panel.color).border(1.dp, tokens.border.color, shape).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconBtn(ProductIcon.ZoomOut, "Zoom out", size = 28.dp) { onZoom(1f / ORG_ZOOM_STEP) }
        ZoomLabel(scale)
        IconBtn(ProductIcon.ZoomIn, "Zoom in", size = 28.dp) { onZoom(ORG_ZOOM_STEP) }
        IconBtn(ProductIcon.Maximize, "Fit to screen", size = 28.dp, onClick = onFit)
    }
}

/** The percentage alone recomposes as the chart zooms. */
@Composable
private fun ZoomLabel(scale: () -> Float) {
    val tokens = LocalPpmTokens.current
    val text = "${(scale() * 100).roundToInt()}%"
    T(text, 10.5f, tokens.text2.color, Modifier.width(36.dp).semantics { contentDescription = text }.testTag("org-zoom"))
}
