package dev.ohmyoops.ppm.state.org

import dev.ohmyoops.ppm.client.ORG_RULES_MERGED_MAX_BYTES
import dev.ohmyoops.ppm.client.OrgRuleScope
import dev.ohmyoops.ppm.client.OrgRulesHeldChange
import dev.ohmyoops.ppm.client.OrgRulesHistoryEntry
import dev.ohmyoops.ppm.client.orgRulesLayerMaxBytes
import dev.ohmyoops.ppm.client.OrgRulesLastChange
import dev.ohmyoops.ppm.client.OrgRulesLayerView
import dev.ohmyoops.ppm.client.OrgRulesReceivers
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

/** The Rules screen's line helpers (`org-rules-lines.test.ts`) and what else it works out off the composables. */
class OrgRulesLinesTest {
    private fun layer(kind: String, id: String, approved: String, added: List<String> = emptyList(), held: OrgRulesHeldChange? = null, last: OrgRulesLastChange? = null) =
        OrgRulesLayerView(OrgRuleScope(kind, id), kind, "who", "edit", approved, added, (listOf(approved) + added).joinToString("\n"), 0, 0, held, last)

    @Test
    fun `rule lines drop blanks and headings`() {
        assertEquals(listOf("- a", "  - b"), ruleLinesOf("# Title\n\n- a\n  - b\n## Sub\n"))
        assertEquals(2, countRuleLines("# T\r\n- a\r\n- b"))
        assertEquals(0, countRuleLines(null))
    }

    @Test
    fun `a save lists what it adds and removes against the text in force`() {
        assertEquals(EditedLines(listOf("- d"), listOf("- b")), editedLines("- a\n- b\n- c", "- a\n- c\n- d"))
    }

    @Test
    fun `spacing and moved lines are no change`() {
        assertTrue(editedLines("- a\n- b", "-   b\n- a  ").isEmpty)
    }

    @Test
    fun `a repeated line counts once per copy`() {
        assertEquals(EditedLines(listOf("- a"), emptyList()), editedLines("- a", "- a\n- a"))
        assertEquals(EditedLines(emptyList(), listOf("- a")), editedLines("- a\n- a", "- a"))
    }

    @Test
    fun `the same text and a headings-only change are none`() {
        assertTrue(editedLines("- a", "- a").isEmpty)
        assertTrue(editedLines("# One\n- a", "# Two\n- a").isEmpty)
    }

    @Test
    fun `sizes are worded the way the limits are`() {
        assertEquals("4.0 KB", kilobytes(4096))
        assertEquals("1.5 KB", kilobytes(1536))
        assertEquals(3 + 2 + 4 + 1, utf8Size("€é😀a"))
        assertEquals("1.0 KB of 4.0 KB", layerSizeLine(1024, false))
        assertEquals("5.0 KB of 4.0 KB: too long, shorten it to save", layerSizeLine(5120, true))
    }

    @Test
    fun `a layer may not grow past 4 KB, but one already over may be shortened`() {
        val big = "x".repeat(5000)
        assertTrue(measureLayerEdit("", big).over)
        assertFalse(measureLayerEdit(big, big.dropLast(10)).over)
        assertTrue(measureLayerEdit(big, "$big y").over)
        assertTrue(measureLayerEdit("- a", "- a").unchanged)
        assertEquals(listOf("- b"), measureLayerEdit("- a", "- a\n- b").edited.added)
    }

    @Test
    fun `the project layer holds 16 KB, every other layer 4 KB`() {
        // 71c9c5b19: the project layer is also .ppm/manager.md, which allowed 16 KB.
        assertEquals(16 * 1024, orgRulesLayerMaxBytes("project"))
        assertEquals(4 * 1024, orgRulesLayerMaxBytes("dept"))
        assertEquals(32 * 1024, ORG_RULES_MERGED_MAX_BYTES)
        val text = "x".repeat(10_000)
        assertFalse(measureLayerEdit("", text, "project").over)
        assertTrue(measureLayerEdit("", text, "self").over)
        assertTrue(measureLayerEdit("", "x".repeat(16 * 1024 + 1), "project").over)
        assertEquals("1.0 KB of 16.0 KB", layerSizeLine(1024, false, "project"))
        assertEquals("1.0 KB of 4.0 KB", layerSizeLine(1024, false, "global"))
    }

    @Test
    fun `history offers Restore only for a version that was in force and differs from now`() {
        // 4723ff6d5: an AI's change is in force at once; History's Restore is how it is undone.
        fun entry(change: String, text: String) = OrgRulesHistoryEntry(1, OrgRuleScope("self", "s"), text, change, "user", 0)
        assertTrue(canRestore(entry("ai_added", "- a"), "- a\n- b"))
        assertTrue(canRestore(entry("user_edit", ""), "- a"))
        assertFalse(canRestore(entry("user_edit", "- a\n"), "- a"))
        assertFalse(canRestore(entry("ai_proposed", "- c"), "- a"))
        assertFalse(canRestore(entry("declined", "- c"), "- a"))
        assertFalse(canRestore(entry("approved", "- c"), null))
        assertEquals("Changed by an AI", changeLabel("ai_added"))
    }

