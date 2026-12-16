package dev.ohmyoops.ppm.app.ui.phone.files

import dev.ohmyoops.ppm.client.XlsxCellStyle
import dev.ohmyoops.ppm.client.XlsxSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `xlsx-preview-look.test.tsx`'s model half: the sheet laid out the way the file says it looks. */
class XlsxLookTest {
    companion object {
        /** The shape `GET …/xlsx-sheet` answers for a small styled sheet. */
        fun sample() = XlsxSheet(
            sheets = listOf("Invoices", "Notes"),
            sheet = 0,
            rows = listOf(
                listOf("Quarterly summary", null, null, null),
                listOf("Invoice No.", "Customer", "Net", "Hidden"),
                listOf("INV-1001", "Acme Widgets Ltd", "1234.5", "x"),
                listOf("INV-1002", null, "-12.5", "y"),
                listOf("A long note that spills", null, null, null),
            ),
            columns = 4,
            truncatedRows = false,
            truncatedColumns = false,
            display = listOf(null, null, listOf(null, null, "£1,234.50"), listOf(null, null, "(12.50)"), null),
            styles = listOf(
                XlsxCellStyle(),
                XlsxCellStyle(bold = true, color = "#FFFFFF", fill = "#1F4E79", align = "center", wrap = true, borderBottom = "1px solid #BFBFBF"),
                XlsxCellStyle(align = "right"),
                XlsxCellStyle(align = "right", color = "#FF0000"),
                XlsxCellStyle(bold = true, fontSize = 16.0),
                XlsxCellStyle(borderTop = "1px solid #BFBFBF"),
            ),
            cellStyles = listOf(listOf(4), listOf(1, 1, 1, 1), listOf(0, 0, 2), listOf(5, 0, 3), null),
            baseFontSize = 11.0,
            colWidths = listOf(89.0, 196.0, 100.0, 0.0),
            defaultColWidth = 64.0,
            rowHeights = mapOf(0 to 37.0, 1 to 48.0),
            defaultRowHeight = 20.0,
            merges = listOf(listOf(0, 0, 0, 2)),
            gridlines = true,
        )
    }

    @Test
    fun `takes the file's widths and heights, scaled by zoom, and hides zero-width columns`() {
        val g = xlsxSheetGeometry(sample(), 1.0)
        assertEquals(listOf(89, 196, 100, 0), g.widths)
        assertEquals(listOf(0, 89, 285, 385), g.lefts)
        assertEquals(listOf(37, 48, 20, 20, 20), g.heights)
        assertEquals(listOf(0, 37, 85, 105, 125), g.tops)
        val zoomed = xlsxSheetGeometry(sample(), 1.5)
        assertEquals(listOf(134, 294, 150, 0), zoomed.widths)
        assertEquals(72, zoomed.heights[1])
    }

    @Test
    fun `sizes a column the file leaves unset to its shown text, not to a merged title`() {
        val data = sample().let { it.copy(colWidths = listOf(null, 196.0, null, 0.0), rows = it.rows.take(4)) }
        val g = xlsxSheetGeometry(data, 1.0)
        assertTrue(g.widths[0] < 120)
        assertTrue(g.widths[0] >= 64)
        assertTrue(g.widths[2] > Math.round("1234.5".length * 7.2 + 18))
    }

    @Test
    fun `an older server's answer still lays out`() {
        val old = XlsxSheet(listOf("S"), 0, listOf(listOf("a", "1")), 2, truncatedRows = false, truncatedColumns = false)
        val g = xlsxSheetGeometry(old, 1.0)
        assertEquals(listOf(28), g.heights)
        assertTrue(g.widths.all { it >= 64 })
        assertEquals("1", xlsxCellText(old, 0, 1))
    }

    @Test
    fun `shows the format's text where there is one`() {
        assertEquals("£1,234.50", xlsxCellText(sample(), 2, 2))
        assertEquals("Acme Widgets Ltd", xlsxCellText(sample(), 2, 1))
        assertEquals("", xlsxCellText(sample(), 3, 1))
    }

    @Test
    fun `indexes merges and keeps an anchor drawn while its area is on screen`() {
        val m = xlsxMergeIndex(listOf(listOf(0, 0, 1, 2)))
        assertEquals(1 to 2, m.anchors[xlsxCellKey(0, 0)])
        assertTrue(xlsxCellKey(1, 2) in m.covered)
        assertFalse(xlsxCellKey(0, 0) in m.covered)
        assertEquals(listOf(0), xlsxMergeAnchorsAbove(listOf(listOf(0, 0, 5, 1), listOf(7, 0, 9, 0)), 3))
        assertEquals(emptyList<Int>(), xlsxMergeAnchorsAbove(listOf(listOf(0, 0, 5, 1)), 6))
    }

    @Test
    fun `lets unwrapped left text spill over empty neighbours only`() {
        val d = sample()
        val m = xlsxMergeIndex(d.merges)
        val widths = xlsxSheetGeometry(d, 1.0).widths
        assertEquals(2, xlsxSpillColumns(d, 4, 0, m, widths))
        assertEquals(0, xlsxSpillColumns(d, 2, 0, m, widths))
        assertEquals(0, xlsxSpillColumns(d, 1, 0, m, widths))
    }

    @Test
    fun `draws a shared edge once`() {
        val d = sample()
        assertEquals("1px solid #BFBFBF", xlsxOwnBorders(d, 3, 0).top)
        val headerBelow = d.copy(cellStyles = listOf(listOf(4), listOf(1, 1, 1, 1), listOf(5, 0, 2), listOf(5, 0, 3), null))
        assertNull(xlsxOwnBorders(headerBelow, 2, 0).top)
    }

    @Test
    fun `scales fonts by the workbook's base size and zoom, and steps zoom within the stops`() {
        assertEquals(13.0, xlsxFontPx(XlsxCellStyle(), 11.0, 1.0), 0.0)
        assertEquals(18.9, xlsxFontPx(XlsxCellStyle(fontSize = 16.0), 11.0, 1.0), 0.0)
        assertEquals(26.0, xlsxFontPx(XlsxCellStyle(), 11.0, 2.0), 0.0)
        assertEquals(1.25, xlsxStepZoom(1.0, 1), 0.0)
        assertEquals(0.9, xlsxStepZoom(1.0, -1), 0.0)
        assertEquals(2.0, xlsxStepZoom(2.0, 1), 0.0)
        assertEquals(0.5, xlsxStepZoom(0.5, -1), 0.0)
    }

    @Test
    fun `keeps the popover inside the visible part of the grid on a phone`() {
        assertEquals(XlsxPopoverPlace(62, 64, 320), xlsxPopoverPlacement(300, 40, 20, 0, 390, 320))
        val narrow = xlsxPopoverPlacement(10, 0, 20, 0, 300, 320)
        assertEquals(284, narrow.width)
        assertEquals(8, narrow.left)
    }

    @Test
    fun `reads the server's CSS borders and colours`() {
        assertEquals(XlsxBorderSide(1, "solid", 0xFFBFBFBF), parseXlsxBorder("1px solid #BFBFBF"))
        assertEquals(XlsxBorderSide(3, "double", 0xFF000000), parseXlsxBorder("3px double"))
        assertNull(parseXlsxBorder(null))
        assertEquals(0xFF1F4E79, parseXlsxColor("#1F4E79"))
        assertNull(parseXlsxColor("red"))
    }
}
