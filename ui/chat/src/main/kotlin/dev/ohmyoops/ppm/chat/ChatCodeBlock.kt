package dev.ohmyoops.ppm.chat

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import dev.ohmyoops.ppm.design.ChromeFace
import dev.ohmyoops.ppm.design.ChromeStrut
import dev.ohmyoops.ppm.design.ChromeText
import dev.ohmyoops.ppm.design.ChromeTextLayout
import dev.ohmyoops.ppm.design.CssColumn
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTheme
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.LucideIcon
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.SyntaxHighlighter
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.lucideOutline
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.rememberChromeWrap
import dev.ohmyoops.ppm.design.rememberCssExact
import dev.ohmyoops.ppm.design.vector
import dev.ohmyoops.ppm.state.ToolRowRules
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Markdown drawn by [MarkdownContent]: its fenced blocks get the chat's header bar (the web's `codeActions`). */
internal val LocalChatCodeBlocks = staticCompositionLocalOf { false }

/**
 * What a chat's host tells its code blocks: the tab's id, which the reader's fold and wrap choices
 * are kept under, and whether a file a block names may be opened (not in the Assistant's chat).
 */
class CodeBlockHost(val chatId: String, val files: Boolean)

val LocalCodeBlockHost = staticCompositionLocalOf<CodeBlockHost?> { null }

/**
 * Moves the list the blocks are in so many px on through its content; null where there is none to
 * move. A block whose lines are wrapped or unwrapped moves it by what it gained above the line read.
 */
val LocalMoveReading = staticCompositionLocalOf<((Int) -> Unit)?> { null }

/**
 * For markdown held in a box that scrolls on its own: a bar there sticks to the box, so what Wrap
 * does above it is no business of the list the box is in. Every such box wraps its markdown in this.
 */
@Composable
internal fun InOwnScrollBox(content: @Composable () -> Unit) = CompositionLocalProvider(LocalMoveReading provides null, content = content)

/** What a press on Wrap finds the line under the bar from, as the block was last laid out. */
private class CodeProbe {
    var layout: ChromeTextLayout? = null
    var text: LayoutCoordinates? = null
    var block: LayoutCoordinates? = null

    /** How far the list is to move once the block is composed the other way. */
    var pending: Int? = null
    val onLayout: (ChromeTextLayout) -> Unit = { layout = it }
    val placed = Modifier.onPlaced { text = it }
}

/**
 * How far the line [y] px down the text laid out as [layout] moves when it is broken as [wrapped]
 * breaks it, or at its line ends alone where that is null. Past the last row, how far the end moves.
 */
private fun lineShift(layout: ChromeTextLayout, wrapped: TextLayoutResult?, y: Float): Int {
    val result = layout.result
    val starts = lineStarts(result.layoutInput.text.text)
    val rows = if (y >= layout.height) {
        (wrapped?.lineCount ?: starts.size) - result.lineCount
    } else {
        val row = layout.lineAt(y)
        val found = starts.binarySearch(result.getLineStart(row))
        val line = if (found >= 0) found else -found - 2
        (wrapped?.getLineForOffset(starts[line]) ?: line) - row
    }
    return (rows * layout.exactHeight / result.lineCount).roundToInt()
}

private data class CodeBlockChoice(val expanded: Boolean = false, val wrap: Boolean = false)

/**
 * What the reader chose for a block, kept outside it: the message is drawn again under another id
 * when its turn ends, which composes its blocks anew.
 */
private object CodeBlockChoices {
    private const val MAX = 100
    private val kept = LinkedHashMap<String, CodeBlockChoice>()

    fun get(key: String) = kept[key] ?: CodeBlockChoice()

    fun put(key: String, choice: CodeBlockChoice) {
        kept.remove(key)
        if (!choice.expanded && !choice.wrap) return
        kept[key] = choice
        if (kept.size > MAX) kept.remove(kept.keys.first())
    }
}

/** Lines shown before a long block folds. */
private const val CAP_PHONE = 14
private const val CAP_WIDE = 20

private const val TEXT_SIZE = 13f
private const val LINE_HEIGHT = 20f
private val STRUT = ChromeStrut(ChromeFace.Mono, TEXT_SIZE, LINE_HEIGHT)
private val PAD_V = 7.dp
private val BAR_HEIGHT = 45.dp
private val PAD_H = 12.dp

/** A diff's sign stands in this gutter, left of its text. */
private val GUTTER = 28.dp

