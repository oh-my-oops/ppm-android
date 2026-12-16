package dev.ohmyoops.ppm.app.ui.phone.files

import dev.ohmyoops.ppm.client.XlsxCellStyle
import dev.ohmyoops.ppm.client.XlsxSheet

/*
 * How the workbook preview draws a sheet the way the file says it looks (`xlsx-preview-model.ts`):
 * the format's text, styles, widths and heights, merged areas, spilled text and shared borders.
 */

/** The font size of an unstyled cell at 100%, in dp. */
const val XLSX_BASE_FONT_PX = 13.0

/** The zoom steps offered. */
val XLSX_ZOOMS = listOf(0.5, 0.75, 0.9, 1.0, 1.25, 1.5, 2.0)

/** The text a cell shows: its formatted text if the format changed it, else its value. */
fun xlsxCellText(data: XlsxSheet, row: Int, col: Int): String =
    data.display?.getOrNull(row)?.getOrNull(col) ?: data.rows.getOrNull(row)?.getOrNull(col) ?: ""

fun xlsxCellStyle(data: XlsxSheet, row: Int, col: Int): XlsxCellStyle {
    val id = data.cellStyles?.getOrNull(row)?.getOrNull(col) ?: 0
    return data.styles?.getOrNull(id) ?: XlsxCellStyle.EMPTY
}

/** Where cells sit at a zoom: column lefts and widths, row tops and heights, in dp. */
data class XlsxGeometry(
    val widths: List<Int>,
    val lefts: List<Int>,
    val heights: List<Int>,
    val tops: List<Int>,
    val totalWidth: Int,
    val totalHeight: Int,
)

private fun jsRound(v: Double): Int = Math.round(v).toInt()

/** The key of a cell in an [XlsxMergeIndex]. */
fun xlsxCellKey(row: Int, col: Int): Long = (row.toLong() shl 32) or col.toLong()

/**
 * The sheet's geometry (`sheetGeometry`): a column keeps the file's width; one the file leaves unset is
 * sized to the text it shows (a merged title left out). Rows take the file's heights, else its default.
 */
fun xlsxSheetGeometry(data: XlsxSheet, zoom: Double): XlsxGeometry {
    val wide = data.merges.orEmpty().filter { it[3] > it[1] }.map { xlsxCellKey(it[0], it[1]) }.toSet()
    val sample = data.rows.take(XLSX_WIDTH_SAMPLE_ROWS).mapIndexed { r, row ->
        row.mapIndexed { c, v -> if (xlsxCellKey(r, c) in wide) null else data.display?.getOrNull(r)?.getOrNull(c) ?: v }
    }
    val auto = xlsxColumnWidths(sample, data.columns)
    val file = data.colWidths
    val widths = (0 until data.columns).map { c ->
        val set = file?.getOrNull(c)
        val px = set ?: if (file != null) {
            maxOf(data.defaultColWidth ?: XLSX_MIN_COL_WIDTH.toDouble(), minOf(auto[c], XLSX_MAX_COL_WIDTH).toDouble())
        } else {
            auto[c].toDouble()
        }
        jsRound(px * zoom)
    }
    val lefts = ArrayList<Int>(widths.size)
    var x = 0
    for (w in widths) {
        lefts += x
        x += w
    }
    val base = data.defaultRowHeight ?: 28.0
    val heights = ArrayList<Int>(data.rows.size)
    val tops = ArrayList<Int>(data.rows.size)
    var y = 0
    for (r in data.rows.indices) {
        val h = jsRound((data.rowHeights?.get(r) ?: base) * zoom)
        heights += h
        tops += y
        y += h
    }
    return XlsxGeometry(widths, lefts, heights, tops, x, y)
}

/**
 * Merged areas by their top-left cell (to their last row and column), and which cells they cover.
 * Nothing is expanded per cell: a 100,000-row merge costs one entry. [covers] finds the areas over a
 * row in a centred interval tree (log of the merges, plus those that span the row).
 */
class XlsxMergeIndex(merges: List<List<Int>>?) {
    private class Area(val r0: Int, val c0: Int, val r1: Int, val c1: Int)

    private class Node(val center: Int, val byStart: List<Area>, val byEnd: List<Area>, val left: Node?, val right: Node?)

    private val areas = merges.orEmpty().filter { it.size >= 4 }.map { Area(it[0], it[1], it[2], it[3]) }

    val anchors: Map<Long, Pair<Int, Int>> = areas.associate { xlsxCellKey(it.r0, it.c0) to (it.r1 to it.c1) }

    private val root = build(areas)

    private fun build(list: List<Area>): Node? {
        if (list.isEmpty()) return null
        val ends = list.flatMap { listOf(it.r0, it.r1) }.sorted()
        val center = ends[ends.size / 2]
        val here = list.filter { it.r0 <= center && it.r1 >= center }
        return Node(
            center,
            here.sortedBy { it.r0 },
            here.sortedByDescending { it.r1 },
            build(list.filter { it.r1 < center }),
            build(list.filter { it.r0 > center }),
        )
    }

