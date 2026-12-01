package dev.ohmyoops.ppm.state.org

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/*
 * Where every card, department zone, pill and connector of the tablet chart sits, computed once per
 * chart (not per frame) so pan, zoom and drag only move a layer. Units are dp; the canvas multiplies
 * by density. The web lays the same tree out with nested CSS lists (`org-chart-tree.css`): 18 dp
 * stems, 5 dp beside each item, departments as labelled dashed zones.
 */

object OrgLayoutSizes {
    const val NODE_W = 150f
    const val ASSISTANT_W = 196f
    const val CHAT_W = 136f
    const val NODE_H = 72f
    const val CHAT_H = 58f
    const val STEM = 18f
    const val DEPT_STEM = 14f
    const val SIBLING = 10f
    const val DEPT_SIDE = 8f
    const val DEPT_PAD_X = 6f
    const val DEPT_PAD_TOP = 4f
    const val DEPT_PAD_BOTTOM = 8f
    const val PILL_H = 22f

    fun cardWidth(kind: OrgNodeKind) = when (kind) {
        OrgNodeKind.ASSISTANT -> ASSISTANT_W
        OrgNodeKind.CHAT -> CHAT_W
        else -> NODE_W
    }

    fun cardHeight(kind: OrgNodeKind) = if (kind == OrgNodeKind.CHAT) CHAT_H else NODE_H

    /** A pill's width for its text at 10.5 sp: padding, the icon when it has one, and ~5.6 dp a character. */
    fun pillWidth(text: String, icon: Boolean) = 16f + (if (icon) 16f else 0f) + text.length * 5.6f + (if (icon) 10f else 0f)
}

data class OrgCardBox(val node: OrgNode, val x: Float, val y: Float, val w: Float, val h: Float) {
    fun contains(px: Float, py: Float) = px >= x && px <= x + w && py >= y && py <= y + h
}

data class OrgDeptBox(val id: String, val name: String, val x: Float, val y: Float, val w: Float, val h: Float)

enum class OrgPillKind { CHATS, MORE }

/**
 * A node's chats pill ([OrgPillKind.CHATS]: "N chats" while folded, [needs] when one waits on the
 * user; "Hide chats" once [open]) or a "+N more" one. Tapping a chats pill unfolds or folds that node's chats.
 */
data class OrgPillBox(
    val ownerId: String,
    val kind: OrgPillKind,
    val text: String,
    val needs: Boolean,
    val x: Float,
    val y: Float,
    val w: Float,
    val open: Boolean = false,
) {
    fun contains(px: Float, py: Float) = px >= x && px <= x + w && py >= y && py <= y + OrgLayoutSizes.PILL_H
}

