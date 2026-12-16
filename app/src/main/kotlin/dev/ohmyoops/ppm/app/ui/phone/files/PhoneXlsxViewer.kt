package dev.ohmyoops.ppm.app.ui.phone.files

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.SelectField
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.XlsxSheet
import dev.ohmyoops.ppm.client.xlsxSheet
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.kit.KitSpec
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.util.Locale

/** `.xlsx` and `.xlsm` open in the read-only preview; `.xls` stays a file the phone does not open. */
fun isPhoneXlsxPath(path: String?): Boolean {
    val ext = path.orEmpty().substringAfterLast('/').substringAfterLast('\\').substringAfterLast('.', "").lowercase(Locale.ROOT)
    return ext == "xlsx" || ext == "xlsm"
}

/**
 * Which sheet to load after loading [requested] failed with HTTP [status], or null to keep the
 * sheet on screen (`sheetAfterError`): only a 404 (the sheet is gone) moves to the first sheet.
 */
fun xlsxSheetAfterError(status: Int?, requested: Int): Int? = if (status == 404 && requested != 0) 0 else null

const val XLSX_MIN_COL_WIDTH = 64
const val XLSX_MAX_COL_WIDTH = 320
const val XLSX_WIDTH_SAMPLE_ROWS = 200

/** Each column's width (`columnWidths`): its longest value in the first 200 rows, held between 64 and 320. */
fun xlsxColumnWidths(rows: List<List<String?>>, columns: Int): List<Int> {
    val longest = IntArray(columns)
    for (r in 0 until minOf(rows.size, XLSX_WIDTH_SAMPLE_ROWS)) {
        val row = rows[r]
        for (c in 0 until minOf(row.size, columns)) {
            val v = row[c] ?: continue
            if (v.isEmpty()) continue
            val len = v.split('\n').maxOf { it.length }
            if (len > longest[c]) longest[c] = len
        }
    }
    return longest.map { len -> Math.round(minOf(XLSX_MAX_COL_WIDTH.toDouble(), maxOf(XLSX_MIN_COL_WIDTH.toDouble(), len * 7.2 + 18))).toInt() }
}

/** `A` … `Z`, `AA` …: the letters of the 0-based [index]-th column. */
fun xlsxColumnLetters(index: Int): String {
    var n = index + 1
    val out = StringBuilder()
    while (n > 0) {
        val r = (n - 1) % 26
        out.insert(0, ('A' + r))
        n = (n - 1) / 26
    }
    return out.toString()
}

data class XlsxCell(val row: Int, val col: Int)

data class PhoneXlsxState(
    val data: XlsxSheet? = null,
    /** The sheet picked and not yet loaded; its tab is lit until it loads or fails. */
    val pending: Int? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val selected: XlsxCell? = null,
    /** The grid's zoom, one of [XLSX_ZOOMS]. */
    val zoom: Double = 1.0,
) {
    val litSheet: Int get() = pending ?: data?.sheet ?: 0
}

/**
 * `xlsx-preview.tsx`'s state: one sheet at a time, only the latest request's answer applied; a
 * failed reload keeps the sheet on screen with the reason above it, and a 404 for another sheet
 * goes back to the first.
 */