    @Test
    fun `measuring a full 16 KB text stays quick`() {
        val text = (1..400).joinToString("\n") { "- rule number $it is about something" }
        val edited = text.replace("rule number 7 ", "rule number seven ")
        val start = System.nanoTime()
        repeat(20) { measureLayerEdit(text, edited) }
        val perCall = (System.nanoTime() - start) / 20 / 1_000_000.0
        assertTrue("took $perCall ms", perCall < 50)
        assertEquals(1, measureLayerEdit(text, edited).edited.added.size)
    }

    @Test
    fun `line numbers run across layers and skip headings`() {
        val sections = mergedSections(
            listOf(
                layer("global", "*", "# G\n- g1\n\n- g2"),
                layer("project", "/p", "", added = listOf("- p1")),
                layer("self", "s1", "- s1"),
            ),
        )
        assertEquals(listOf(null, 1, 2), sections[0].rows.map { it.number })
        assertTrue(sections[0].rows[0].heading)
        assertEquals("G", headingText(sections[0].rows[0].text))
        assertEquals(listOf(3), sections[1].rows.map { it.number })
        assertTrue(sections[1].rows.single().added)
        assertEquals(listOf(4), sections[2].rows.map { it.number })
    }

    @Test
    fun `who receives a layer is said in words`() {
        assertEquals("No chat receives this layer yet.", receiversLine(OrgRulesReceivers(0, 0, emptyList())))
        assertEquals("1 agent and 2 child chats receive this layer.", receiversLine(OrgRulesReceivers(1, 2, emptyList())))
        assertTrue(layerSaveNote(OrgRuleScope("project", "/p"), OrgRulesReceivers(0, 0, emptyList())).endsWith("The project's rules file is kept in step."))
    }

    @Test
    fun `a held change says when it removes lines`() {
        val held = layer("self", "s1", "- a", held = OrgRulesHeldChange("h", "", emptyList(), listOf("- a")))
        assertEquals("A change to “self” is waiting on you: it removes lines", heldTitle(held))
        val adds = layer("self", "s1", "- a", held = OrgRulesHeldChange("h", "", listOf("- b"), emptyList()))
        assertEquals("A change to “self” is waiting on you", heldTitle(adds))
    }

    @Test
    fun `history words, time and the newest change`() {
        assertEquals("Change kept out", changeLabel("declined"))
        assertEquals("Something new", changeLabel("something_new"))
        assertEquals("you", actorName("user"))
        assertEquals("PPM", actorName("ppm"))
        val day = 1_700_000_000_000L
        assertEquals("22:13", shortTime(day, day + 60_000, ZoneOffset.UTC))
        assertEquals("14 Nov 22:13", shortTime(day, day + 2 * 86_400_000L, ZoneOffset.UTC))
        val layers = listOf(layer("global", "*", "", last = OrgRulesLastChange(5, "user", "user_edit")), layer("self", "s", "", last = OrgRulesLastChange(9, "ppm", "imported")))
        assertEquals(9L, lastChangeOf(layers)?.at)
        assertEquals(OrgRuleScope("global", "*"), historyScopeOf(null, layers))
        assertEquals(OrgRuleScope("project", "/p"), historyScopeOf(null, layers + layer("project", "/p", "")))
        assertEquals(OrgRuleScope("self", "s"), historyScopeOf(OrgRuleScope("self", "s"), layers))
        assertNull(historyScopeOf(null, emptyList()))
    }

    @Test
    fun `the tab's request is read back out of its metadata, ignoring what is not a layer`() {
        val request = OrgRulesRequest("s1", "ppm", OrgRuleScope("project", "/p"), 7)
        assertEquals(request, orgRulesRequestOf(request.toMetadataObject()))
        val odd = buildJsonObject {
            put("sessionId", 4)
            put("layer", buildJsonObject { put("kind", "project") })
        }
        assertEquals(OrgRulesRequest(), orgRulesRequestOf(odd))
        assertEquals(OrgRulesRequest(), orgRulesRequestOf(null))
        // Every key is written, so a key the new request does not name is cleared.
        assertEquals(listOf("sessionId", "project", "layer", "orgRulesRequest"), OrgRulesRequest(project = "x").toMetadata().map { it.first })
        assertEquals(JsonPrimitive("x"), OrgRulesRequest(project = "x").toMetadata()[1].second)
        assertEquals(JsonObject(mapOf("project" to JsonPrimitive("x"))), OrgRulesRequest(project = "x").toMetadataObject())
    }

    @Test
    fun `a layer named alone is shown inside the selected project's view`() {
        assertEquals("s1" to null, mergedQueryOf(OrgRulesRequest(sessionId = "s1", project = "p"), "q"))
        assertEquals(null to "p", mergedQueryOf(OrgRulesRequest(project = "p"), "q"))
        assertEquals(null to "q", mergedQueryOf(OrgRulesRequest(layer = OrgRuleScope.GLOBAL), "q"))
        assertNull(mergedQueryOf(OrgRulesRequest(layer = OrgRuleScope.GLOBAL), null))
    }
}