/** Wider than any line: a diff's row colour is cut by what scrolls or holds it. */
private const val FAR = 100_000f

/** Where each line of [text] starts. */
private fun lineStarts(text: String): IntArray {
    val starts = ArrayList<Int>()
    starts += 0
    text.forEachIndexed { index, c -> if (c == '\n') starts += index + 1 }
    return starts.toIntArray()
}

/** The lines from [from] up to [to] of this text, whose lines start at [starts]. */
private fun AnnotatedString.lines(starts: IntArray, from: Int, to: Int): AnnotatedString =
    if (from == 0 && to == starts.size) this else subSequence(starts[from], if (to < starts.size) starts[to] - 1 else length)

private class CodeColors(val text: AnnotatedString, val foreground: Color)

/** [code] as Shiki colours it in [language], with the faint colours made readable; null while it cannot be. */
@Composable
private fun rememberCodeColors(code: String, language: String?, enabled: Boolean): CodeColors? {
    val theme = LocalPpmTheme.current.shikiTheme
    val highlighter = SyntaxHighlighter.get(LocalContext.current)
    val highlighted by produceState(if (enabled) highlighter.cached(code, language, theme) else null, code, language, theme, enabled) {
        value = if (enabled) highlighter.cached(code, language, theme) else null
        if (enabled && value == null) value = highlighter.highlight(code, language, theme)
    }
    return remember(highlighted, theme) {
        highlighted?.takeIf { it.text.length == code.length }?.let { result ->
            val readable = readableColors(theme)
            val spans = result.text.spanStyles.map { range ->
                val to = readable[range.item.color]
                if (to == null) range else AnnotatedString.Range(range.item.copy(color = to), range.start, range.end)
            }
            CodeColors(AnnotatedString(result.text.text, spans), readable[result.foreground] ?: result.foreground)
        }
    }
}