class PhoneXlsxController(
    private val load: suspend (sheet: Int) -> XlsxSheet,
    scope: CoroutineScope,
) : AutoCloseable {
    private val owner = CoroutineScope(scope.coroutineContext + Job(scope.coroutineContext[Job]))
    private val mutable = MutableStateFlow(PhoneXlsxState())
    val state: StateFlow<PhoneXlsxState> = mutable.asStateFlow()
    private var request = 0
    private var job: Job? = null

    fun start() = fetch(0, quiet = false)

    /** A sheet tab. */
    fun pick(sheet: Int) {
        if (sheet != mutable.value.litSheet) fetch(sheet, quiet = false)
    }

    /** The file changed: reload, keeping the sheet on screen (a tab picked but not loaded is still the one wanted). */
    fun fileChanged() {
        val wanted = mutable.value.pending
        fetch(wanted ?: mutable.value.data?.sheet ?: 0, quiet = wanted == null)
    }

    /** A tapped cell opens its value; the same cell again closes it. */
    fun select(cell: XlsxCell) {
        mutable.value = mutable.value.copy(selected = if (mutable.value.selected == cell) null else cell)
    }

    /** The value popover's Close, Back, or a tap on the paper. */
    fun deselect() {
        mutable.value = mutable.value.copy(selected = null)
    }

    fun setZoom(zoom: Double) {
        mutable.value = mutable.value.copy(zoom = zoom)
    }

    private fun fetch(target: Int, quiet: Boolean) {
        val id = ++request
        job?.cancel()
        mutable.value = mutable.value.copy(loading = true, pending = if (quiet) mutable.value.pending else target)
        job = owner.launch {
            try {
                val sheet = load(target)
                if (id != request) return@launch
                val current = mutable.value
                mutable.value = current.copy(
                    data = sheet, error = null, pending = null, loading = false,
                    selected = if (sheet.sheet != current.data?.sheet) null else current.selected,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                if (id != request) return@launch
                val instead = xlsxSheetAfterError((error as? PpmError.Server)?.status, target)
                if (instead != null) {
                    fetch(instead, quiet)
                    return@launch
                }
                mutable.value = mutable.value.copy(error = error.message ?: "Failed to read workbook", pending = null, loading = false)
            }
        }
    }

    override fun close() = owner.cancel()
}

/** The xlsx preview of a file tab: reads through `/files/xlsx-sheet` and follows the file's changes. */
@Composable
internal fun PhoneXlsxViewerHost(model: AppModel, project: String?, path: String, modifier: Modifier = Modifier) {
    val api = model.api
    val controller = remember(api, project, path) {
        api?.let { client -> PhoneXlsxController({ sheet -> client.xlsxSheet(project, path, sheet) }, model.scope) }
    }
    DisposableEffect(controller) {
        controller?.start()
        onDispose { controller?.close() }
    }
    LaunchedEffect(controller, project, path) {
        if (controller == null || project == null) return@LaunchedEffect
        model.fileChangedEvents.collect { (p, changed) -> if (p == project && changed == path) controller.fileChanged() }
    }
    if (controller == null) {
        XlsxMessage("Failed to load workbook.", "Connect to a server to read it.", modifier)
        return
    }
    PhoneXlsxViewer(controller, modifier)
}

// The sheet is drawn on paper, as Excel and the web draw it, whatever PPM's theme.
private val PAPER = Color.White
private val INK = Color(0xFF1F1F1F)
private val GRIDLINE = Color(0xFFE3E3E3)
private val HEADER_FILL = Color(0xFFF3F3F3)
private val HEADER_LINE = Color(0xFFD4D4D4)
private val HEADER_INK = Color(0xFF666666)
private val HEADER_LIT = Color(0xFFDDE7F6)
private val PICKED = Color(0xFF1A73E8)
private val POPOVER_LINE = Color(0xFFDADCE0)
private val MUTED_INK = Color(0xFF80868B)
private val HEADER_HEIGHT = 22.dp
private val ROW_NUMBER_WIDTH = 44.dp
/** How far past the screen a clipped cell still reaches, so its cut edges are never seen, in dp. */
internal const val XLSX_CELL_MARGIN = 48f

/**
 * What of a cell from [start] over [size] dp is laid out, as its start and length: all of it, unless it
 * is longer than the screen ([from]..[to]) and both margins, when only its part within those is.
 */
internal fun xlsxOnScreen(start: Int, size: Int, from: Float, to: Float): Pair<Float, Float> {
    if (size <= to - from + 2 * XLSX_CELL_MARGIN) return start.toFloat() to size.toFloat()
    val a = maxOf(start.toFloat(), from - XLSX_CELL_MARGIN)
    val b = minOf((start + size).toFloat(), to + XLSX_CELL_MARGIN)
    return a to maxOf(0f, b - a)
}

/**
 * Where a cell's text is laid out along one axis: the whole span when it is at most [limit] dp, else a
 * [limit]-long window at the span's start, middle or end ([bias] -1, 0, 1), where the text sits anyway.
 */
internal fun xlsxTextWindow(start: Int, size: Int, bias: Float, limit: Float): Pair<Float, Float> {
    if (size <= limit) return start.toFloat() to size.toFloat()
    return start + (size - limit) * (bias + 1f) / 2f to limit
}

private const val OVERSCAN_ROWS = 6
private const val OVERSCAN_COLUMNS = 2
private const val POPOVER_WIDTH = 320

/** The cells from [from] to [to] (dp along one axis), widened by [overscan] each side. */
private fun visibleRange(starts: List<Int>, sizes: List<Int>, from: Float, to: Float, overscan: Int): IntRange {
    if (starts.isEmpty()) return IntRange.EMPTY
    var lo = 0
    var hi = starts.size - 1
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (starts[mid] + sizes[mid] <= from) lo = mid + 1 else hi = mid
    }
    var last = lo
    while (last + 1 < starts.size && starts[last + 1] < to) last++
    return maxOf(0, lo - overscan)..minOf(starts.size - 1, last + overscan)
}

