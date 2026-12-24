package dev.ohmyoops.ppm.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ppm/299: a chat answer's own headings, lists, quotes and links (the web's `.md-chat`). */
class ChatProseBoxesTest {
    private fun build(markdown: String, prose: Boolean = true) =
        HtmlBoxes.build(MarkdownHtml.render(markdown, rawHtml = true), MarkdownStyle.chat, prose = prose)

    private fun flows(box: HtmlBox): List<FlowBox> = when (box) {
        is FlowBox -> listOf(box) + box.children.flatMap(::flows)
        else -> emptyList()
    }

    private fun lines(box: HtmlBox): List<LinesBox> = when (box) {
        is FlowBox -> box.children.flatMap(::lines)
        is LinesBox -> listOf(box)
        else -> emptyList()
    }

    private fun tagged(box: HtmlBox, tag: String) = flows(box).filter { it.tag == tag }

    @Test
    fun `headings take the chat sizes, and one under another stands close`() {
        val root = build("text\n\n# One\n\n## Two\n\ntext\n\n#### Four")
        val (one, two, four) = listOf("h1", "h2", "h4").map { tagged(root, it).single() }
        assertEquals(listOf(18f, 16f, 13f), listOf(one, two, four).map { it.style.size })
        assertEquals(650, one.style.weight)
        assertEquals(HtmlColor.SECONDARY, four.style.color)
        assertEquals(22f, one.gap)
        assertEquals(8f, two.gap)
        assertEquals(14f, four.gap)
    }

    @Test
    fun `paragraphs and rules get the chat's room`() {
        val root = build("a\n\nb\n\n---\n\nc")
        assertEquals(listOf(8f, 20f, 20f), root.children.drop(1).map { it.gap })
    }

    @Test
    fun `a link is underlined in the chat's link colour`() {
        val run = lines(build("see [the docs](https://example.com)")).single().text.runs.last()
        assertTrue(run.style.underline)
        assertEquals(HtmlColor.CHAT_LINK, run.style.color)
    }

    @Test
    fun `lists indent further and a nested bullet is hollow`() {
        val root = build("- a\n  - b")
        val (outer, inner) = tagged(root, "ul")
        assertEquals(22f, outer.paddingStart)
        assertEquals(8f, outer.marginTop)
        assertEquals(4f, inner.marginTop)
        val (a, b) = tagged(root, "li")
        assertEquals(HtmlMarker.Disc, a.marker)
        assertEquals(HtmlMarker.Circle, b.marker)
        assertEquals(2f, a.paddingStart)
    }

    @Test
    fun `a task item's box stands where its bullet would, not in its text`() {
        for (markdown in listOf("- [x] done\n- [ ] open", "- [x] done\n\n- [ ] open")) {
            val root = build(markdown)
            assertEquals(markdown, listOf(HtmlMarker.Task(true), HtmlMarker.Task(false)), tagged(root, "li").map { it.marker })
            assertEquals(markdown, listOf("done", "open"), lines(root).map { it.text.text })
            assertEquals(0f, tagged(root, "ul").single().paddingStart)
        }
    }

    @Test
    fun `a quote is a filled block in upright text`() {
        val quote = tagged(build("> said\n>\n> - so"), "blockquote").single()
        assertTrue(quote.quote)
        assertFalse(quote.style.italic)
        assertEquals(HtmlColor.TEXT, quote.style.color)
        assertEquals(0f, quote.borderStart)
        assertEquals(0f, quote.insetTop)
        assertEquals(0f, quote.insetBottom)
    }

    @Test
    fun `a table's head is small and quiet, its first column a weight up, with room around it`() {
        val root = build("a\n\n| Name | State |\n|---|---|\n| alpha | done |\n\nb")
        val table = root.children.filterIsInstance<TableBox>().single()
        val (head, body) = table.rows.map { row -> row.map { it.box.style } }
        assertEquals(listOf(12f, 12f), head.map { it.size })
        assertEquals(HtmlColor.SECONDARY, head.first().color)
        assertEquals(listOf(13f, 13f), body.map { it.size })
        assertEquals(listOf(500, 400), body.map { it.weight })
        assertEquals(listOf(10f, 16f), root.children.drop(1).map { it.gap })
    }

    @Test
    fun `a bullet is hollow only under another bullet list`() {
        val markers = { markdown: String -> tagged(build(markdown), "li").last().marker }
        assertEquals(HtmlMarker.Disc, markers("1. a\n   - b"))
        assertEquals(HtmlMarker.Circle, markers("- a\n  - b"))
        assertEquals(HtmlMarker.Circle, markers("- a\n  1. b\n     - c"))
    }

    @Test
    fun `a table that opens or ends an answer keeps one pixel there`() {
        val table = "| a | b |\n|---|---|\n| 1 | 2 |"
        val alone = build(table)
        assertEquals(listOf(1f, 1f), listOf(alone.insetTop, alone.insetBottom))
        val between = build("x\n\n$table\n\ny")
        assertEquals(listOf(10f, 16f), between.children.drop(1).map { it.gap })
        // In a list it is not the answer's own child, so it keeps its room.
        val listed = build("- " + table.replace("\n", "\n  "))
        assertEquals(listOf(10f, 16f), listOf(listed.insetTop, listed.insetBottom))
    }

    @Test
    fun `markdown outside a chat answer is as before`() {
        val root = build("# One\n\n> said\n\n- [x] done\n\n[a](https://example.com)", prose = false)
        assertEquals(16f, tagged(root, "h1").single().style.size)
        assertFalse(tagged(root, "blockquote").single().quote)
        assertEquals(HtmlMarker.Disc, tagged(root, "li").single().marker)
        assertEquals(HtmlColor.LINK, lines(root).last().text.runs.last().style.color)
    }
}
