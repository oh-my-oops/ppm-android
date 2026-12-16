package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Overnight's wire shapes (ppm/162, ppm-rs `overnight-client.ts`). */
class OvernightWireTest {
    private fun parse(text: String) = WireJson.parse(text)

    private val settings = """{"enabled":true,"autonomy":"manager_decides","planAt":"21:00","cardAt":"21:30","answerBy":"23:00","startAt":"23:30",
        "wakeAt":"07:30","maxItems":3,"maxChildren":2,"providers":["claude"],"weeklyCap":40,"morningReserve":15,"fiveHourStop":80,
        "dangerous":{"off":["spend"],"extraCommands":["./deploy.sh"],"extraPaths":[],"managerCommands":[{"value":"make release","reason":"ships"}],"managerPaths":[]},
        "levelSet":{"by":"user","at":5,"via":"telegram"},"future":{"x":1}}"""

    @Test fun `settings read every field and keep what this app does not know on a save`() {
        val s = OvernightSettings.from(parse(settings))
        assertTrue(s.enabled)
        assertEquals("manager_decides", s.autonomy)
        assertEquals("07:30", s.wakeAt)
        assertEquals(80, s.fiveHourStop)
        assertEquals(listOf("spend"), s.dangerous.off)
        assertEquals(OvernightManagerEntry("make release", "ships"), s.dangerous.managerCommands.single())
        assertEquals(OvernightLevelSet("user", 5, "telegram"), s.levelSet)
        val edited = s.copy(autonomy = "no_limits", maxItems = 5, dangerous = s.dangerous.copy(off = emptyList(), managerCommands = emptyList()))
        val out = edited.toJson(confirm = "web")
        assertEquals("no_limits", out["autonomy"].string)
        assertEquals(5, out["maxItems"].int)
        assertEquals("web", out["confirm"].string)
        assertEquals(1, out["future"]["x"].int)
        assertEquals(listOf("claude"), out["providers"].array!!.map { it.string })
        assertTrue(out["dangerous"]["off"].array!!.isEmpty())
        assertTrue(out["dangerous"]["managerCommands"].array!!.isEmpty())
        assertNull(s.toJson()["confirm"])
    }

    @Test fun `a draft differs from what was saved only by the fields Settings edits`() {
        val s = OvernightSettings.from(parse(settings))
        assertFalse(s.copy(raw = JsonObject(emptyMap()), levelSet = null).differsFrom(s))
        assertTrue(s.copy(enabled = false).differsFrom(s))
        assertTrue(s.copy(dangerous = s.dangerous.copy(extraPaths = listOf("infra/"))).differsFrom(s))
    }

    @Test fun `the settings answer, its categories and a pending card`() {
        val r = OvernightSettingsResponse.from(parse("""{"project":"web","settings":$settings,"badge":"amber","latestWake":"08:00",
            "categories":[{"key":"push","label":"Push","on":true},{"key":"custom","label":"Yours","on":true}],"pendingCard":"c1","pending":{"cardId":"c2"}}"""))
        assertEquals("web", r.project)
        assertEquals("08:00", r.latestWake)
        assertEquals(listOf("push", "custom"), r.categories.map { it.key })
        assertEquals("c1", r.pendingCard)
        assertEquals("c2", r.pendingCardId)
        val plain = OvernightSettingsResponse.from(parse("""{"project":"web","settings":{},"categories":[]}"""))
        assertNull(plain.pendingCard)
        assertNull(plain.pendingCardId)
        assertEquals("off", plain.settings.autonomy)
    }

    @Test fun `a night keeps its items, what waited and what was done outside`() {
        val n = OvernightNight.from(parse("""{"id":"n1","project":"web","night":"2026-12-15","state":"done","autonomy":"off","badge":"grey",
            "startsAt":1,"wakeAt":2,"endReason":"budget","items":[{"id":"i1","slug":"a","title":"Fix login","why":"","state":"done","branch":"night/a","sessionId":"s","runs":1,"result":null}],
            "waiting":[{"id":3,"itemId":"i1","at":4,"kind":"refused","detail":{"call":"git push","branch":"night/a"}},{"id":4,"at":5,"kind":"refused","detail":{"call":"x","handled":true}}],
            "outbound":[{"id":5,"at":6,"kind":"outbound","detail":{"call":"curl slack"}}]}"""))!!
        assertEquals("budget", n.endReason)
        assertEquals("night/a", n.items.single().branch)
        assertEquals(listOf("git push" to false, "x" to true), n.waiting.map { it.call to it.handled })
        assertEquals("night/a", n.waiting.first().branch)
        assertEquals("curl slack", n.outbound.single().call)
        assertNull(OvernightNight.from(parse("""{"night":"x"}""")))
    }

    @Test fun `a card's overnight block`() {
        val p = CardPayload.from(parse("""{"overnight":{"nightId":"n1","night":"2026-12-15","autonomy":"off","badge":"grey","outcome":"partly","project":"web"}}"""))
        assertEquals(CardOvernight("n1", "2026-12-15", "off", "partly", "web"), p.overnight)
        assertNull(CardPayload.from(parse("""{}""")).overnight)
    }
}