@Composable
internal fun PhoneXlsxViewer(controller: PhoneXlsxController, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val st by controller.state.collectAsState()
    val data = st.data
    if (data == null) {
        if (st.loading) XlsxMessage(null, "Reading workbook...", modifier, loading = true)
        else XlsxMessage("Failed to load workbook.", st.error.orEmpty(), modifier)
        return
    }
    val scroll = remember { XlsxScroll() }
    // A different sheet starts at its top-left corner.
    LaunchedEffect(data.sheet) { scroll.reset() }
    BackHandler(enabled = st.selected != null) { controller.deselect() }
    val grouped = NumberFormat.getIntegerInstance(Locale.US)
    val notices = listOfNotNull(
        "Showing the first ${grouped.format(data.rows.size)} rows".takeIf { data.truncatedRows },
        "Showing the first ${data.columns} columns".takeIf { data.truncatedColumns },
    )

    Column(modifier.fillMaxSize().testTag("phone-xlsx-viewer")) {
        st.error?.let {
            BasicText(it, Modifier.fillMaxWidth().cssBorder(tokens.border.color, sides = CssSides.Bottom).padding(horizontal = 12.dp, vertical = 6.dp).testTag("phone-xlsx-error"),
                style = ppmText(12f, lineHeight = 16f).copy(color = tokens.error.color))
        }
        if (notices.isNotEmpty()) {
            BasicText(notices.joinToString(" · "), Modifier.fillMaxWidth().background(tokens.panel2.color)
                .cssBorder(tokens.border.color, sides = CssSides.Bottom).padding(horizontal = 12.dp, vertical = 6.dp).testTag("phone-xlsx-notice"),
                style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (data.rows.isEmpty()) {
                BasicText("Empty sheet", Modifier.align(Alignment.Center), style = ppmText(13f, lineHeight = 18f).copy(color = tokens.text3.color))
            } else {
                XlsxGrid(data, st.zoom, st.selected, controller::select, controller::deselect, scroll)
            }
        }

        Row(
            Modifier.fillMaxWidth().background(tokens.panel2.color).cssBorder(tokens.border.color, sides = CssSides.Top),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SelectField(
                value = st.zoom.toString(),
                options = XLSX_ZOOMS.map { SelectOption(it.toString(), "${Math.round(it * 100)}%") },
                onValueChange = { picked -> picked.toDoubleOrNull()?.let(controller::setZoom) },
                modifier = Modifier.padding(horizontal = 6.dp).width(84.dp).testTag("phone-xlsx-zoom"),
                height = 32.dp,
                textSize = 12f,
                horizontalPadding = 8.dp,
            )
            Row(
                Modifier.weight(1f).horizontalScroll(rememberScrollState()).testTag("phone-xlsx-sheets"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                data.sheets.forEachIndexed { i, name ->
                    val lit = i == st.litSheet
                    Box(
                        Modifier.heightIn(min = KitSpec.MinTouchTarget)
                            .background(if (lit) tokens.panel.color else tokens.panel2.color)
                            .cssBorder(tokens.border.color, sides = CssSides.End)
                            .ppmClickable(role = Role.Tab, onClickLabel = name.ifEmpty { "Sheet ${i + 1}" }) { controller.pick(i) }
                            .padding(horizontal = 16.dp)
                            .testTag("phone-xlsx-sheet-$i"),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(name.ifEmpty { "Sheet ${i + 1}" }, style = ppmText(12.5f, if (lit) FontWeight.Medium else FontWeight.Normal, lineHeight = 16f)
                            .copy(color = if (lit) tokens.text.color else tokens.text2.color))
                    }
                }
                if (st.loading) PpmIcon(ProductIcon.Loader2, 16.dp, tokens.text2.color, Modifier.padding(horizontal = 12.dp), spinning = true)
            }
        }
    }
}

/**
 * The sheet on paper (`xlsx-preview.tsx`'s grid): sticky column letters and row numbers, only the cells
 * on screen drawn, each with the file's fill, font, alignment and borders, merged areas spanning from
 * their first cell, and unwrapped text running over empty neighbours.
 */
@Composable
private fun XlsxGrid(
    data: XlsxSheet,
    zoom: Double,
    selected: XlsxCell?,
    onPick: (XlsxCell) -> Unit,
    onClose: () -> Unit,
    scroll: XlsxScroll,
) {
    val density = LocalDensity.current
    val geo = remember(data, zoom) { xlsxSheetGeometry(data, zoom) }
    val merges = remember(data) { xlsxMergeIndex(data.merges) }
    BoxWithConstraints(Modifier.fillMaxSize().background(PAPER).clipToBounds()) {
        val viewW = (maxWidth - ROW_NUMBER_WIDTH).value
        val viewH = (maxHeight - HEADER_HEIGHT).value
        // How far the paper reaches past the screen, in pixels: the scroll's extent, held apart from the
        // viewport, which is only ever the screen's size whatever the sheet's (a box the size of a
        // 10,000-row sheet does not fit in Compose's constraints).
        val maxX = maxOf(0f, (geo.totalWidth - viewW) * density.density)
        val maxY = maxOf(0f, (geo.totalHeight - viewH) * density.density)
        SideEffect { scroll.fit(maxX, maxY) }
        val sx = scroll.x / density.density
        val sy = scroll.y / density.density
        val rows = visibleRange(geo.tops, geo.heights, sy, sy + viewH, OVERSCAN_ROWS)
        val cols = visibleRange(geo.lefts, geo.widths, sx, sx + viewW, OVERSCAN_COLUMNS)
        // A merged area that starts above or left of the screen is drawn from its first cell.
        val drawRows = (xlsxMergeAnchorsAbove(data.merges, rows.first) + rows).distinct()
        val firstCol = data.merges.orEmpty().filter { it[1] < cols.first && it[3] >= cols.first }.minOfOrNull { it[1] } ?: cols.first

        Box(
            Modifier.padding(start = ROW_NUMBER_WIDTH, top = HEADER_HEIGHT).fillMaxSize().clipToBounds()
                .scrollable(scroll.vertical, Orientation.Vertical, reverseDirection = true)
                .scrollable(scroll.horizontal, Orientation.Horizontal, reverseDirection = true)
                .testTag("phone-xlsx-grid"),
        ) {
            Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onClose() } }) {
                for (r in drawRows) {
                    if (geo.heights.getOrNull(r) == 0 && !merges.anchors.containsKey(xlsxCellKey(r, firstCol))) continue
                    for (c in firstCol..cols.last) {
                        val k = xlsxCellKey(r, c)
                        if (merges.covers(r, c)) continue
                        val anchor = merges.anchors[k]
                        if (anchor == null && (geo.widths[c] == 0 || geo.heights[r] == 0)) continue
                        key(r, c) {
                            XlsxCellBox(data, r, c, geo, merges, anchor, zoom, selected?.row == r && selected.col == c, sx, sy, viewW, viewH, onPick)
                        }
                    }
                }
                if (selected != null && selected.row < geo.tops.size && selected.col < geo.lefts.size) {
                    XlsxPopover(data, selected, geo, merges, sx, sy, viewW, viewH, onClose)
                }
            }
        }

        // Column letters, held at the top.
        Box(Modifier.padding(start = ROW_NUMBER_WIDTH).fillMaxWidth().height(HEADER_HEIGHT).background(HEADER_FILL).clipToBounds()) {
            for (c in cols) {
                if (geo.widths[c] == 0) continue
                val lit = selected?.col == c
                Box(
                    Modifier.offset((geo.lefts[c] - sx).dp, 0.dp).size(geo.widths[c].dp, HEADER_HEIGHT)
                        .background(if (lit) HEADER_LIT else HEADER_FILL).headerLines(),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(xlsxColumnLetters(c), style = ppmText(11f, kind = FontKind.SYSTEM, lineHeight = 14f).copy(color = HEADER_INK), maxLines = 1)
                }
            }
        }
        // Row numbers, held at the left.
        Box(Modifier.padding(top = HEADER_HEIGHT).width(ROW_NUMBER_WIDTH).fillMaxHeight().background(HEADER_FILL).clipToBounds()) {
            for (r in rows) {
                if (geo.heights[r] == 0) continue
                val lit = selected?.row == r
                Box(
                    Modifier.offset(0.dp, (geo.tops[r] - sy).dp).size(ROW_NUMBER_WIDTH, geo.heights[r].dp)
                        .background(if (lit) HEADER_LIT else HEADER_FILL).headerLines().padding(end = 6.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    BasicText("${r + 1}", style = ppmText(11f, kind = FontKind.SYSTEM, lineHeight = 14f).copy(color = HEADER_INK), maxLines = 1)
                }
            }
        }
        Box(Modifier.size(ROW_NUMBER_WIDTH, HEADER_HEIGHT).background(HEADER_FILL).headerLines())
    }
}

