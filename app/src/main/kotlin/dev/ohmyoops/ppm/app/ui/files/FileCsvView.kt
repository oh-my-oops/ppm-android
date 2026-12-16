package dev.ohmyoops.ppm.app.ui.files

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.WebCursor
import dev.ohmyoops.ppm.design.chromeScrollbar
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.cssScrollbar
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.files.CsvColumns
import dev.ohmyoops.ppm.state.files.CsvDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * CSV table before editing: native virtual rows, sticky sortable headers and resizable columns, each
 * column sized to its content and number columns right-aligned (`csv-preview-model.ts`).
 */
@Composable
internal fun FileCsvView(content: String, wrap: Boolean) {
    var document by remember(content) { mutableStateOf<CsvDocument?>(null) }
    LaunchedEffect(content) { document = withContext(Dispatchers.Default) { CsvDocument.parse(content) } }
    val csv = document
    if (csv == null) { FileNoteView(FileNote.Spinner); return }
    if (csv.headers.isEmpty()) { FileMessage("Empty CSV file"); return }
    val colors = LocalPpmTokens.current
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current.density
    val measureStyle = ppmText(12f)
    // A text's width as the web's canvas measures it (12 px sans, x1.12), never below the per-character guess.
    val widths = remember(csv) {
        val start = CsvColumns.widths(csv.headers, csv.rows) { text ->
            val measured = if (text.isEmpty()) 0.0 else measurer.measure(text, measureStyle, softWrap = false, maxLines = 1).size.width / density * 1.12
            maxOf(measured, CsvColumns.estimateTextWidth(text))
        }
        mutableStateListOf<Float>().also { w -> start.forEach { w.add(it.toFloat()) } }
    }
    val numeric = remember(csv) { CsvColumns.numeric(csv.headers.size, csv.rows) }
    var sorting by remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    var ordered by remember(csv) { mutableStateOf(csv.rows.indices.toList()) }
    LaunchedEffect(csv, sorting) { ordered = withContext(Dispatchers.Default) { csv.sortedRows(sorting?.first, sorting?.second == true) } }
    val horizontal = rememberScrollState()
    val vertical = rememberLazyListState()
    val style = ppmText(12f, lineHeight = 16f).copy(color = colors.text.color)
    val numberStyle = style.copy(textAlign = TextAlign.End, fontFeatureSettings = "tnum")
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val tableWidth = maxOf(maxWidth, widths.sum().dp)
        Box(Modifier.fillMaxSize().cssScrollbar(vertical).chromeScrollbar(horizontal, vertical = false, color = colors.border.color)) {
            Column(Modifier.horizontalScroll(horizontal).width(tableWidth).fillMaxHeight()) {
                Row(Modifier.fillMaxWidth().background(colors.bgSolid.color).background(colors.panel.opacity(0.4).color).cssBorder(colors.border.color, sides = CssSides.Bottom)) {
                    csv.headers.forEachIndexed { column, title ->
                        val handle = remember(column) { CsvResizeLocation() }
                        Box(Modifier.width(widths[column].dp).height(28.dp)
                            .then(if (column == csv.headers.lastIndex) Modifier else Modifier.cssBorder(colors.border.color, sides = CssSides.End))
                            .ppmClickable(onClickLabel = "Sort by ${title.ifEmpty { "Column ${column + 1}" }}",
                                hoverColor = colors.panel.color, onClick = {
                                    sorting = when (sorting) {
                                        column to false -> column to true
                                        column to true -> null
                                        else -> column to false
                                    }
                                })) {
                            // A number column's title sits right, over its numbers, with the sort arrow before it.
                            val arrow: @Composable () -> Unit = {
                                if (sorting?.first == column) PpmIcon(if (sorting?.second == true) ProductIcon.ArrowDown else ProductIcon.ArrowUp, 12.dp, colors.text2.color)
                            }
                            Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (numeric[column]) arrow()
                                BasicText(title.ifEmpty { "Column ${column + 1}" }, Modifier.weight(1f),
                                    style = (if (numeric[column]) numberStyle else style).copy(fontWeight = FontWeight.SemiBold),
                                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                                if (!numeric[column]) arrow()
                            }
                            Box(Modifier.align(Alignment.CenterEnd).width(4.dp).fillMaxHeight()
                                .onGloballyPositioned { handle.coordinates = it }
                                .semantics { contentDescription = "Resize column ${column + 1}" }
                                .pointerHoverIcon(WebCursor.ResizeHorizontal)
                                .pointerInput(column, density) {
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        down.consume()
                                        val start = handle.coordinates?.localToRoot(down.position)?.x ?: return@awaitEachGesture
                                        val initialWidth = widths[column]
                                        do {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            val pointer = handle.coordinates?.localToRoot(change.position)?.x ?: break
                                            widths[column] = (initialWidth + (pointer - start) / density).coerceAtLeast(CsvColumns.MIN_RESIZE_WIDTH.toFloat())
                                            change.consume()
                                        } while (change.pressed)
                                    }
                                })
                        }
                    }
                }
                SelectionContainer {
                    LazyColumn(Modifier.fillMaxSize(), state = vertical) {
                        items(ordered.size, key = { ordered[it] }, contentType = { "csv-row" }) { position ->
                            Row(Modifier.height(IntrinsicSize.Min)) {
                                csv.rows[ordered[position]].forEachIndexed { column, value ->
                                    BasicText(value.ifEmpty { "\u00a0" }, Modifier.width(widths[column].dp).fillMaxHeight()
                                        .cssBorder(colors.border.color.copy(alpha = 0.5f), sides = CssSides.Bottom)
                                        .then(if (column == widths.lastIndex) Modifier else Modifier.cssBorder(colors.border.color.copy(alpha = 0.3f), sides = CssSides.End))
                                        .testTag(CSV_CELL_TAG + column)
                                        .padding(horizontal = 8.dp, vertical = 4.dp), style = if (numeric.getOrNull(column) == true) numberStyle else style,
                                        softWrap = wrap, maxLines = if (wrap) Int.MAX_VALUE else 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A body cell's tag, followed by its column index. */
internal const val CSV_CELL_TAG = "csv-cell-"

private class CsvResizeLocation { var coordinates: LayoutCoordinates? = null }