/**
 * A chat's code block ("B · Header", ppm/286; code-block.tsx): a bar that names the file or language
 * and holds every action, the code on the card under it, folded when long. [streaming] while this
 * block is still being written, [replying] while its message is.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatCodeBlock(
    code: String,
    info: String?,
    modifier: Modifier,
    highlight: Boolean,
    streaming: Boolean,
    replying: Boolean,
) {
    val tokens = LocalPpmTokens.current
    val inks = remember(tokens) { CodeBlockInks(tokens) }
    val mobile = LocalPpmMobile.current
    val (lang, file) = remember(info, code) { fenceInfo(info, code) }
    val diff = isDiffLang(lang)
    val rows = remember(code, diff) { if (diff) diffRows(code) else null }
    val starts = remember(code) { lineStarts(code) }
    val cap = if (mobile) CAP_PHONE else CAP_WIDE
    val long = starts.size > cap

    val host = LocalCodeBlockHost.current
    val key = "${host?.chatId.orEmpty()}\u0000${info.orEmpty()}\u0000$code"
    var choice by remember(host?.chatId, info) { mutableStateOf(CodeBlockChoices.get(key)) }
    // The key holds the block's text: written while it streams, every delta would leave an entry
    // behind and push other blocks' choices out.
    LaunchedEffect(key, choice, streaming) { if (!streaming) CodeBlockChoices.put(key, choice) }

    val folded = long && !choice.expanded
    // A folded block being written follows its last line.
    val from = if (folded && streaming) starts.size - cap else 0
    val to = if (folded) from + cap else starts.size

    val actions = LocalShellCodeActions.current
    val canSend = actions != null && isMainShellBlock(lang, code)
    val canRun = actions != null && !replying && isShellCodeBlock(lang, code)
    val blockRun = remember { CodeBlockRun() }
    // Cancelled when the block leaves composition, which stops a run still going.
    val scope = rememberCoroutineScope()
    val command = { normalizeCodeBlockCommand(code) }
    val run = { actions?.let { blockRun.run(scope, command(), it.run) } ?: Unit }
    val runInTerminal = { command().takeIf { it.isNotEmpty() }?.let { actions?.runInTerminal?.invoke(it + "\r") } ?: Unit }
    val send = { command().takeIf { it.isNotEmpty() }?.let { actions?.runInTerminal?.invoke(it) } ?: Unit }
    val (copied, copy) = rememberCopy(code)

    val scroll = rememberScrollState()
    val overflows by remember { derivedStateOf { scroll.maxValue > 0 && scroll.maxValue != Int.MAX_VALUE } }
    val canWrap = choice.wrap || overflows
    val move = LocalMoveReading.current
    val probe = remember { CodeProbe() }
    val chromeWrap = rememberChromeWrap()
    val density = LocalDensity.current

    // "···" holds the rest on a phone that has a sheet to hold it; else every button is on the bar.
    val sheetHost = LocalTurnChanges.current?.takeIf { mobile }
    val many = canRun || canSend
    val compact = sheetHost != null && many
    var sheet by remember { mutableStateOf(false) }

    val top = remember { BringIntoViewRequester() }
    val toggleExpanded = {
        if (choice.expanded) {
            // Its top first, when it has scrolled away: folded under the reader's feet, the list would jump.
            scope.launch {
                top.bringIntoView(Rect(0f, 0f, 1f, 1f))
                choice = choice.copy(expanded = false)
            }
        } else {
            choice = choice.copy(expanded = true)
        }
        Unit
    }

    // How much of an opened block has scrolled out above: its bar is drawn that far down, so it
    // stays in view. Read while drawing only, so a scroll composes nothing again.
    var above by remember { mutableFloatStateOf(0f) }
    val barHeight = with(LocalDensity.current) { BAR_HEIGHT.toPx() }
    // The bar rests under the block's border: stuck, it covers it, or a row of code shows over the bar.
    val border = with(LocalDensity.current) { 1.dp.roundToPx() }
    val stick = if (long && choice.expanded) {
        Modifier.onGloballyPositioned { block ->
            probe.block = block
            val hidden = block.boundsInRoot().top - block.positionInRoot().y - border
            above = hidden.coerceIn(0f, (block.size.height - barHeight - 2 * border).coerceAtLeast(0f))
        }
    } else {
        Modifier
    }

    // With the bar stuck, the rows gained or lost above it would slide another line under it.
    fun shiftOnWrap(wrap: Boolean): Int? {
        if (move == null || !long || !choice.expanded || above <= 0f) return null
        val layout = probe.layout ?: return null
        val text = probe.text?.takeIf { it.isAttached } ?: return null
        val block = probe.block?.takeIf { it.isAttached } ?: return null
        val wrapped = if (wrap) {
            val pad = with(density) { (if (rows == null) PAD_H else GUTTER).roundToPx() + PAD_H.roundToPx() }
            chromeWrap(layout, (scroll.viewportSize - pad).coerceAtLeast(0))
        } else {
            null
        }
        return lineShift(layout, wrapped, block.positionInRoot().y + above + barHeight - text.positionInRoot().y)
    }
    val toggleWrap = {
        val wrap = !choice.wrap
        // A second press before the first is drawn puts the block back: nothing to move.
        probe.pending = if (probe.pending != null) null else shiftOnWrap(wrap)
        choice = choice.copy(wrap = wrap)
    }
    // Before the list measures the block the other way, so that no frame shows another line.
    SideEffect {
        probe.pending?.let {
            probe.pending = null
            move?.invoke(it)
        }
    }

    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier
            .fillMaxWidth()
            .bringIntoViewRequester(top)
            .then(stick)
            .testTag("chat-code-block")
            .clip(shape)
            .background(inks.card.color)
            .cssBorder(tokens.border.color, shape),
    ) {
        DisableSelection {
            Row(
                Modifier
                    // Over the code it slides across, to the eye and to a finger.
                    .zIndex(1f)
                    .graphicsLayer { translationY = if (long && choice.expanded) above else 0f }
                    .fillMaxWidth()
                    .background(inks.bar.color)
                    .drawBehind {
                        val line = 1.dp.toPx()
                        drawRect(tokens.borderSoft.color, Offset(0f, size.height - line), Size(size.width, line))
                    }
                    .padding(start = PAD_H),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val icon = when {
                    diff -> LucideIcon.FileDiff.vector
                    many -> ProductIcon.Terminal.vector
                    lang.isNotEmpty() -> ProductIcon.FileCode.vector
                    else -> ProductIcon.TextSelect.vector
                }
                PpmIcon(icon, 15.dp, tokens.text2.color)
                Row(
                    Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BlockName(file, lang, host?.files != false, Modifier.weight(1f, fill = false))
                    if (streaming) LiveDot()
                    if (rows != null) DiffCounts(rows, inks)
                }
                Row(Modifier.height(BAR_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
                    if (canRun) RunButton(run)
                    if (canRun && !compact) BarButton(ProductIcon.SquareTerminal.vector, "Run in terminal", onClick = runInTerminal)
                    if (canSend && !compact) BarButton(SEND_ICON, "Send to terminal", onClick = send)
                    if (canWrap && !compact) BarButton(ProductIcon.WrapText.vector, "Wrap long lines", pressed = choice.wrap, onClick = toggleWrap)
                    BarButton((if (copied) ProductIcon.Check else ProductIcon.Copy).vector, "Copy", onClick = copy)
                    if (compact) BarButton(ProductIcon.MoreHorizontal.vector, "More actions") { sheet = true }
                }
            }
        }

        Box(
            Modifier
                .fillMaxWidth()
                .drawWithContent {
                    drawContent()
                    val fade = inks.card.color
                    if (!choice.wrap && scroll.maxValue != Int.MAX_VALUE && scroll.maxValue - scroll.value > 2) {
                        val width = 32.dp.toPx()
                        drawRect(
                            Brush.horizontalGradient(listOf(fade.copy(alpha = 0f), fade), startX = size.width - width, endX = size.width),
                            Offset(size.width - width, 0f),
                            Size(width, size.height),
                        )
                    }
                    if (folded) {
                        val height = 40.dp.toPx()
                        drawRect(
                            Brush.verticalGradient(listOf(fade.copy(alpha = 0f), fade), startY = size.height - height, endY = size.height),
                            Offset(0f, size.height - height),
                            Size(size.width, height),
                        )
                    }
                }
                // Wrapped, the lines a fold keeps stand taller than that many: it is cut at their height.
                .then(
                    if (folded && choice.wrap) {
                        Modifier.foldHeight(with(LocalDensity.current) { (LINE_HEIGHT * cap).sp.toDp() } + PAD_V * 2, fromEnd = streaming)
                    } else {
                        Modifier
                    },
                )
                .then(if (choice.wrap) Modifier else Modifier.horizontalScroll(scroll)),
        ) {
            if (rows == null) {
                PlainCode(code, lang, starts, from, to, highlight && !streaming, choice.wrap, probe)
            } else {
                DiffCode(rows, file, from, to, highlight && !streaming, choice.wrap, inks, probe)
            }
        }

        if (long) {
            FoldButton(
                label = when {
                    choice.expanded -> "Show less"
                    choice.wrap -> "Show all"
                    else -> "Show ${ToolRowRules.moreLinesLabel(starts.size - cap)}"
                },
                expanded = choice.expanded,
                // Hidden while the block is written, its place kept: finishing changes nothing.
                hidden = streaming,
                onClick = toggleExpanded,
            )
        }

        CodeBlockRunOutput(blockRun.state, blockRun::stop, blockRun::close, embedded = true)
    }

    if (sheet && sheetHost != null) {
        val close = { sheet = false }
        sheetHost.sheet(close) { _ ->
            fun act(action: () -> Unit): () -> Unit = {
                close()
                action()
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp).padding(bottom = 8.dp)) {
                SheetItem(ProductIcon.Copy.vector, "Copy", act(copy))
                if (canRun) SheetItem(ProductIcon.Play.vector, "Run (output below)", act(run))
                if (canRun) SheetItem(ProductIcon.SquareTerminal.vector, "Run in terminal", act(runInTerminal))
                if (canSend) SheetItem(SEND_ICON, "Send to terminal", act(send))
                if (canWrap) SheetItem(ProductIcon.WrapText.vector, if (choice.wrap) "Do not wrap lines" else "Wrap long lines", act(toggleWrap))
            }
        }
    }
}

/** At most [max] tall, showing the start of what it holds, or its end when [fromEnd]. */
private fun Modifier.foldHeight(max: Dp, fromEnd: Boolean) = clipToBounds().layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = androidx.compose.ui.unit.Constraints.Infinity))
    val height = minOf(placeable.height, max.roundToPx())
    layout(placeable.width, height) { placeable.place(0, if (fromEnd) height - placeable.height else 0) }
}

