package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.TruncatedText
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.cssScrollY
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.webTitle
import dev.ohmyoops.ppm.state.BashPartial
import dev.ohmyoops.ppm.state.ChatViewMode
import dev.ohmyoops.ppm.state.ShellTokens
import dev.ohmyoops.ppm.state.ToolRowRules
import dev.ohmyoops.ppm.state.ToolRowRules.Status
import dev.ohmyoops.ppm.state.commandTitle
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement

/** Settings → General → Chat → "Compact tool rows" (on by default); off brings back the bordered card. */
val LocalCompactToolRows = compositionLocalOf { true }

/**
 * Moves a running shell call to the background by its tool_use id (a Claude chat's live CLI); null
 * where nothing can (another provider, an agent's window, offline), and the link is left out.
 */
val LocalShellBackground = compositionLocalOf<((String) -> Unit)?> { null }

/** Opens a tool's whole output in a read-only editor tab: (title, text). Null leaves the link out. */
val LocalOpenToolOutput = compositionLocalOf<((String, String) -> Unit)?> { null }

private val rowText = ppmText(12f, lineHeight = 16f)
private val linkText = ppmText(11f, lineHeight = 16f)
private val outMono = ppmText(11f, kind = FontKind.MONO, lineHeight = 44f / 3)
private val termMono = ppmText(11.5f, kind = FontKind.MONO, lineHeight = 11.5f * 1.55f)
private val termMonoPhone = ppmText(11f, kind = FontKind.MONO, lineHeight = 11f * 1.55f)

private fun statusLabel(s: Status) = when (s) {
    Status.RUNNING -> "Running"
    Status.DONE -> "Done"
    Status.ERROR -> "Failed"
    Status.STOPPED -> "Stopped"
    Status.NO_RESULT -> "No result"
}

@Composable
private fun StatusDot(status: Status, size: Int, running: Color, stopped: Color, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val color = when (status) {
        Status.RUNNING -> running
        Status.DONE -> tokens.success.color
        Status.ERROR -> tokens.error.color
        Status.STOPPED, Status.NO_RESULT -> stopped
    }
    val a = if (status == Status.RUNNING) pulse() else 1f
    Box(
        modifier
            .size(size.dp)
            .alpha(a)
            .clip(CircleShape)
            .background(color)
            .semantics { contentDescription = statusLabel(status) }
            .testTag("tool-status-${status.name.lowercase()}"),
    )
}

@Composable
private fun SmallLink(label: String, tag: String, underline: Boolean = false, enabled: Boolean = true, color: Color? = null, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val c = color ?: tokens.text3.color
    Box(
        Modifier
            .height(if (mobile) 22.dp else 24.dp)
            .ppmClickable(enabled = enabled, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 2.dp)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = linkText.copy(color = c, textDecoration = if (underline) TextDecoration.Underline else null), maxLines = 1)
    }
}

