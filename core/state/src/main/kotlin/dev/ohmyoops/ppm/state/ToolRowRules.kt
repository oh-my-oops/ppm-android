package dev.ohmyoops.ppm.state

import java.text.NumberFormat
import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The compact tool row and the shell terminal block (ppm/152, `tool-row.ts`): one line per call and
 * the first lines of what it answered under it. Only for the tools whose output is the point: MCP
 * tools, web fetch and search, and Grep; shell commands draw as the terminal block before this is asked.
 */
object ToolRowRules {
    private val ROW_TOOLS = setOf("Bash", "PowerShell", "WebFetch", "WebSearch", "Grep")
    private val CLAUDE_MCP = Regex("^mcp__(.+?)__(.+)$")
    private val CODEX_MCP = Regex("^([A-Za-z0-9_.-]+):([A-Za-z0-9_.-]+)$")

    data class McpName(val server: String, val tool: String)

    /** The server and tool of an MCP tool name (Claude `mcp__s__t`, Codex `s:t`), or null for a built-in tool. */
    fun mcpToolName(toolName: String): McpName? {
        val m = CLAUDE_MCP.find(toolName) ?: CODEX_MCP.find(toolName) ?: return null
        return McpName(m.groupValues[1], m.groupValues[2])
    }

    /** Whether [toolName] is drawn as a compact row. PPM's own tools have their own cards first. */
    fun usesToolRow(toolName: String): Boolean = toolName in ROW_TOOLS || mcpToolName(toolName) != null

    /** "slack-relia-mcp" → "Slack-relia-mcp", "conversations_history" → "conversations history". */
    fun mcpLabel(name: McpName): McpName =
        McpName(name.server.replaceFirstChar { it.uppercaseChar() }, name.tool.replace('_', ' '))

    /** Lines a row shows before "N more lines": four on a tablet, three on a phone. */
    fun previewLimit(phone: Boolean): Int = if (phone) 3 else 4

    /** The terminal block shows more before folding: a command's output is read top to bottom. */
    fun terminalPreviewLimit(phone: Boolean): Int = if (phone) 6 else 8

    data class Preview(val shown: String, val more: Int, val total: Int)

    private fun lines(output: String): List<String> = output.replace("\r\n", "\n").trimEnd('\n').split("\n")

    /**
     * The first [limit] lines of [output] and how many are left. A trailing newline is not a line,
     * and leading blank lines are skipped so the preview starts with something to read.
     */
    fun previewLines(output: String, limit: Int): Preview {
        val all = lines(output)
        val first = all.indexOfFirst { it.isNotBlank() }
        val body = if (first < 0) emptyList() else all.drop(first)
        return Preview(body.take(limit).joinToString("\n"), maxOf(0, body.size - limit), body.size)
    }

    /** "3 more lines", "1 more line", with thousands separated. */
    fun moreLinesLabel(n: Int): String = "${NumberFormat.getIntegerInstance(Locale.US).format(n)} more ${if (n == 1) "line" else "lines"}"

    /** The last [limit] lines of a command still running: the newest output is the news. */
    fun tailLines(output: String, limit: Int): String = lines(output).takeLast(limit).joinToString("\n")

    /** Output larger than this opens cut, with a note: a tab keeps its content in the saved layout. */
    const val OPEN_IN_TAB_MAX_CHARS = 1_000_000

    /** What "Open in editor" puts in the tab: the whole output, or its first megabyte and a note. */
    fun openInTabContent(output: String): String {
        if (output.length <= OPEN_IN_TAB_MAX_CHARS) return output
        val f = NumberFormat.getIntegerInstance(Locale.US)
        return "${output.take(OPEN_IN_TAB_MAX_CHARS)}\n\n… cut at ${f.format(OPEN_IN_TAB_MAX_CHARS)} characters of ${f.format(output.length)}"
    }

    /** A JSON answer opens highlighted as JSON. */
    fun openInTabLanguage(output: String): String {
        val t = output.trimStart()
        return if (t.startsWith("{") || t.startsWith("[")) "json" else "plaintext"
    }

    enum class Status { RUNNING, DONE, ERROR, STOPPED, NO_RESULT }

    private val EXIT_LINE = Regex("(?i)exit code:? *\\d+")
    private val ERROR_TAGS = Regex("</?tool_use_error>")

    /** Why a call failed, in one line: the first that says something, past "Exit code N" (`failureLine`). */
    fun failureLine(output: String): String {
        val lines = (textBlocksOf(output) ?: output).replace(ERROR_TAGS, "").lines().map { it.trim() }.filter { it.isNotEmpty() }
        return lines.firstOrNull { !EXIT_LINE.matches(it) } ?: lines.firstOrNull().orEmpty()
    }