@Composable
private fun codeStyle(color: Color) =
    ppmText(TEXT_SIZE, kind = FontKind.MONO, lineHeight = LINE_HEIGHT).copy(color = color, fontFeatureSettings = "liga 0, calt 0")

@Composable
private fun PlainCode(code: String, lang: String, starts: IntArray, from: Int, to: Int, highlight: Boolean, wrap: Boolean, probe: CodeProbe) {
    val tokens = LocalPpmTokens.current
    val colors = rememberCodeColors(code, lang.ifEmpty { null }, highlight)
    val full = remember(code, colors) { colors?.text ?: AnnotatedString(code) }
    val shown = remember(full, from, to) { full.lines(starts, from, to) }
    CssColumn(Modifier.padding(horizontal = PAD_H), top = PAD_V, bottom = PAD_V, exact = rememberCssExact()) {
        ChromeText(shown, codeStyle(colors?.foreground ?: tokens.text.color), STRUT, probe.placed, softWrap = wrap, onLayout = probe.onLayout)
    }
}

/**
 * A diff as one text: its rows' colours and signs are painted behind it from where its lines lie,
 * so a long diff is one layout and a selection copies the code without its signs.
 */
@Composable
private fun DiffCode(
    rows: List<DiffRow>,
    file: String?,
    from: Int,
    to: Int,
    highlight: Boolean,
    wrap: Boolean,
    inks: CodeBlockInks,
    probe: CodeProbe,
) {
    val tokens = LocalPpmTokens.current
    val language = if (highlight) file?.let(::reviewLanguage) else null
    // Each side of the diff is coloured as the file it is.
    val before = remember(rows) { rows.filter { it.kind == DiffKind.SAME || it.kind == DiffKind.DEL }.joinToString("\n") { it.text } }
    val after = remember(rows) { rows.filter { it.kind == DiffKind.SAME || it.kind == DiffKind.ADD }.joinToString("\n") { it.text } }
    val old = rememberCodeColors(before, language, language != null)
    val new = rememberCodeColors(after, language, language != null)
    val meta = tokens.text2.color
    val lines = remember(rows, old, new, meta) {
        fun split(side: CodeColors?): List<AnnotatedString>? = side?.let {
            val starts = lineStarts(it.text.text)
            starts.indices.map { line -> it.text.lines(starts, line, line + 1) }
        }
        val oldLines = split(old)
        val newLines = split(new)
        var o = 0
        var n = 0
        rows.map { row ->
            when (row.kind) {
                DiffKind.META -> buildAnnotatedString { withStyle(SpanStyle(color = meta)) { append(row.text) } }
                DiffKind.DEL -> oldLines?.getOrNull(o++)
                DiffKind.ADD -> newLines?.getOrNull(n++)
                DiffKind.SAME -> {
                    o++
                    newLines?.getOrNull(n++)
                }
            } ?: AnnotatedString(row.text)
        }
    }
    val starts = remember(lines, from, to) { IntArray(to - from) }
    val shown = remember(lines, from, to) {
        buildAnnotatedString {
            for (i in from until to) {
                if (i > from) append('\n')
                starts[i - from] = length
                append(lines[i])
            }
        }
    }
    val style = codeStyle(old?.foreground ?: new?.foreground ?: tokens.text.color)
    val measurer = rememberTextMeasurer()
    val plus = remember(style, inks) { measurer.measure("+", style.copy(color = inks.add.color)) }
    val minus = remember(style, inks) { measurer.measure("\u2212", style.copy(color = inks.del.color)) }
    val behind: DrawScope.(ChromeTextLayout) -> Unit = { layout ->
        val gutter = GUTTER.toPx()
        val length = layout.result.layoutInput.text.length
        for (i in starts.indices) {
            val kind = rows[from + i].kind
            if (kind != DiffKind.ADD && kind != DiffKind.DEL) continue
            val start = starts[i].coerceAtMost(length)
            val end = (if (i + 1 < starts.size) starts[i + 1] - 1 else length).coerceIn(start, length)
            val first = layout.result.getLineForOffset(start)
            val last = layout.result.getLineForOffset(if (end > start) end - 1 else start)
            val top = layout.bandTop(first)
            val add = kind == DiffKind.ADD
            drawRect(if (add) inks.addRow.color else inks.delRow.color, Offset(-gutter, top), Size(FAR, layout.bandBottom(last) - top))
            val sign = if (add) plus else minus
            drawText(sign, topLeft = Offset(PAD_H.toPx() - gutter, layout.baseline(first) - sign.firstBaseline))
        }
    }
    CssColumn(Modifier.padding(start = GUTTER, end = PAD_H), top = PAD_V, bottom = PAD_V, exact = rememberCssExact()) {
        ChromeText(shown, style, STRUT, probe.placed, softWrap = wrap, behind = behind, onLayout = probe.onLayout)
    }
}