/** "N more lines" ⇄ "Show less", with its chevron. */
@Composable
private fun MoreToggle(open: Boolean, more: Int, onToggle: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    Row(
        Modifier.height(if (mobile) 22.dp else 24.dp).ppmClickable(onClick = onToggle).testTag("tool-output-more"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        BasicText(if (open) "Show less" else ToolRowRules.moreLinesLabel(more), style = linkText.copy(color = tokens.text3.color))
        PpmIcon(ProductIcon.ChevronDown, 12.dp, tokens.text3.color, Modifier.rotate(if (open) 180f else 0f))
    }
}

/** The Verbose view mode opens everything; a change of mode puts each back the way it starts. */
@Composable
private fun rememberOpen(): Pair<Boolean, (Boolean) -> Unit> {
    val verbose = LocalChatViewMode.current == ChatViewMode.VERBOSE
    var open by remember(verbose) { mutableStateOf(verbose) }
    return open to { open = it }
}

/**
 * A tool call as one quiet row with the first lines of its answer under it (`tool-row.tsx`). The
 * input waits behind "Request"; "N more lines" opens the rest in place and "Open in tab" puts the
 * whole answer in a read-only editor tab.
 */
@Composable
internal fun ToolRowView(
    toolName: String,
    input: JsonElement,
    output: String?,
    streaming: BashPartial?,
    status: Status,
    exitCode: Int?,
    toolUseId: String?,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val (requestOpen, setRequestOpen) = rememberOpen()
    val (outputOpen, setOutputOpen) = rememberOpen()
    val mcp = remember(toolName) { ToolRowRules.mcpToolName(toolName)?.let(ToolRowRules::mcpLabel) }
    val limit = ToolRowRules.previewLimit(mobile)
    val text = output.orEmpty()
    val preview = if (text.isNotBlank()) remember(text, limit) { ToolRowRules.previewLines(text, limit) } else null
    val openTool = LocalOpenToolOutput.current
    Column(modifier.fillMaxWidth().testTag("tool-row-$toolName")) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatusDot(status, 6, tokens.accent.color, tokens.warning.color)
            Box(Modifier.weight(1f)) {
                if (mcp != null) {
                    TruncatedText(
                        buildAnnotatedString {
                            append("${mcp.server} MCP · ")
                            withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.Medium)) { append(mcp.tool) }
                        },
                        rowText.copy(color = tokens.text2.color),
                    )
                } else {
                    ToolSummaryLine(toolName, input, Modifier, quietName = true)
                }
            }
            if (exitCode != null && exitCode != 0) {
                BasicText("exit $exitCode", style = ppmText(10f, kind = FontKind.MONO).copy(color = tokens.error.color))
            }
            if (streaming != null) {
                val n = streaming.lineCount
                BasicText("$n line${if (n != 1) "s" else ""} streaming…", style = ppmText(10f).copy(color = tokens.warning.color))
            }
            Row(
                Modifier
                    .height(if (mobile) 22.dp else 24.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .ppmClickable(onClickLabel = "Request", onClick = { setRequestOpen(!requestOpen) })
                    .padding(horizontal = 4.dp)
                    .testTag("tool-row-request"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                BasicText("Request", style = linkText.copy(color = tokens.text3.color))
                PpmIcon(if (requestOpen) ProductIcon.ChevronDown else ProductIcon.ChevronRight, 12.dp, tokens.text3.color)
            }
        }
        val inset = Modifier.padding(start = 14.dp, bottom = 4.dp).fillMaxWidth()
        val boxShape = RoundedCornerShape(6.dp)
        if (requestOpen) {
            Column(
                inset.clip(boxShape).background(tokens.panel.color).cssBorder(tokens.border.color, boxShape).padding(horizontal = 8.dp, vertical = 6.dp).testTag("tool-row-request-body"),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ToolDetails(toolName, input, toolUseId)
            }
        }
        if (streaming != null && output == null) {
            Box(inset.clip(boxShape).background(tokens.panel2.opacity(0.5).color).cssBorder(tokens.border.color, boxShape).padding(horizontal = 10.dp, vertical = 6.dp)) {
                SelectionContainer { BasicText(ToolRowRules.tailLines(streaming.tail, limit), style = outMono.copy(color = tokens.text3.color)) }
            }
        }
        if (preview != null) {
            val error = status == Status.ERROR
            Column(
                inset
                    .clip(boxShape)
                    .background((if (error) tokens.error.opacity(0.05) else tokens.panel2.opacity(0.5)).color)
                    .cssBorder((if (error) tokens.error.opacity(0.3) else tokens.border).color, boxShape)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("tool-row-output"),
            ) {
                val scroll = rememberScrollState()
                Box(if (outputOpen) Modifier.heightIn(max = 320.dp).cssScrollY(scroll) else Modifier) {
                    SelectionContainer {
                        BasicText(if (outputOpen) text else preview.shown, style = outMono.copy(color = (if (error) tokens.error else tokens.text2).color))
                    }
                }
                if (preview.more > 0 || outputOpen) {
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (preview.more > 0) MoreToggle(outputOpen, preview.more) { setOutputOpen(!outputOpen) }
                        Spacer(Modifier.weight(1f))
                        if (openTool != null) {
                            SmallLink("Open in tab", "tool-row-open-tab") { openTool("${mcp?.tool ?: toolName} output", text) }
                        }
                    }
                }
            }
        }
    }
}

/** The command with its program names in bold (`ShellCommand`). */
internal fun shellCommandText(command: String, text: Color, text2: Color, text3: Color, info: Color): AnnotatedString = buildAnnotatedString {
    for (t in ShellTokens.tokenize(command)) {
        val style = when (t.kind) {
            ShellTokens.Kind.COMMAND -> SpanStyle(color = text, fontWeight = FontWeight.SemiBold)
            ShellTokens.Kind.STRING, ShellTokens.Kind.FLAG -> SpanStyle(color = text2)
            ShellTokens.Kind.VAR -> SpanStyle(color = info)
            ShellTokens.Kind.OPERATOR -> SpanStyle(color = text3)
            else -> null
        }
        if (style != null) withStyle(style) { append(t.text) } else append(t.text)
    }
}

/** How long "Moving to background…" waits for the CLI's answer before the link comes back. */
private const val MOVE_WAIT_MS = 10_000L

/**
 * A shell command as a terminal block on a timeline (`bash-block.tsx`): a status dot and the tool's
 * name, then one rounded block holding `$ command` and, under a thin rule, its output. Long output
 * folds to its first lines with "N more lines" and "Open in editor". "Run in background" shows while
 * the command runs in a chat that can move it.
 */
