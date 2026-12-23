package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.Rgba
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

private const val F = "```"

/** `code-block-info.ts`, with the web's own cases (`code-block.test.tsx`). */
class CodeBlockInfoTest {
    @Test
    fun aFileIsNamedOnlyByTheInfoOrADiffsHeaders() {
        assertEquals(FenceInfo("ts", "src/a.ts"), fenceInfo("ts:src/a.ts", "x"))
        assertEquals(FenceInfo("ts", "src/a.ts"), fenceInfo("src/a.ts", "x"))
        assertEquals(FenceInfo("diff", "x.ts"), fenceInfo("diff", "--- a/x.ts\n+++ b/x.ts\n@@ -1 +1 @@"))
        assertNull(fenceInfo("diff", "- a\n+ b").file)
        assertNull(fenceInfo("ts", "// src/a.ts\nconst a = 1").file)
        assertNull(fenceInfo("ts:*.ts", "x").file)
        assertNull(fenceInfo("diff", " select 1\n--- old note about v1.2\n+-- new note").file)
        assertEquals("gone.ts", fenceInfo("diff", "--- a/gone.ts\n+++ /dev/null").file)
        assertEquals(FenceInfo("", null), fenceInfo(null, "ls"))
    }

    @Test
    fun theLabelIsTheLanguageElsePlainText() {
        assertEquals(
            listOf("TypeScript", "Shell", "Rust", "nim", "Plain text", "Plain text", "Kotlin", "YAML"),
            listOf("ts", "sh", "rust", "nim", "", "text", "kt", "yml").map(::languageLabel),
        )
    }

    @Test
    fun aDiffsLinesLoseTheirSigns() {
        assertEquals(
            listOf(
                DiffRow(DiffKind.META, "@@ -1 +1 @@"),
                DiffRow(DiffKind.SAME, "keep"),
                DiffRow(DiffKind.DEL, "old"),
                DiffRow(DiffKind.ADD, "new"),
                DiffRow(DiffKind.META, "\\ No newline at end of file"),
            ),
            diffRows("@@ -1 +1 @@\n keep\n-old\n+new\n\\ No newline at end of file"),
        )
        // A hand-written diff with no padding on its context lines keeps them whole.
        assertEquals(listOf("keep  ", "  indented"), diffRows("keep  \n  indented").map { it.text })
        assertTrue(isDiffLang("diff"))
        assertTrue(isDiffLang("Patch"))
        assertFalse(isDiffLang("ts"))
    }

    private fun open(markdown: String) = Markdown.parse(markdown).endsInOpenFence()

    @Test
    fun onlyAFenceTheTextEndsInIsOpen() {
        assertTrue(open("${F}ts\nconst b"))
        assertTrue(open("text\n\n$F\n"))
        assertFalse(open("${F}ts\na\n$F"))
        assertFalse(open("${F}ts\na\n$F\n\nAnd then"))
        // In a list item, and in a quote.
        assertTrue(open("- one\n\n  ${F}sh\n  ls"))
        assertTrue(open("> ${F}sh\n> ls"))
        // Left open inside a container that the text after it closed.
        assertFalse(open("> ${F}sh\n> ls\n\nafter"))
        // Three backticks inside four do not close it.
        assertTrue(open("````md\n$F\nx\n$F"))
        assertFalse(open("````md\n$F\nx\n$F\n````"))
        assertFalse(open("    indented"))
    }

    @Test
    fun sendToTerminalIsForTaggedShellsAndPrompts() {
        assertTrue(isMainShellBlock("bash", "ls"))
        assertTrue(isMainShellBlock("zsh", "ls"))
        assertTrue(isMainShellBlock("", "$ ls"))
        assertFalse(isMainShellBlock("", "ls"))
        assertFalse(isMainShellBlock("console", "$ ls"))
        assertFalse(isMainShellBlock("bash:scripts/x.sh", "ls"))
    }

    private fun luminance(c: Rgba): Double {
        fun linear(v: Double) = if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * linear(c.r) + 0.7152 * linear(c.g) + 0.0722 * linear(c.b)
    }

    private fun contrast(text: Rgba, on: Rgba): Double {
        val a = luminance(text.over(on))
        val b = luminance(on)
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    @Test
    fun theBarAndADiffsRowsAreReadableInEveryTheme() {
        val faint = BuiltInThemes.all.flatMap { theme ->
            val tokens = theme.tokens
            val inks = CodeBlockInks(tokens)
            listOf(
                "label on the bar" to contrast(tokens.text2, inks.bar),
                "added count on the bar" to contrast(inks.add, inks.bar),
                "removed count on the bar" to contrast(inks.del, inks.bar),
                "plus sign" to contrast(inks.add, inks.addRow),
                "minus sign" to contrast(inks.del, inks.delRow),
                "code on an added row" to contrast(tokens.text, inks.addRow),
                "code on a removed row" to contrast(tokens.text, inks.delRow),
                "Show more on the card" to contrast(tokens.text2, inks.card),
            ).filter { it.second < 4.5 }.map { "${theme.shikiTheme} ${tokens.panel2.toHexRgb()}: ${it.first} ${it.second}" }
        }
        assertEquals(emptyList<String>(), faint)
    }

    private fun gaps(markdown: String, chatCode: Boolean) =
        HtmlBoxes.build(MarkdownHtml.render(markdown, rawHtml = true), MarkdownStyle.chat, chatCode = chatCode)
            .children.map { it.gap }

    @Test
    fun theChatsBlockHasItsOwnMargins() {
        val markdown = "one\n\n${F}ts\na\n$F\n\ntwo"
        assertEquals(listOf(8f, 8f), gaps(markdown, chatCode = false).drop(1))
        // `.code-block`: 6 dp above, 12 below.
        assertEquals(listOf(6f, 12f), gaps(markdown, chatCode = true).drop(1))
    }

    @Test
    fun aFenceNamingItsFileKeepsItThroughTheSanitiser() {
        for (info in listOf("bash:scripts/x.sh", "src/a.ts")) {
            for (rawHtml in listOf(true, false)) {
                val root = HtmlBoxes.build(MarkdownHtml.render("$F$info\nls\n$F", rawHtml), MarkdownStyle.chat)
                assertEquals(info, root.children.filterIsInstance<CodeBox>().single().language)
            }
        }
    }
}