private fun Modifier.headerLines() = drawBehind {
    val w = 1.dp.toPx()
    drawLine(HEADER_LINE, Offset(size.width - w / 2, 0f), Offset(size.width - w / 2, size.height), w)
    drawLine(HEADER_LINE, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), w)
}

private fun horizontalAlign(align: String?): Alignment.Horizontal = when (align) {
    "center" -> Alignment.CenterHorizontally
    "right" -> Alignment.End
    else -> Alignment.Start
}

private fun verticalAlign(valign: String?): Alignment.Vertical = when (valign) {
    "top" -> Alignment.Top
    "center" -> Alignment.CenterVertically
    else -> Alignment.Bottom
}

/** One cell (or merged area) at its place on the paper. */
@Composable
private fun XlsxCellBox(
    data: XlsxSheet,
    r: Int,
    c: Int,
    geo: XlsxGeometry,
    merges: XlsxMergeIndex,
    anchor: Pair<Int, Int>?,
    zoom: Double,
    picked: Boolean,
    sx: Float,
    sy: Float,
    viewW: Float,
    viewH: Float,
    onPick: (XlsxCell) -> Unit,
) {
    val density = LocalDensity.current
    val ref = "${xlsxColumnLetters(c)}${r + 1}"
    val width = if (anchor != null) (c..minOf(anchor.second, geo.widths.size - 1)).sumOf { geo.widths[it] } else geo.widths[c]
    val height = if (anchor != null) (r..minOf(anchor.first, geo.heights.size - 1)).sumOf { geo.heights[it] } else geo.heights[r]
    val style = xlsxCellStyle(data, r, c)
    val text = xlsxCellText(data, r, c)
    val spill = if (anchor == null && text.isNotEmpty()) xlsxSpillColumns(data, r, c, merges, geo.widths) else 0
    val textWidth = width + (c + 1..c + spill).sumOf { geo.widths[it] }
    val fill = parseXlsxColor(style.fill)?.let { Color(it) }
    val gridlines = data.gridlines != false && fill == null
    val borders = xlsxOwnBorders(data, r, c)
    val sides = remember(borders) { listOf(parseXlsxBorder(borders.top), parseXlsxBorder(borders.right), parseXlsxBorder(borders.bottom), parseXlsxBorder(borders.left)) }
    val fontDp = xlsxFontPx(style, data.baseFontSize, zoom).toFloat()
    val textStyle = with(density) {
        val size = fontDp.dp.toSp()
        ppmText(13f, if (style.bold) FontWeight.Bold else FontWeight.Normal, kind = FontKind.SYSTEM, italic = style.italic).copy(
            fontSize = size,
            lineHeight = (fontDp * 1.25f).dp.toSp(),
            color = parseXlsxColor(style.color)?.let { Color(it) } ?: INK,
            textDecoration = TextDecoration.combine(
                listOfNotNull(TextDecoration.Underline.takeIf { style.underline }, TextDecoration.LineThrough.takeIf { style.strike }),
            ),
            textAlign = when (style.align) {
                "center" -> TextAlign.Center
                "right" -> TextAlign.End
                "justify" -> TextAlign.Justify
                else -> TextAlign.Start
            },
        )
    }
    val pad = maxOf(2, Math.round(3 * zoom).toInt())
    val indent = style.indent * Math.round(9 * zoom).toInt()
    val start = pad + if (style.align != "right") indent else 0
    val end = pad + if (style.align == "right") indent else 0
    // Only the part of the cell on screen (and a margin) is laid out: a merged area thousands of rows
    // long is more than Compose can size. Its text keeps its place in the whole area.
    val (boxLeft, boxWidth) = xlsxOnScreen(geo.lefts[c], width, sx, sx + viewW)
    val (boxTop, boxHeight) = xlsxOnScreen(geo.tops[r], height, sy, sy + viewH)
    val hBias = when (horizontalAlign(style.align)) { Alignment.CenterHorizontally -> 0f; Alignment.End -> 1f; else -> -1f }
    val vBias = when (verticalAlign(style.valign)) { Alignment.Top -> -1f; Alignment.CenterVertically -> 0f; else -> 1f }
    val (textLeft, textSpan) = xlsxTextWindow(geo.lefts[c], textWidth, hBias, viewW + 2 * XLSX_CELL_MARGIN)
    val (textTop, textHeight) = xlsxTextWindow(geo.tops[r], height, vBias, viewH + 2 * XLSX_CELL_MARGIN)
    Box(
        Modifier.offset((boxLeft - sx).dp, (boxTop - sy).dp).wrapContentSize(Alignment.TopStart, unbounded = true).size(boxWidth.dp, boxHeight.dp)
            .zIndex(if (anchor != null) 2f else if (spill > 0) 1f else 0f)
            .then(if (fill != null) Modifier.background(fill) else Modifier)
            .drawBehind {
                if (gridlines) {
                    val w = 1.dp.toPx()
                    drawLine(GRIDLINE, Offset(size.width - w / 2, 0f), Offset(size.width - w / 2, size.height), w)
                    drawLine(GRIDLINE, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), w)
                }
            }
            .then(if (spill == 0) Modifier.clipToBounds() else Modifier)
            .drawWithContent {
                drawContent()
                drawXlsxBorders(sides)
                if (picked) {
                    val w = 2.dp.toPx()
                    drawRect(PICKED, Offset(w / 2, w / 2), Size(size.width - w, size.height - w), style = Stroke(w))
                }
            }
            .ppmClickable(pressedColor = Color.Transparent, onClickLabel = ref) { onPick(XlsxCell(r, c)) }
            .testTag("phone-xlsx-cell-$ref"),
    ) {
        if (text.isNotEmpty()) {
            Box(
                Modifier.offset((textLeft - boxLeft).dp, (textTop - boxTop).dp).wrapContentSize(Alignment.TopStart, unbounded = true)
                    .size(textSpan.dp, textHeight.dp).clipToBounds().padding(start = start.dp, end = end.dp),
                contentAlignment = BiasAlignment(hBias, vBias),
            ) {
                BasicText(
                    text,
                    if (style.wrap || style.align == "justify") Modifier.fillMaxWidth() else Modifier.wrapContentWidth(unbounded = true),
                    style = textStyle,
                    softWrap = style.wrap,
                    maxLines = if (style.wrap) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Clip,
                )
            }
        }
    }
}

