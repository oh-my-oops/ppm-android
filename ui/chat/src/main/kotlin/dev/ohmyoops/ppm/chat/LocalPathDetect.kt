package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.state.workspace.SourceLine

/** A path found in a run of prose: where it starts and ends (its `:line` suffix included), the path, the line. */
internal data class DetectedPath(val start: Int, val end: Int, val path: String, val line: SourceLine? = null)

/**
 * Finding the folder and file paths an AI answer names, so they can become links (`local-path-detect.ts`).
 * Detection only says "this looks like a path"; nothing becomes a link until the server has
 * checked that it exists and may be shown (`POST /api/fs/locate`). It is strict all the same,
 * since every candidate costs a check and a sentence is full of slashes that are not paths: URLs,
 * "and/or", fractions (1/2), dates (20/11/2026), ratios (16/9).
 *
 * In running text: absolute paths (`C:\…`, `D:/…`, `~/…`, `/a/b`, a POSIX one with two names or
 * one with an extension), and relative ones only with an extension, a trailing separator or at
 * least two separators. In an inline code span the whole span is one path (spaces allowed), and
 * any relative path with a separator counts. Strings are UTF-16 as in JavaScript.
 */
internal object LocalPathDetect {
    private const val MAX_PATH_CHARS = 1024
    private val FORBIDDEN = Regex("""["<>|*?{}\[\]`]""")
    private val LEADING_STRIP = Regex("""^[("'«“‘]+""")
    private val TRAILING_STRIP = Regex("""[)"'.,;:!?»”’]+$""")
    private val WINDOWS_ABS = Regex("""^[A-Za-z]:[\\/]""")
    private val HOME_REL = Regex("""^~[\\/]""")
    private val SEGMENT = Regex("""^[\p{L}\p{N}_.@+\-~() ,]+$""")
    private val EXTENSION = Regex("""\.[A-Za-z0-9]{1,10}$""")
    private val NUMERIC = Regex("""^[\d.,:-]+$""")
    private val SCHEME_URL = Regex("""^[a-z][a-z\d+.-]*://""", RegexOption.IGNORE_CASE)
    private val SEPARATORS = Regex("""[\\/]+""")
    private val SEPARATOR = Regex("""[\\/]""")

    /** JavaScript's `\s`. */
    private const val JS_SPACE = "\t\n\u000B\u000C\r \u00A0\u1680\u2000\u2001\u2002\u2003\u2004\u2005\u2006\u2007\u2008\u2009\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF"
    private val WORD = Regex("[^$JS_SPACE]+")

    private fun hasSpace(s: String) = s.any { it in JS_SPACE }

    private fun splitLine(token: String): FileTarget? = FileTargets.splitSourceLocation(token)?.takeIf { it.path.isNotEmpty() }

    private fun segmentsOf(path: String) = path.split(SEPARATORS).filter { it.isNotEmpty() }

    private fun plausibleNames(names: List<String>): Boolean =
        names.isNotEmpty() && names.all { it == "." || it == ".." || SEGMENT.matches(it) } && !names.all { NUMERIC.matches(it) }

    /** Whether [path] reads as a path; [quoted] inside an inline code span, where the author marked the whole text as one name. */
    fun looksLikeLocalPath(path: String, quoted: Boolean = false): Boolean {
        if (path.isEmpty() || path.length > MAX_PATH_CHARS || path.any { it < ' ' }) return false
        if (SCHEME_URL.containsMatchIn(path) || path.startsWith("www.", ignoreCase = true) || path.startsWith("//") || path.startsWith("\\\\")) return false
        if (FORBIDDEN.containsMatchIn(path)) return false
        if (!quoted && hasSpace(path)) return false

        if (WINDOWS_ABS.containsMatchIn(path)) {
            val names = segmentsOf(path.substring(3))
            return if (names.isEmpty()) quoted else plausibleNames(names)
        }
        if (HOME_REL.containsMatchIn(path)) return plausibleNames(segmentsOf(path.substring(2)))
        if (path.startsWith("/")) {
            val names = segmentsOf(path)
            if (!plausibleNames(names)) return false
            // `/usr` alone is a word with a slash in front as often as it is a folder.
            return names.size >= 2 || EXTENSION.containsMatchIn(names[0]) || quoted
        }
        // Relative: never a bare word, and only with a separator between two names.
        if (!SEPARATOR.containsMatchIn(path)) return false
        val names = segmentsOf(path)
        val trailing = path.endsWith("/") || path.endsWith("\\")
        // One name counts only with a trailing separator (`docs/`), which is how a folder is written.
        if (names.size < 2 && !(names.size == 1 && trailing)) return false
        if (!plausibleNames(names)) return false
        if (quoted) return true
        val separators = path.count { it == '/' || it == '\\' }
        return EXTENSION.containsMatchIn(names.last()) || trailing || separators >= 2
    }

    /** The path an inline code span quotes, or null when the span is not one. */
    fun inlineCodePath(text: String): FileTarget? {
        val raw = text.trim(::isJsSpace)
        if (raw.isEmpty() || !SEPARATOR.containsMatchIn(raw)) return null
        val located = splitLine(raw) ?: return null
        return located.takeIf { looksLikeLocalPath(it.path, quoted = true) }
    }

    /** Every path a run of prose names, in order. */
    fun findPathsInText(text: String): List<DetectedPath> {
        if (!SEPARATOR.containsMatchIn(text)) return emptyList()
        val found = ArrayList<DetectedPath>()
        for (match in WORD.findAll(text)) {
            val word = match.value
            if (!SEPARATOR.containsMatchIn(word) || "://" in word) continue
            val lead = LEADING_STRIP.find(word)?.value?.length ?: 0
            // A path at the end of a sentence keeps a trailing separator ("see docs/.") but not the dot.
            val token = word.substring(lead).replace(TRAILING_STRIP, "")
            if (token.isEmpty()) continue
            val located = splitLine(token) ?: continue
            if (!looksLikeLocalPath(located.path)) continue
            val start = match.range.first + lead
            found += DetectedPath(start, start + token.length, located.path, located.line)
        }
        return found
    }

    private fun isJsSpace(c: Char) = c in JS_SPACE
}
