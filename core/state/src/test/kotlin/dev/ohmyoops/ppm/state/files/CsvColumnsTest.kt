package dev.ohmyoops.ppm.state.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `csv-preview-columns.test.ts`: columns sized to their content, number columns told apart. */
class CsvColumnsTest {
    private val measure: (String) -> Double = { it.length * 7.0 }

    @Test
    fun `fits the widest header or value, plus padding, held between the limits`() {
        val widths = CsvColumns.widths(
            listOf("Id", "Customer name", "Notes"),
            listOf(listOf("1", "Acme Widgets Ltd", "x".repeat(200)), listOf("2", "Bo", "short")),
            measure,
        )
        assertEquals(CsvColumns.MIN_WIDTH, widths[0])
        assertEquals("Acme Widgets Ltd".length * 7 + 18, widths[1])
        assertEquals(CsvColumns.MAX_WIDTH, widths[2])
    }

    @Test
    fun `counts the sort arrow, the widest line of a multi-line value, and names blank headers`() {
        assertEquals(12 * 7 + 16 + 18, CsvColumns.widths(listOf("Total amount"), listOf(listOf("1")), measure)[0])
        assertEquals("much longer line two".length * 7 + 18, CsvColumns.widths(listOf("A"), listOf(listOf("line one\nmuch longer line two")), measure)[0])
        assertEquals("Column 1".length * 7 + 16 + 18, CsvColumns.widths(listOf(""), emptyList(), measure)[0])
    }

    @Test
    fun `guesses proportional widths without measuring`() {
        assertTrue(CsvColumns.estimateTextWidth("iiii") < CsvColumns.estimateTextWidth("MMMM"))
        assertEquals(28.0, CsvColumns.estimateTextWidth("1234"), 0.0)
        assertEquals(24.0, CsvColumns.estimateTextWidth("漢字"), 0.0)
    }

    @Test
    fun `a column is numeric only when every non-empty value reads as a number`() {
        val rows = listOf(
            listOf("INV-1", "1,234.50", "12%", "", "(12.00)"),
            listOf("INV-2", "-26.6", "5%", "", "£26.60"),
            listOf("INV-3", "", "n/a", "", "1.2e5"),
        )
        assertEquals(listOf(false, true, false, false, true), CsvColumns.numeric(5, rows))
    }

    @Test
    fun `reads common number shapes and refuses look-alikes`() {
        for (v in listOf("0", "-1", "+3.5", "1,234,567", ".5", "50%", "$1,000.00", "(1,234)", "1e-3")) assertTrue(v, CsvColumns.looksNumeric(v))
        for (v in listOf("2026-08-05", "12:30", "1.2.3", "abc", "-", "1,23", "INV-1")) assertFalse(v, CsvColumns.looksNumeric(v))
    }
}