/** The file's borders, drawn inside the cell's edges: solid, dotted, dashed or double, 1 to 3 px. */
private fun DrawScope.drawXlsxBorders(sides: List<XlsxBorderSide?>) {
    sides.forEachIndexed { i, side ->
        side ?: return@forEachIndexed
        val color = Color(side.color)
        val w = side.width.dp.toPx()
        val effect = when (side.style) {
            "dotted" -> PathEffect.dashPathEffect(floatArrayOf(w, w))
            "dashed" -> PathEffect.dashPathEffect(floatArrayOf(w * 3, w * 2))
            else -> null
        }
        fun line(inset: Float, stroke: Float) {
            when (i) {
                0 -> drawLine(color, Offset(0f, inset), Offset(size.width, inset), stroke, pathEffect = effect)
                1 -> drawLine(color, Offset(size.width - inset, 0f), Offset(size.width - inset, size.height), stroke, pathEffect = effect)
                2 -> drawLine(color, Offset(0f, size.height - inset), Offset(size.width, size.height - inset), stroke, pathEffect = effect)
                else -> drawLine(color, Offset(inset, 0f), Offset(inset, size.height), stroke, pathEffect = effect)
            }
        }
        if (side.style == "double") {
            val one = 1.dp.toPx()
            line(one / 2, one)
            line(w - one / 2, one)
        } else {
            line(w / 2, w)
        }
    }
}

