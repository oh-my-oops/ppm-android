package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.state.workspace.SourceLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** local-path-detect.test.ts, case by case. */
class LocalPathDetectTest {
    private fun paths(text: String) = LocalPathDetect.findPathsInText(text).map { it.path }

    @Test
    fun `finds absolute Windows, home and POSIX paths in prose`() {
        assertEquals(listOf("D:\\tiktok\\story-2026-11-19-london"), paths("Saved in D:\\tiktok\\story-2026-11-19-london today"))
        assertEquals(listOf("C:/Users/PC/Projects"), paths("Look in C:/Users/PC/Projects."))
        assertEquals(listOf("~/Projects/ppm"), paths("Open ~/Projects/ppm, then run it"))
        assertEquals(listOf("/var/log/ppm"), paths("Logs are in /var/log/ppm."))
    }

    @Test
    fun `finds a relative path with an extension, a trailing separator or two separators`() {
        assertEquals(listOf("src/web/app.tsx", "docs/", "src/web/components"), paths("Edited src/web/app.tsx and docs/ plus src/web/components"))
    }

    @Test
    fun `keeps a line suffix apart from the path`() {
        val text = "see src/server/index.ts:42 for it"
        val hit = LocalPathDetect.findPathsInText(text).single()
        assertEquals("src/server/index.ts", hit.path)
        assertEquals(SourceLine(42), hit.line)
        assertEquals("src/server/index.ts:42", text.substring(hit.start, hit.end))
    }

    @Test
    fun `drops brackets and sentence punctuation around a path`() {
        assertEquals(listOf("D:\\Projects\\app", "~/notes/today.md"), paths("(see D:\\Projects\\app), and \"~/notes/today.md\"; done"))
    }

    @Test
    fun `never takes URLs, fractions, dates, ratios or a-b words`() {
        for (text in listOf(
            "Visit https://example.com/a/b/c.html now",
            "www.example.com/docs/page",
            "Use it and/or that, a/b, TCP/IP, I/O, w/o, km/h",
            "Half is 1/2 and 50/50; ratio 16/9",
            "Due 20/11/2026 or 2026/11/20",
            "A/B testing",
            "localhost:3000/api/users",
            "//cdn.example.com/x.js",
        )) assertEquals(text, emptyList<String>(), paths(text))
    }

    @Test
    fun `does not take a lone POSIX word with a slash in front`() {
        assertEquals(emptyList<String>(), paths("run it as /usr only"))
        assertEquals(listOf("/README.md"), paths("open /README.md"))
    }

    @Test
    fun `an inline code span is a path whole, spaces included`() {
        assertEquals(FileTarget("C:\\Program Files\\PPM"), LocalPathDetect.inlineCodePath("C:\\Program Files\\PPM"))
        assertEquals(FileTarget("src/web"), LocalPathDetect.inlineCodePath("src/web"))
        assertEquals(FileTarget("D:\\"), LocalPathDetect.inlineCodePath("D:\\"))
        assertEquals(FileTarget("src/app.ts", SourceLine(10, 20)), LocalPathDetect.inlineCodePath("src/app.ts:10-20"))
        for (text in listOf("npm run build", "1/2", "16/9", "https://x.dev/a/b", "foo.ts", "x => y / 2", "*.ts/**")) {
            assertNull(text, LocalPathDetect.inlineCodePath(text))
        }
    }

    @Test
    fun `refuses UNC shares and control characters`() {
        assertFalse(LocalPathDetect.looksLikeLocalPath("\\\\server\\share\\x", true))
        assertFalse(LocalPathDetect.looksLikeLocalPath("C:\\a\u0007b", true))
    }

    @Test
    fun `running text marks its paths, and code, links and formulas are left alone`() {
        fun first(box: HtmlBox): LinesBox? = when (box) {
            is LinesBox -> box
            is FlowBox -> box.children.firstNotNullOfOrNull(::first)
            else -> null
        }
        val source = "See ~/clips/a.mp4 and [x/y/z](http://a) or `~/b/c` then src/x/ and $\\frac{a/b/c}{2}$"
        val text = first(HtmlBoxes.build(MarkdownHtml.render(source, rawHtml = true), MarkdownStyle.chat))!!.text
        assertEquals(listOf("~/clips/a.mp4", "src/x/"), text.paths.map { it.path })
        assertEquals("~/clips/a.mp4", text.text.substring(text.paths[0].start, text.paths[0].end))
        assertEquals(
            "a code span quoting a path that names no code file is asked about too",
            listOf("~/clips/a.mp4", "src/x/", "~/b/c"),
            pathAsks(text).map { it.path },
        )
    }

    @Test
    fun `a path is a link only once the server let it through, and a tap opens what it answered`() {
        fun first(box: HtmlBox): LinesBox? = when (box) {
            is LinesBox -> box
            is FlowBox -> box.children.firstNotNullOfOrNull(::first)
            else -> null
        }
        val lines = first(HtmlBoxes.build(MarkdownHtml.render("Cut in ~/clips/a.mp4 and ~/gone/x.mp4 from `D:\\Footage`", rawHtml = true), MarkdownStyle.chat))!!
        val ignore = object : androidx.compose.ui.platform.UriHandler { override fun openUri(uri: String) = Unit }
        val tokens = dev.ohmyoops.ppm.design.BuiltInThemes.auroraDark.tokens
        fun annotate(checked: Map<String, dev.ohmyoops.ppm.protocol.LocatedPath.Found>, opened: MutableList<Pair<String, SourceLine?>>) =
            lines.text.annotated(lines.style, MarkdownStyle.chat, tokens, ignore, androidx.compose.ui.unit.TextUnit.Unspecified, null, checked) { entry, line -> opened += entry.dir to line }
        val opened = mutableListOf<Pair<String, SourceLine?>>()
        assertEquals("nothing checked yet: no link", 0, annotate(emptyMap(), opened).getLinkAnnotations(0, Int.MAX_VALUE).size)
        val checked = mapOf(
            "~/clips/a.mp4" to dev.ohmyoops.ppm.protocol.LocatedPath.Found("~/clips/a.mp4", false, "/home/u/clips", "/home/u/clips/a.mp4"),
            "D:\\Footage" to dev.ohmyoops.ppm.protocol.LocatedPath.Found("D:\\Footage", true, "D:\\Footage", null),
        )
        val text = annotate(checked, opened)
        val links = text.getLinkAnnotations(0, text.length).sortedBy { it.start }
        assertEquals(listOf("~/clips/a.mp4", "D:\\Footage"), links.map { text.text.substring(it.start, it.end).trim(CODE_EDGE).replace(JOIN.toString(), "") })
        for (link in links) link.item.linkInteractionListener!!.onClick(link.item)
        assertEquals(listOf("/home/u/clips" to null, "D:\\Footage" to null), opened)
    }
}
