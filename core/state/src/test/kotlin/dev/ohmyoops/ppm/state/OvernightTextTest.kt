package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.OvernightLevelSet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Overnight's words (`overnight-client.ts`, `overnight-settings-section.tsx`, `outcome-card.tsx`). */
class OvernightTextTest {
    @Test fun `levels, who set one, and each night state`() {
        assertEquals(listOf("Off", "Manager decides", "No limits"), listOf("off", "manager_decides", "no_limits").map(::overnightAutonomyLabel))
        assertEquals("you (on Telegram)", overnightLevelSetBy(OvernightLevelSet("user", 1, "telegram")))
        assertEquals("you (on a card)", overnightLevelSetBy(OvernightLevelSet("user", 1, "ppm")))
        assertEquals("an AI chat", overnightLevelSetBy(OvernightLevelSet("ai", 1)))
        assertEquals("a request to Settings or the API", overnightLevelSetBy(OvernightLevelSet("request", 1)))
        assertEquals("Waiting for your answer", overnightNightState("awaiting"))
        assertEquals("odd", overnightNightState("odd"))
        assertTrue(overnightNightStoppable("armed"))
        assertFalse(overnightNightStoppable("done"))
        assertEquals("ssh, scp, rsync to other machines", overnightCategoryHint("remote_shell"))
        assertEquals("", overnightCategoryHint("new_one"))
    }

    @Test fun `times, lines and a report's pill`() {
        assertTrue(isOvernightTime("23:59"))
        assertFalse(isOvernightTime("24:00"))
        assertFalse(isOvernightTime("7:30"))
        assertEquals(listOf("a", "b"), overnightLines(" a \n\n b\n"))
        assertEquals("Waiting for you" to "need", overnightOutcomeLook("waiting"))
        assertEquals("Partly done" to "info", overnightOutcomeLook("partly"))
        assertEquals("Not done" to "fail", overnightOutcomeLook("not_done"))
        assertEquals("Done" to "ok", overnightOutcomeLook(null))
    }
}
