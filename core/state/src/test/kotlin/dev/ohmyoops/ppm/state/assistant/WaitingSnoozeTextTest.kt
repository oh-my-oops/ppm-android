package dev.ohmyoops.ppm.state.assistant

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class WaitingSnoozeTextTest {
    private fun at(iso: String) = Instant.parse(iso).toEpochMilli()
    private val now = at("2026-12-24T15:30:00Z")

    @Test
    fun `says when a snoozed card comes back, in the user's zone`() {
        assertEquals("back at 16:30 today", snoozeBackText(at("2026-12-24T16:30:00Z"), now, "Europe/London"))
        assertEquals("back tomorrow at 09:00", snoozeBackText(at("2026-12-25T09:00:00Z"), now, "Europe/London"))
        assertEquals("back Mon 28 Dec 09:00", snoozeBackText(at("2026-12-28T09:00:00Z"), now, "Europe/London"))
        assertEquals("back at 23:30 today", snoozeBackText(at("2026-12-24T16:30:00Z"), now, "Asia/Ho_Chi_Minh"))
    }

    @Test
    fun `the toast reads as web's, without the at after tomorrow`() {
        assertEquals("Snoozed until tomorrow 09:00", snoozedToastText(at("2026-12-25T09:00:00Z"), now, "Europe/London"))
        assertEquals("Snoozed until 16:30 today", snoozedToastText(at("2026-12-24T16:30:00Z"), now, "Europe/London"))
        assertEquals("Snoozed until Mon 28 Dec 09:00", snoozedToastText(at("2026-12-28T09:00:00Z"), now, "Europe/London"))
    }

    @Test
    fun `a zone it does not know falls back to the device's`() {
        val until = at("2026-12-28T09:00:00Z")
        assertEquals(snoozeBackText(until, now, null), snoozeBackText(until, now, "No/Where"))
    }
}