    /** The cell lies inside a merged area other than as its first cell, so the area draws it. */
    fun covers(row: Int, col: Int): Boolean {
        var node = root
        while (node != null) {
            when {
                row < node.center -> {
                    for (a in node.byStart) {
                        if (a.r0 > row) break
                        if (col in a.c0..a.c1 && (row != a.r0 || col != a.c0)) return true
                    }
                    node = node.left
                }
                row > node.center -> {
                    for (a in node.byEnd) {
                        if (a.r1 < row) break
                        if (col in a.c0..a.c1 && (row != a.r0 || col != a.c0)) return true
                    }
                    node = node.right
                }
                else -> return node.byStart.any { col in it.c0..it.c1 && (row != it.r0 || col != it.c0) }
            }
        }
        return false
    }
}

fun xlsxMergeIndex(merges: List<List<Int>>?): XlsxMergeIndex = XlsxMergeIndex(merges)

/** Rows a merged area starts on above [start] that still reach it: drawn even when scrolled out. */
fun xlsxMergeAnchorsAbove(merges: List<List<Int>>?, start: Int): List<Int> =
    merges.orEmpty().filter { it[0] < start && it[2] >= start }.map { it[0] }.distinct()

/**
 * How many columns to the right a cell's text may spill into (`spillColumns`): unwrapped left text runs
 * over the following empty, unmerged, visible cells, at most 8.
 */
fun xlsxSpillColumns(data: XlsxSheet, row: Int, col: Int, merges: XlsxMergeIndex, widths: List<Int>): Int {
    val style = xlsxCellStyle(data, row, col)
    if (style.wrap || (style.align != null && style.align != "left" && style.align != "justify")) return 0
    var n = 0
    var c = col + 1
    while (c < data.columns && n < 8) {
        val key = xlsxCellKey(row, c)
        if (xlsxCellText(data, row, c) != "" || merges.covers(row, c) || key in merges.anchors) break
        if (widths.getOrNull(c) == 0) break
        n++
        c++
    }
    return n
}

/** The border sides a cell draws itself: top and left are left to a neighbour already drawing that line. */
data class XlsxBorders(val top: String? = null, val right: String? = null, val bottom: String? = null, val left: String? = null)

fun xlsxOwnBorders(data: XlsxSheet, row: Int, col: Int): XlsxBorders {
    val s = xlsxCellStyle(data, row, col)
    return XlsxBorders(
        top = s.borderTop?.takeUnless { row > 0 && xlsxCellStyle(data, row - 1, col).borderBottom != null },
        right = s.borderRight,
        bottom = s.borderBottom,
        left = s.borderLeft?.takeUnless { col > 0 && xlsxCellStyle(data, row, col - 1).borderRight != null },
    )
}

/** A cell's font size at [zoom], scaled by the workbook's own size. */
fun xlsxFontPx(style: XlsxCellStyle, baseFontSize: Double?, zoom: Double): Double {
    val size = style.fontSize
    val scale = if (size != null && size != 0.0 && baseFontSize != null && baseFontSize != 0.0) size / baseFontSize else 1.0
    return Math.round(XLSX_BASE_FONT_PX * scale * zoom * 10) / 10.0
}

data class XlsxPopoverPlace(val left: Int, val top: Int, val width: Int)

/** The value popover under the cell, kept inside the part of the grid on screen with an 8 dp margin. */
fun xlsxPopoverPlacement(
    cellLeft: Int, cellTop: Int, cellHeight: Int,
    viewLeft: Int, viewWidth: Int, popWidth: Int,
): XlsxPopoverPlace {
    val width = maxOf(160, minOf(popWidth, viewWidth - 16))
    val min = viewLeft + 8
    val max = viewLeft + viewWidth - width - 8
    return XlsxPopoverPlace(maxOf(min, minOf(cellLeft, max)), cellTop + cellHeight + 4, width)
}

/** The next zoom step from [zoom] in [direction] (+1 or -1), held to the steps offered. */
fun xlsxStepZoom(zoom: Double, direction: Int): Double {
    val i = XLSX_ZOOMS.indexOfFirst { it >= zoom - 1e-9 }
    val at = if (i == -1) XLSX_ZOOMS.size - 1 else i
    return XLSX_ZOOMS[(at + direction).coerceIn(0, XLSX_ZOOMS.size - 1)]
}

/** One side of a CSS border the server sends (`1px solid #BFBFBF`, `3px double`): width in px, style, colour. */
data class XlsxBorderSide(val width: Int, val style: String, val color: Long)

fun parseXlsxBorder(css: String?): XlsxBorderSide? {
    if (css.isNullOrBlank()) return null
    val parts = css.trim().split(Regex("\\s+"))
    val width = parts.firstOrNull()?.removeSuffix("px")?.toIntOrNull() ?: 1
    val style = parts.getOrNull(1) ?: "solid"
    val color = parseXlsxColor(parts.getOrNull(2)) ?: 0xFF000000
    return XlsxBorderSide(width, style, color)
}

/** `#RRGGBB` as an ARGB value, or null. */
fun parseXlsxColor(hex: String?): Long? {
    val h = hex?.removePrefix("#") ?: return null
    if (h.length != 6) return null
    return h.toLongOrNull(16)?.let { 0xFF000000 or it }
}