    /** The words of an answer written as a list of text blocks (`textBlocksOf`); null for any other. */
    private fun textBlocksOf(output: String): String? {
        if (!output.trimStart().startsWith("[")) return null
        val blocks = runCatching { Json.parseToJsonElement(output) }.getOrNull() as? JsonArray ?: return null
        val texts = blocks.map { block ->
            val o = block as? JsonObject ?: return null
            if ((o["type"] as? JsonPrimitive)?.content != "text") return null
            (o["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        }
        return texts.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
    }
}

/**
 * A small shell tokenizer for drawing a command (`shell-highlight.ts`): enough to set program names
 * in bold and quiet the operators, never a parser. The tokens' texts, joined, are exactly the input.
 */
object ShellTokens {
    enum class Kind { COMMAND, STRING, OPERATOR, FLAG, VAR, PLAIN, SPACE }

    data class Token(val text: String, val kind: Kind)

    private val RESETS = setOf("&&", "||", "|", "|&", ";", ";;", "&", "(", "$(", "`", "{", "\n")
    private val PREFIXES = setOf("sudo", "env", "time", "nohup", "exec", "xargs", "command", "builtin", "nice", "!", "if", "then", "else", "elif", "do", "while", "until")
    private val OPERATORS = listOf("2>&1", "1>&2", "&>>", "&&", "||", "|&", ";;", ">>", "<<<", "<<", "&>", "$(", "|", ";", "&", "(", ")", ">", "<", "`", "{", "}")
    private val DIGIT_REDIRECT = Regex("^\\d+[<>]")
    private val DIGIT_REDIRECT_FULL = Regex("^\\d+(>&\\d+|>>|>|<)")
    private val ASSIGNMENT = Regex("^[A-Za-z_][A-Za-z0-9_]*=")

    private fun isStop(c: Char) = c.isWhitespace() || c in "|&;()<>`"

    private fun quoteEnd(src: String, i: Int): Int {
        val q = src[i]
        var j = i + 1
        while (j < src.length && src[j] != q) j += if (q == '"' && src[j] == '\\') 2 else 1
        return minOf(j + 1, src.length)
    }

    fun tokenize(src: String): List<Token> {
        val out = mutableListOf<Token>()
        var atCommand = true
        var i = 0
        while (i < src.length) {
            val ch = src[i]
            if (ch == '\n') {
                out += Token("\n", Kind.SPACE)
                atCommand = true
                i += 1
                continue
            }
            if (ch.isWhitespace()) {
                var j = i + 1
                while (j < src.length && src[j].isWhitespace() && src[j] != '\n') j += 1
                out += Token(src.substring(i, j), Kind.SPACE)
                i = j
                continue
            }
            if (ch == '\\' && src.getOrNull(i + 1) == '\n') {
                out += Token("\\\n", Kind.PLAIN)
                i += 2
                continue
            }
            val digit = DIGIT_REDIRECT.containsMatchIn(src.substring(i, minOf(i + 4, src.length)))
            val op = if (digit) null else OPERATORS.firstOrNull { src.startsWith(it, i) }
            if (digit || op != null) {
                val text = if (digit) DIGIT_REDIRECT_FULL.find(src.substring(i))!!.value else op!!
                out += Token(text, Kind.OPERATOR)
                if (text in RESETS) atCommand = true
                i += text.length
                continue
            }
            if (ch == '\'' || ch == '"') {
                val j = quoteEnd(src, i)
                out += Token(src.substring(i, j), Kind.STRING)
                atCommand = false
                i = j
                continue
            }
            var j = i
            while (j < src.length && !isStop(src[j])) {
                j = when (src[j]) {
                    '\'', '"' -> quoteEnd(src, j)
                    '\\' -> j + 2
                    else -> j + 1
                }
            }
            j = minOf(j, src.length)
            val word = src.substring(i, j)
            val kind = when {
                atCommand && ASSIGNMENT.containsMatchIn(word) -> Kind.VAR
                atCommand -> {
                    atCommand = word in PREFIXES
                    Kind.COMMAND
                }
                word.startsWith("-") -> Kind.FLAG
                word.startsWith("$") -> Kind.VAR
                else -> Kind.PLAIN
            }
            out += Token(word, kind)
            i = j
        }
        return out
    }
}

/** Whether an Escape press stops the chat's running turn (`escapeStopsTurnNow`, `chat-escape-stop.ts`). */
object EscapeStop {
    fun stopsNow(
        escape: Boolean,
        modifiers: Boolean,
        enabled: Boolean,
        isStreaming: Boolean,
        /** A picker, menu or sheet open over the chat takes Escape first. */
        overlayOpen: Boolean,
    ): Boolean = escape && !modifiers && enabled && isStreaming && !overlayOpen
}