/**
 * The picked cell's full value (`xlsx-preview.tsx`'s popover): its address, Close, the shown text
 * (selectable), and the stored value when the format shows something else. Under the cell, or above it
 * when the cell sits low on screen.
 */
@Composable
private fun XlsxPopover(
    data: XlsxSheet,
    cell: XlsxCell,
    geo: XlsxGeometry,
    merges: XlsxMergeIndex,
    sx: Float,
    sy: Float,
    viewW: Float,
    viewH: Float,
    onClose: () -> Unit,
) {
    val density = LocalDensity.current
    val (r, c) = cell
    val anchor = merges.anchors[xlsxCellKey(r, c)]
    val height = if (anchor != null) (r..minOf(anchor.first, geo.heights.size - 1)).sumOf { geo.heights[it] } else geo.heights[r]
    var popHeight by remember { mutableStateOf(96) }
    val place = xlsxPopoverPlacement(geo.lefts[c], geo.tops[r], height, sx.toInt(), viewW.toInt(), POPOVER_WIDTH)
    val fitsBelow = place.top + popHeight <= sy + viewH || geo.tops[r] - 4 - popHeight < sy
    val top = if (fitsBelow) place.top else geo.tops[r] - 4 - popHeight
    val shown = xlsxCellText(data, r, c)
    val raw = data.rows.getOrNull(r)?.getOrNull(c)
    val shape = RoundedCornerShape(8.dp)
    val mono = ppmText(11.5f, kind = FontKind.MONO, lineHeight = 15f)
    Column(
        Modifier.offset((place.left - sx).dp, (top - sy).dp).width(place.width.dp).zIndex(10f)
            .onSizeChanged { popHeight = Math.round(it.height / density.density) }
            .shadow(6.dp, shape).clip(shape).background(PAPER).border(1.dp, POPOVER_LINE, shape)
            // A tap inside it is not a tap on the paper.
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 10.dp)
            .testTag("phone-xlsx-cell-popover"),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText("${xlsxColumnLetters(c)}${r + 1}", Modifier.weight(1f).testTag("phone-xlsx-cell-ref"), style = mono.copy(color = MUTED_INK))
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(6.dp))
                    .ppmClickable(onClickLabel = "Close") { onClose() }
                    .semantics { contentDescription = "Close" }
                    .testTag("phone-xlsx-cell-close"),
                contentAlignment = Alignment.Center,
            ) { PpmIcon(ProductIcon.X, 14.dp, MUTED_INK) }
        }
        Box(Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()).padding(end = 6.dp)) {
            if (shown.isEmpty()) {
                BasicText("Empty cell", style = ppmText(13f, kind = FontKind.SYSTEM, lineHeight = 18f, italic = true).copy(color = MUTED_INK))
            } else {
                SelectionContainer {
                    BasicText(shown, Modifier.testTag("phone-xlsx-cell-value"), style = ppmText(13f, kind = FontKind.SYSTEM, lineHeight = 18f).copy(color = INK))
                }
            }
        }
        if (raw != null && raw != shown) {
            Row(Modifier.padding(top = 6.dp, end = 6.dp).testTag("phone-xlsx-cell-raw"), verticalAlignment = Alignment.Top) {
                BasicText("Value ", style = ppmText(11.5f, kind = FontKind.SYSTEM, lineHeight = 15f).copy(color = MUTED_INK))
                SelectionContainer { BasicText(raw, style = mono.copy(color = INK)) }
            }
        }
    }
}

