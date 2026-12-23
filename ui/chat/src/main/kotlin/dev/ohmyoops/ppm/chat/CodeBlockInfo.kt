package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.design.Rgba
import dev.ohmyoops.ppm.design.ThemeTokens

// code-block-info.ts: what a chat's code block says about itself. Nothing is guessed from the text
// around the block or from what the code looks like.

/** What follows a fence: its language and, when it names one, its file. */
internal data class FenceInfo(val lang: String, val file: String?)

// The web's LANG_ALIASES, EDITOR_LANGUAGES and MORE_LABELS. The app's file viewers have language
// tables of their own, but in `app`, which this module cannot reach.
private val LANG_ALIASES = mapOf(
    "js" to "javascript", "ts" to "typescript", "sh" to "bash", "shell" to "bash", "zsh" to "bash", "py" to "python",
    "rs" to "rust", "yml" to "yaml", "md" to "markdown", "dockerfile" to "docker", "golang" to "go",
)

private val LANG_LABELS = mapOf(
    "javascript" to "JavaScript", "typescript" to "TypeScript", "sql" to "SQL", "json" to "JSON", "xml" to "XML",
    "html" to "HTML", "css" to "CSS", "python" to "Python", "markdown" to "Markdown", "yaml" to "YAML", "dotenv" to "Dotenv",
    "bash" to "Shell", "shellscript" to "Shell", "console" to "Shell", "shellsession" to "Shell", "shell-session" to "Shell",
    "tsx" to "TSX", "jsx" to "JSX", "jsonc" to "JSON", "rust" to "Rust", "go" to "Go", "java" to "Java", "kotlin" to "Kotlin",
    "kt" to "Kotlin", "swift" to "Swift", "c" to "C", "cpp" to "C++", "csharp" to "C#", "php" to "PHP", "ruby" to "Ruby",
    "svelte" to "Svelte", "vue" to "Vue", "toml" to "TOML", "ini" to "INI", "docker" to "Dockerfile",
    "powershell" to "PowerShell", "diff" to "Diff", "patch" to "Diff",
)

private val PLAIN_LANGS = setOf("", "text", "txt", "plain", "plaintext")

internal fun languageLabel(lang: String): String {
    val id = lang.trim().lowercase().let { LANG_ALIASES[it] ?: it }
    return if (id in PLAIN_LANGS) "Plain text" else LANG_LABELS[id] ?: lang
}

private val DIFF_LANG = Regex("diff|patch", RegexOption.IGNORE_CASE)

internal fun isDiffLang(lang: String): Boolean = DIFF_LANG.matches(lang)

// `--- ` directly above `+++ `, as [diffRows] reads them: alone, either is a changed line.
private val HEADER_PAIR = Regex("""^--- ([^\t\n]+)[^\n]*\n\+\+\+ ([^\t\n]+)""", RegexOption.MULTILINE)
private val GIT_HEADER = Regex("""^diff --git \S+ (\S+)""", RegexOption.MULTILINE)

/** The file a diff's own headers name: the new side, or the old one for a deleted file. */
private fun diffFile(code: String): String? {
    val pair = HEADER_PAIR.find(code)?.groupValues
    val git = GIT_HEADER.find(code)?.groupValues
    return listOfNotNull(pair?.get(2), pair?.get(1), git?.get(1))
        .map { if (it.startsWith("a/") || it.startsWith("b/")) it.substring(2) else it }
        .firstOrNull { it.isNotEmpty() && it != "/dev/null" }
}

/** A file is named only by ` ```ts:path/x.ts `, ` ```path/x.ts ` or a diff's headers. */
internal fun fenceInfo(info: String?, code: String): FenceInfo {
    val text = info.orEmpty()
    val colon = text.indexOf(':')
    if (colon > 0 && FileTargets.isClickableFilePath(text.substring(colon + 1))) {
        return FenceInfo(text.substring(0, colon), text.substring(colon + 1))
    }
    if (FileTargets.isClickableFilePath(text)) return FenceInfo(reviewLanguage(text).orEmpty(), text)
    return FenceInfo(text, if (isDiffLang(text)) diffFile(code) else null)
}

internal enum class DiffKind { ADD, DEL, SAME, META }

/** A diff's line without its sign: the sign is painted, so a selection copies clean code. */
internal data class DiffRow(val kind: DiffKind, val text: String)

private val DIFF_META = Regex("""^(@@|diff --git |index |new file mode |deleted file mode |\\ )""")

/** One row for each line of [code]. */
internal fun diffRows(code: String): List<DiffRow> {
    val lines = code.split("\n")
    fun header(i: Int) = DIFF_META.containsMatchIn(lines[i]) ||
        (lines[i].startsWith("--- ") && lines.getOrNull(i + 1)?.startsWith("+++ ") == true) ||
        (lines[i].startsWith("+++ ") && lines.getOrNull(i - 1)?.startsWith("--- ") == true)
    val kinds = lines.indices.map { i ->
        when {
            header(i) -> DiffKind.META
            lines[i].startsWith("+") -> DiffKind.ADD
            lines[i].startsWith("-") -> DiffKind.DEL
            else -> DiffKind.SAME
        }
    }
    // A unified diff puts a space before its context lines; an AI's hand-written one often does not.
    val padded = lines.indices.all { kinds[it] != DiffKind.SAME || lines[it].isEmpty() || lines[it].startsWith(" ") }
    return lines.mapIndexed { i, line ->
        val kind = kinds[i]
        DiffRow(kind, if (kind == DiffKind.ADD || kind == DiffKind.DEL || (kind == DiffKind.SAME && padded)) line.drop(1) else line)
    }
}

/** Whether the text ends inside a fence still waiting for its closing line. */
internal fun List<MarkdownBlock>.endsInOpenFence(): Boolean = when (val last = lastOrNull()) {
    is MarkdownBlock.Code -> !last.closed
    is MarkdownBlock.ListBlock -> last.items.lastOrNull()?.blocks?.endsInOpenFence() == true
    is MarkdownBlock.Quote -> last.blocks.endsInOpenFence()
    else -> false
}

/** The chat block's colours (`.code-block` in globals.css), each an opaque mix of the theme's. */
internal class CodeBlockInks(tokens: ThemeTokens) {
    val card: Rgba = tokens.panel2
    val bar: Rgba = tokens.text.mix(card, 0.05)
    val add: Rgba = tokens.success.mix(tokens.text, 0.55)
    val del: Rgba = tokens.error.mix(tokens.text, 0.6)
    val addRow: Rgba = tokens.success.mix(card, 0.12)
    val delRow: Rgba = tokens.error.mix(card, 0.09)
}

/** `READABLE_COLORS` (shiki-adapter.ts): the token colours too faint to read on the block's card. */
private val READABLE_COLORS: Map<String, Map<String, String>> = mapOf(
    "github-light" to mapOf("#6a737d" to "#646c76", "#22863a" to "#1f7b35", "#d73a49" to "#c13442", "#e36209" to "#b14c07"),
    "github-dark-dimmed" to mapOf("#768390" to "#9ca6af", "#f47067" to "#f6847c"),
    "one-dark-pro" to mapOf(
        "#e06c75" to "#e27880", "#5c6370" to "#9398a1", "#f44747" to "#f66c6c", "#7f848e" to "#9398a0", "#be5046" to "#d2857e",
    ),
)

/** The colours of [theme] to change, and what each becomes. */
internal fun readableColors(theme: String) =
    READABLE_COLORS[theme].orEmpty().entries.associate { (from, to) -> Rgba.hex(from)!!.color to Rgba.hex(to)!!.color }