data class OrgSegment(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

class OrgLayout(
    val width: Float,
    val height: Float,
    val cards: List<OrgCardBox>,
    val departments: List<OrgDeptBox>,
    val pills: List<OrgPillBox>,
    val lines: List<OrgSegment>,
) {
    private val byId = cards.associateBy { it.node.id }

    fun card(id: String): OrgCardBox? = byId[id]

    /** The card under a point (content dp), topmost last drawn. */
    fun cardAt(x: Float, y: Float): OrgCardBox? = cards.lastOrNull { it.contains(x, y) }

    /** The chats pill under a point (content dp), if any. */
    fun chatsPillAt(x: Float, y: Float): OrgPillBox? = pills.lastOrNull { it.kind == OrgPillKind.CHATS && it.contains(x, y) }
}

/** A measured piece of a row: its size, and where its connector meets its top. */
private abstract class Piece {
    abstract val w: Float
    abstract val h: Float

    /** The x of the connector's end, from the piece's left. */
    abstract val anchor: Float

    abstract fun place(x: Float, y: Float, out: Out)
}

private class Out {
    val cards = ArrayList<OrgCardBox>()
    val depts = ArrayList<OrgDeptBox>()
    val pills = ArrayList<OrgPillBox>()
    val lines = ArrayList<OrgSegment>()
}

/**
 * Pieces side by side. Under a card ([edge] false) a lone piece hangs from one straight line, several
 * from a bus [stem] below the card with a drop of [stem] to each. Inside a department ([edge] true) the
 * zone's top is the line: a lone piece sits right there, several hang from a bus.
 */
private class Row(val pieces: List<Piece>, val stem: Float, val edge: Boolean = false) {
    val w: Float = if (pieces.isEmpty()) 0f else pieces.sumOf { it.w.toDouble() }.toFloat() + OrgLayoutSizes.SIBLING * (pieces.size - 1)

    val h: Float = when {
        pieces.isEmpty() -> 0f
        edge -> pieces.maxOf { it.h } + if (pieces.size == 1) 0f else stem
        else -> pieces.maxOf { it.h } + if (pieces.size == 1) stem else stem * 2
    }

    /** Places the row with its left at [x] and its top at [top], under a parent centred at [px]. */
    fun place(x: Float, top: Float, px: Float, out: Out) {
        if (pieces.isEmpty()) return
        if (pieces.size == 1) {
            val p = pieces[0]
            if (edge) {
                p.place(x, top, out)
            } else {
                out.lines += OrgSegment(px, top, x + p.anchor, top + stem)
                p.place(x, top + stem, out)
            }
            return
        }
        val bus = if (edge) top else top + stem
        if (!edge) out.lines += OrgSegment(px, top, px, bus)
        var at = x
        var first = Float.NaN
        var last = Float.NaN
        for (p in pieces) {
            val ax = at + p.anchor
            if (first.isNaN()) first = ax
            last = ax
            out.lines += OrgSegment(ax, bus, ax, bus + stem)
            p.place(at, bus + stem, out)
            at += p.w + OrgLayoutSizes.SIBLING
        }
        out.lines += OrgSegment(if (edge) first else min(first, px), bus, if (edge) last else max(last, px), bus)
    }
}

private class NodePiece(val node: OrgNode, val row: Row) : Piece() {
    val cw = OrgLayoutSizes.cardWidth(node.kind)
    val ch = OrgLayoutSizes.cardHeight(node.kind)
    override val w = max(cw, row.w)
    override val h = ch + row.h
    override val anchor = w / 2

    override fun place(x: Float, y: Float, out: Out) {
        val cx = x + w / 2
        out.cards += OrgCardBox(node, cx - cw / 2, y, cw, ch)
        row.place(x + (w - row.w) / 2, y + ch, cx, out)
    }
}

private class DeptPiece(val id: String, val name: String, val inner: Row) : Piece() {
    /** Room for the label that sits across the top border. */
    private val labelW = OrgLayoutSizes.pillWidth(name, icon = true) + 20f
    private val boxW = max(inner.w + OrgLayoutSizes.DEPT_PAD_X * 2, labelW)
    private val innerTop = OrgLayoutSizes.DEPT_PAD_TOP + OrgLayoutSizes.DEPT_STEM
    override val w = boxW + OrgLayoutSizes.DEPT_SIDE * 2
    override val h = innerTop + inner.h + OrgLayoutSizes.DEPT_PAD_BOTTOM
    override val anchor = w / 2

    override fun place(x: Float, y: Float, out: Out) {
        val bx = x + OrgLayoutSizes.DEPT_SIDE
        out.depts += OrgDeptBox(id, name, bx, y, boxW, h)
        inner.place(bx + (boxW - inner.w) / 2, y + innerTop, bx + boxW / 2, out)
    }
}

private class PillPiece(val ownerId: String, val kind: OrgPillKind, val text: String, val needs: Boolean, val open: Boolean = false) : Piece() {
    override val w = OrgLayoutSizes.pillWidth(text, icon = kind == OrgPillKind.CHATS)
    override val h = OrgLayoutSizes.PILL_H
    override val anchor = w / 2

    override fun place(x: Float, y: Float, out: Out) {
        out.pills += OrgPillBox(ownerId, kind, text, needs, x, y, w, open)
    }
}

/** The words on a node's chats pill: how many while folded, "Hide chats" once unfolded. */
fun chatsPillText(count: Int, open: Boolean): String = if (open) "Hide chats" else "$count chat" + if (count == 1) "" else "s"

/**
 * Chats are always folded (66af192b7): every node that started chats carries one pill, and only the
 * nodes in [openChats] show their chats as cards, with "+N more" and the pill (now "Hide chats") after them.
 */
private fun measure(node: OrgNode, model: OrgTreeModel, openChats: Set<String>): NodePiece {
    val pieces = ArrayList<Piece>()
    for (g in groupReports(node, model.departments)) {
        val dept = g.department
        if (dept != null) {
            pieces += DeptPiece(dept.id, dept.name, Row(g.nodes.map { measure(it, model, openChats) }, OrgLayoutSizes.DEPT_STEM, edge = true))
        } else {
            g.nodes.forEach { pieces += measure(it, model, openChats) }
        }
    }
    val chatCount = node.chats.size + node.moreChats
    val open = chatCount > 0 && node.id in openChats
    if (open) {
        node.chats.forEach { pieces += NodePiece(it, Row(emptyList(), OrgLayoutSizes.STEM)) }
        if (node.moreChats > 0) pieces += PillPiece(node.id, OrgPillKind.MORE, "+" + node.moreChats + " more", false)
    }
    if (chatCount > 0) {
        pieces += PillPiece(node.id, OrgPillKind.CHATS, chatsPillText(chatCount, open), !open && node.chats.any { it.state == "needs" }, open)
    }
    return NodePiece(node, Row(pieces, OrgLayoutSizes.STEM))
}

/** The whole chart laid out from its root, with [margin] dp around it; [openChats] are the nodes whose chats the reader unfolded. */
fun layoutOrgTree(model: OrgTreeModel, openChats: Set<String> = emptySet(), margin: Float = 0f): OrgLayout {
    val root = measure(model.root, model, openChats)
    val out = Out()
    root.place(margin, margin, out)
    return OrgLayout(root.w + margin * 2, root.h + margin * 2, out.cards, out.depts, out.pills, out.lines)
}

// ---- Pan and zoom (`org-canvas-math.ts`) ----

/** Maps content pixels to viewport pixels as `translate(x, y) scale(scale)`, origin at the content's top-left. */
data class CanvasTransform(val x: Float, val y: Float, val scale: Float)

const val ORG_MIN_SCALE = 0.25f
const val ORG_MAX_SCALE = 1.5f
const val ORG_ZOOM_STEP = 1.2f

fun clampScale(s: Float): Float = min(ORG_MAX_SCALE, max(ORG_MIN_SCALE, s))

/** Everything in view, centred sideways and never magnified past 100%. */
fun fitTransform(contentW: Float, contentH: Float, viewW: Float, viewH: Float, pad: Float = 24f): CanvasTransform {
    if (contentW <= 0 || contentH <= 0 || viewW <= 0 || viewH <= 0) return CanvasTransform(0f, 0f, 1f)
    val scale = clampScale(min(1f, min((viewW - pad * 2) / contentW, (viewH - pad * 2) / contentH)))
    return CanvasTransform((viewW - contentW * scale) / 2, pad, scale)
}

/** Zooms by [factor] keeping the content under ([px], [py]) (viewport pixels) where it is. */
fun zoomAt(t: CanvasTransform, factor: Float, px: Float, py: Float): CanvasTransform {
    val scale = clampScale(t.scale * factor)
    if (scale == t.scale) return t
    val k = scale / t.scale
    return CanvasTransform(px - (px - t.x) * k, py - (py - t.y) * k, scale)
}

fun panBy(t: CanvasTransform, dx: Float, dy: Float): CanvasTransform = t.copy(x = t.x + dx, y = t.y + dy)

/** The multiplier a ctrl-wheel step of [deltaY] (CSS pixels) stands for. */
fun wheelFactor(deltaY: Float): Float = exp(-deltaY * 0.0025f)