@Composable
private fun XlsxMessage(title: String?, detail: String, modifier: Modifier, loading: Boolean = false) {
    val tokens = LocalPpmTokens.current
    Box(modifier.fillMaxSize().padding(24.dp).testTag("phone-xlsx-message"), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PpmIcon(if (loading) ProductIcon.Loader2 else ProductIcon.FileWarning, if (loading) 20.dp else 40.dp,
                (if (loading) tokens.text2 else tokens.text3).color, Modifier.size(if (loading) 20.dp else 40.dp), spinning = loading)
            title?.let { BasicText(it, style = ppmText(14f, lineHeight = 19f).copy(color = tokens.text2.color, textAlign = TextAlign.Center)) }
            if (detail.isNotEmpty()) BasicText(detail, style = ppmText(12.5f, lineHeight = 17f).copy(color = tokens.text3.color, textAlign = TextAlign.Center))
        }
    }
}

/**
 * Where the grid is scrolled to, in pixels, and how far it can go. The grid draws only the cells on
 * screen at their place minus this, so nothing is ever laid out at the sheet's full size.
 */
@Stable
internal class XlsxScroll {
    var x by mutableFloatStateOf(0f)
        private set
    var y by mutableFloatStateOf(0f)
        private set
    private var maxX = 0f
    private var maxY = 0f

    val horizontal = ScrollableState { delta ->
        val before = x
        x = (x + delta).coerceIn(0f, maxX)
        x - before
    }

    val vertical = ScrollableState { delta ->
        val before = y
        y = (y + delta).coerceIn(0f, maxY)
        y - before
    }

    /** The extent for the sheet at its zoom; a smaller one pulls the offset back inside it. */
    fun fit(maxX: Float, maxY: Float) {
        this.maxX = maxX
        this.maxY = maxY
        if (x > maxX) x = maxX
        if (y > maxY) y = maxY
    }

    fun reset() {
        x = 0f
        y = 0f
    }
}
