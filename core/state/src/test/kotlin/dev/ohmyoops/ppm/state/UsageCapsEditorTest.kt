package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.protocol.UsageCaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The caps form (ppm/236): what it opens with, what it refuses, and the patch it sends. */
class UsageCapsEditorTest {
    private val windows = listOf(CapWindow.Session, CapWindow.Weekly, CapWindow.DailyWeek, CapWindow.Daily5h)
    private val weekly90 = UsageCaps(mapOf(CapWindow.Weekly to 90))

    private fun texts(caps: UsageCaps?, vararg edits: Pair<CapWindow, String>) = UsageCapsEditor.initialTexts(caps, windows) + edits
    private fun changes(caps: UsageCaps?, vararg edits: Pair<CapWindow, String>) = UsageCapsEditor.changes(caps, windows, texts(caps, *edits))

    @Test fun `the form opens on the cap in force, 100 for none and empty for a 5-hour per day cap that is off`() {
        val opened = texts(weekly90)
        assertEquals("100", opened.getValue(CapWindow.Session))
        assertEquals("90", opened.getValue(CapWindow.Weekly))
        assertEquals("100", opened.getValue(CapWindow.DailyWeek))
        assertEquals("", opened.getValue(CapWindow.Daily5h))
        assertEquals("100", texts(UsageCaps(mapOf(CapWindow.Daily5h to 100))).getValue(CapWindow.Daily5h))
    }

    @Test fun `only a changed window is sent`() {
        assertEquals(mapOf(CapWindow.Session to 80), changes(weekly90, CapWindow.Session to "80"))
        assertEquals(emptyMap<CapWindow, Int?>(), changes(weekly90))
    }

    @Test fun `the same number written another way is no change`() {
        assertTrue(changes(weekly90, CapWindow.Weekly to "090").isEmpty())
        assertTrue(changes(weekly90, CapWindow.Weekly to " 90 ").isEmpty())
        assertTrue(changes(null, CapWindow.Session to "100").isEmpty())
    }

    @Test fun `No cap on a window that had one sends 100, and on 5-hour per day sends null`() {
        assertEquals(mapOf(CapWindow.Weekly to 100), changes(weekly90, CapWindow.Weekly to "100"))
        val daily = UsageCaps(mapOf(CapWindow.Daily5h to 150))
        assertEquals(linkedMapOf<CapWindow, Int?>(CapWindow.Daily5h to null), changes(daily, CapWindow.Daily5h to ""))
        assertTrue(changes(null, CapWindow.Daily5h to "").isEmpty())
    }

    @Test fun `5-hour per day at 100 is a real cap and is sent`() {
        assertEquals(mapOf(CapWindow.Daily5h to 100), changes(null, CapWindow.Daily5h to "100"))
    }

    @Test fun `the patch keeps the windows' order and names no window that did not change`() {
        val patch = changes(weekly90, CapWindow.Daily5h to "300", CapWindow.Session to "95", CapWindow.Weekly to "85")
        assertEquals(listOf(CapWindow.Session, CapWindow.Weekly, CapWindow.Daily5h), patch.keys.toList())
    }

    @Test fun `a number is trimmed, then must be ASCII digits only`() {
        for (good in listOf("7", " 7 ", "080", "0000000080", "100")) assertEquals(good, "", UsageCapsEditor.inputError(good, CapWindow.Weekly))
        for (bad in listOf("", "  ", "+5", "-1", "5.0", "5,0", "1e2", "0", "00", "101", "9999", "٣", "٣٣", "5 5", "abc")) {
            assertEquals(bad, "Enter a whole number from 1 to 100", UsageCapsEditor.inputError(bad, CapWindow.Weekly))
        }
    }

    @Test fun `080 is 80 and 1 to 100 is the range`() {
        assertEquals(80, UsageCapsEditor.parse("080", CapWindow.Session))
        assertEquals(7, UsageCapsEditor.parse(" 7 ", CapWindow.Session))
        assertEquals("", UsageCapsEditor.inputError("1", CapWindow.Session))
        assertEquals("", UsageCapsEditor.inputError("100", CapWindow.Session))
        assertFalse(UsageCapsEditor.inputError("101", CapWindow.Session).isEmpty())
    }

    @Test fun `a number past the Int range is refused, not wrapped into a valid one`() {
        for (huge in listOf("2147483648", "4294967297", "99999999999999999999", "00000000000000000000000000001000000")) {
            val window = CapWindow.Daily5h
            // "…1000000" is a million, not a thousand: its leading zeros do not make it small.
            assertEquals(huge, "Enter a whole number from 1 to 1000", UsageCapsEditor.inputError(huge, window))
        }
        assertEquals("", UsageCapsEditor.inputError("0000000000000000000000000000001000", CapWindow.Daily5h))
    }

    @Test fun `5-hour per day goes to 1000 and may be left empty, every other window may not`() {
        assertEquals("", UsageCapsEditor.inputError("1000", CapWindow.Daily5h))
        assertEquals("Enter a whole number from 1 to 1000", UsageCapsEditor.inputError("1001", CapWindow.Daily5h))
        assertEquals("", UsageCapsEditor.inputError("", CapWindow.Daily5h))
        assertNull(UsageCapsEditor.parse("  ", CapWindow.Daily5h))
        assertFalse(UsageCapsEditor.inputError("", CapWindow.DailyWeek).isEmpty())
    }

    @Test fun `the form is valid only when every window is`() {
        assertTrue(UsageCapsEditor.isValid(texts(weekly90), windows))
        assertFalse(UsageCapsEditor.isValid(texts(weekly90, CapWindow.Session to "x"), windows))
    }

    @Test fun `presets are the web's, with No cap as an empty field only for 5-hour per day`() {
        assertEquals(listOf("80%", "90%", "95%", "No cap"), UsageCapsEditor.presets(CapWindow.Weekly).map { it.label })
        assertEquals("100", UsageCapsEditor.presets(CapWindow.Weekly).last().text)
        assertEquals(listOf("10", "20", "30", "100"), UsageCapsEditor.presets(CapWindow.DailyWeek).map { it.text })
        assertEquals(listOf("100", "200", "300", ""), UsageCapsEditor.presets(CapWindow.Daily5h).map { it.text })
    }

    @Test fun `a cap out of range in the record is read as none, as the web does`() {
        val odd = UsageCaps(mapOf(CapWindow.Weekly to 0, CapWindow.Session to 250, CapWindow.Daily5h to 1500))
        val opened = texts(odd)
        assertEquals("100", opened.getValue(CapWindow.Weekly))
        assertEquals("100", opened.getValue(CapWindow.Session))
        assertEquals("", opened.getValue(CapWindow.Daily5h))
    }
}
