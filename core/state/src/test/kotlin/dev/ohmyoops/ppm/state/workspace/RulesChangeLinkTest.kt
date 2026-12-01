package dev.ohmyoops.ppm.state.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The `/rules-change/<card id>` address a Telegram rules card links to (web a71637851). */
class RulesChangeLinkTest {
    @Test
    fun `a rules-change link names the card and nothing else`() {
        val id = "0b9d6c2e-6f1a-4c55-9a43-2f1e5d0c7a11"
        val link = parsePpmLink("ppm://host:8080/rules-change/$id")!!
        assertEquals(id, link.state.rulesChangeCardId)
        assertNull(link.state.cardFileId)
        assertEquals(id, parsePpmLink("ppm://host/rules-change/$id/")!!.state.rulesChangeCardId)
        // Not a card id: no viewer, and no project either.
        val bad = parsePpmLink("ppm://host/rules-change/../etc")!!
        assertNull(bad.state.rulesChangeCardId)
        assertNull(bad.state.projectName)
        assertNull(parsePpmLink("ppm://host/rules-change/$id/x")!!.state.rulesChangeCardId)
    }
}