/** The file the block names, opened by a tap, or else its language. */
@Composable
private fun BlockName(file: String?, lang: String, files: Boolean, modifier: Modifier) {
    val tokens = LocalPpmTokens.current
    val tabs = LocalChatTabs.current
    if (file == null) {
        BasicText(
            languageLabel(lang),
            modifier,
            style = ppmText(12f, FontWeight.Medium, lineHeight = 18f).copy(color = tokens.text2.color),
            overflow = TextOverflow.Ellipsis,
            maxLines = 1,
        )
        return
    }
    val style = ppmText(12f, kind = FontKind.MONO, lineHeight = 18f).copy(color = tokens.text.color)
    val open = if (tabs != null && files) {
        Modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).ppmClickable(onClickLabel = "Open $file") { tabs.openFileOrSearch(file, null) }
            .wrapContentHeight()
    } else {
        Modifier
    }
    BasicText(file, modifier.then(open), style = style, overflow = TextOverflow.MiddleEllipsis, maxLines = 1)
}

/** The dot beside the name of a block still being written. Only itself is drawn again. */
@Composable
private fun LiveDot() {
    val accent = LocalPpmTokens.current.accent.color
    // Up to full: with animations off the transition jumps to its target, which must be the dot shown.
    val blink by rememberInfiniteTransition(label = "code").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(600), RepeatMode.Reverse),
        label = "code",
    )
    Box(Modifier.size(6.dp).graphicsLayer { alpha = blink }.background(accent, CircleShape))
}