@Composable
internal fun BashBlockView(
    toolName: String,
    command: String,
    description: String?,
    background: Boolean,
    output: String?,
    streaming: BashPartial?,
    status: Status,
    exitCode: Int?,
    toolUseId: String?,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val (open, setOpen) = rememberOpen()
    val move = LocalShellBackground.current
    var moving by remember { mutableStateOf(false) }
    LaunchedEffect(moving) {
        if (moving) {
            delay(MOVE_WAIT_MS)
            moving = false
        }
    }
    val canMove = status == Status.RUNNING && !background && toolUseId != null && move != null
    val limit = ToolRowRules.terminalPreviewLimit(mobile)
    val text = output.orEmpty()
    val preview = if (text.isNotBlank()) remember(text, limit) { ToolRowRules.previewLines(text, limit) } else null
    val live = if (streaming != null && output == null && streaming.tail.isNotBlank()) ToolRowRules.tailLines(streaming.tail, limit) else null
    val prompt = if (toolName == "PowerShell") "PS>" else "$"
    val mono = if (mobile) termMonoPhone else termMono
    val openTool = LocalOpenToolOutput.current
    Box(modifier.fillMaxWidth().testTag("bash-block")) {
        // The timeline: a dot per call, a line down to the next one.
        Box(Modifier.matchParentSize().padding(start = 4.5.dp, top = 18.dp)) {
            Box(Modifier.width(1.dp).fillMaxHeight().background(tokens.border.color))
        }
        StatusDot(status, 8, tokens.warning.color, tokens.text3.color, Modifier.offset(x = 1.dp, y = 7.dp))
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, bottom = 8.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val said = description?.trim()?.takeIf { it.isNotEmpty() }
                val title = remember(said, command) { said ?: commandTitle(command) }
                val header = buildAnnotatedString {
                    append(toolName)
                    if (title != null) {
                        append(" ")
                        withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.Medium)) { append(title) }
                    }
                }
                BasicText(
                    header,
                    Modifier
                        .weight(1f)
                        .then(if (title != null) Modifier.testTag(if (said != null) "bash-title-description" else "bash-title-command") else Modifier)
                        .then(if (title != null && said == null) Modifier.webTitle("Named by PPM from the command: the AI gave no description") else Modifier),
                    style = rowText.copy(color = tokens.text2.color),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (background) BasicText("in background", style = ppmText(10f).copy(color = tokens.text3.color))
                if (canMove) {
                    SmallLink(
                        if (moving) "Moving to background…" else "Run in background",
                        "bash-background",
                        enabled = !moving,
                        color = if (moving) tokens.text3.color else tokens.accent.color,
                    ) {
                        moving = true
                        move!!.invoke(toolUseId!!)
                    }
                }
                if (exitCode != null && exitCode != 0) {
                    BasicText("exit $exitCode", style = ppmText(10f, kind = FontKind.MONO).copy(color = tokens.error.color))
                }
            }
            val shape = RoundedCornerShape(8.dp)
            Column(Modifier.fillMaxWidth().clip(shape).background(tokens.panel2.color).cssBorder(tokens.borderSoft.color, shape)) {
                val cmdScroll = rememberScrollState()
                Row(
                    Modifier.fillMaxWidth().heightIn(max = 240.dp).cssScrollY(cmdScroll).padding(horizontal = 12.dp, vertical = 8.dp).testTag("bash-command"),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    BasicText(prompt, style = mono.copy(color = tokens.text3.color))
                    SelectionContainer {
                        BasicText(
                            remember(command, tokens) { shellCommandText(command, tokens.text.color, tokens.text2.color, tokens.text3.color, tokens.info.color) },
                            style = mono.copy(color = tokens.text.color),
                        )
                    }
                }
                if (live != null) {
                    Box(Modifier.fillMaxWidth().cssBorder(tokens.borderSoft.color, sides = CssSides.Top).padding(horizontal = 12.dp, vertical = 8.dp).testTag("bash-streaming")) {
                        SelectionContainer { BasicText(live, style = mono.copy(color = tokens.text2.color)) }
                    }
                }
                if (preview != null) {
                    Column(Modifier.fillMaxWidth().cssBorder(tokens.borderSoft.color, sides = CssSides.Top).padding(horizontal = 12.dp, vertical = 8.dp).testTag("bash-output")) {
                        val scroll = rememberScrollState()
                        Box(if (open) Modifier.heightIn(max = 384.dp).cssScrollY(scroll) else Modifier) {
                            SelectionContainer {
                                BasicText(if (open) text else preview.shown, style = mono.copy(color = (if (status == Status.ERROR) tokens.error else tokens.text2).color))
                            }
                        }
                        if (preview.more > 0) {
                            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                MoreToggle(open, preview.more) { setOpen(!open) }
                                Spacer(Modifier.weight(1f))
                                if (openTool != null) SmallLink("Open in editor", "bash-open-editor", underline = true) { openTool("$toolName output", text) }
                            }
                        }
                    }
                }
            }
        }
    }
}