@Composable
private fun DiffCounts(rows: List<DiffRow>, inks: CodeBlockInks) {
    val added = remember(rows) { rows.count { it.kind == DiffKind.ADD } }
    val removed = remember(rows) { rows.count { it.kind == DiffKind.DEL } }
    BasicText(
        buildAnnotatedString {
            withStyle(SpanStyle(color = inks.add.color)) { append("+$added") }
            append(" ")
            withStyle(SpanStyle(color = inks.del.color)) { append("\u2212$removed") }
        },
        style = ppmText(12f, FontWeight.Medium, lineHeight = 18f).copy(fontFeatureSettings = "tnum"),
        maxLines = 1,
        softWrap = false,
    )
}

/** A bar button: 44 dp to the finger, whatever its icon. */
@Composable
private fun BarButton(icon: ImageVector, title: String, pressed: Boolean = false, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .size(44.dp)
            .clip(shape)
            .background(if (pressed) tokens.text.opacity(0.09).color else Color.Transparent)
            .ppmClickable(pressedColor = tokens.text.opacity(0.09).color, shape = shape, onClick = onClick)
            .semantics { contentDescription = title },
        contentAlignment = Alignment.Center,
    ) {
        PpmIcon(icon, 17.dp, if (pressed) tokens.text.color else tokens.text2.color)
    }
}

/** Run, named beside its triangle. */
@Composable
private fun RunButton(onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .heightIn(min = 44.dp)
            .widthIn(min = 44.dp)
            .clip(shape)
            .ppmClickable(pressedColor = tokens.text.opacity(0.09).color, shape = shape, onClick = onClick)
            .semantics { contentDescription = "Run (output below)" }
            .padding(start = 6.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        PpmIcon(ProductIcon.Play, 15.dp, tokens.accent.color)
        BasicText("Run", style = ppmText(12f, FontWeight.Medium, lineHeight = 18f).copy(color = tokens.text.color), maxLines = 1, softWrap = false)
    }
}

@Composable
private fun FoldButton(label: String, expanded: Boolean, hidden: Boolean, onClick: () -> Unit) {
    if (hidden) {
        Spacer(Modifier.fillMaxWidth().height(44.dp))
        return
    }
    val tokens = LocalPpmTokens.current
    DisableSelection {
        Row(
            Modifier.fillMaxWidth().height(44.dp).ppmClickable(pressedColor = tokens.text.opacity(0.05).color, onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            PpmIcon(if (expanded) ProductIcon.ChevronUp else ProductIcon.ChevronDown, 15.dp, tokens.text2.color)
            BasicText(label, style = ppmText(13f, FontWeight.Medium, lineHeight = 18f).copy(color = tokens.text2.color), maxLines = 1)
        }
    }
}

@Composable
private fun SheetItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .ppmClickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PpmIcon(icon, 18.dp, tokens.text2.color)
        BasicText(label, style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text.color))
    }
}

/** A prompt with a cursor: typed, not run. */
private val SEND_ICON = lucideOutline("CodeSend", listOf("M4 17L10 11L4 5", "M14 7V19"))
