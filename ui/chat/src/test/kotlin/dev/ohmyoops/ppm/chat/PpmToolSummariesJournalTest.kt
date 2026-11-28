package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `journal-tool-cards.test.ts` and `ppm-tool-summaries-manager-specs.test.ts`, case by case. */
class PpmToolSummariesJournalTest {
    private fun out(text: String) = buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", text) }) }.toString()

    private fun summary(name: String, input: String, output: String? = null, isError: Boolean = false) =
        ppmToolSummary(name, WireJson.parse(input), output, isError)

    private fun tabs(tool: String) = "mcp__ppm-tabs__$tool"
    private fun sessions(tool: String) = "mcp__ppm-sessions__$tool"

    @Test
    fun `journal_append - the kind and the line, then the page it went on`() {
        val input = """{"text":"Fixed the login redirect","kind":"done"}"""
        assertEquals(PpmToolSummary("Add to journal", "Done · Fixed the login redirect"), summary(tabs("journal_append"), input))
        assertEquals(
            PpmToolSummary("Added to journal", "Done · Fixed the login redirect", journal = PpmToolJournalLink("2026-11-27", "demo")),
            summary(tabs("journal_append"), input, out("Added to demo's journal for 2026-11-27:\n- 14:05 · **Xong** · Fixed")),
        )
        val codex = summary("ppm_tabs:journal_append", """{"server":"ppm_tabs","tool":"journal_append","arguments":$input}""")
        assertEquals("Add to journal", codex?.label)
        assertEquals("Done · Fixed the login redirect", codex?.detail)
        assertEquals(
            PpmToolSummary("Add to journal", "Done · Fixed the login redirect"),
            summary(tabs("journal_append"), input, out("This chat already added 20 lines"), isError = true),
        )
    }

    @Test
    fun `journal_read - the days asked and how many pages came back`() {
        val text = "note\n\n## demo · 2026-11-26 (revision 2)\n```markdown\nx\n```\n\n## demo · 2026-11-27\n(nothing written)"
        assertEquals(
            PpmToolSummary("Read journal", "2026-11-21 → 2026-11-27", badge = "1 page"),
            summary(tabs("journal_read"), """{"from":"2026-11-21","to":"2026-11-27"}""", out(text)),
        )
        assertEquals(
            PpmToolSummary("Read journal", "2026-11-27", badge = "nothing written", journal = PpmToolJournalLink("2026-11-27", null)),
            summary(tabs("journal_read"), """{"day":"2026-11-27"}""", out("note\n\n## demo · 2026-11-27\n(nothing written)")),
        )
        assertEquals(PpmToolSummary("Read journal", "all projects · today"), summary(tabs("journal_read"), """{"project":"all"}"""))
    }

    @Test
    fun `journal_write_section - the section and day, and the page`() {
        val input = """{"section":"Suggestions","text":"- batch reviews","day":"yesterday"}"""
        assertEquals(PpmToolSummary("Write journal section", "“Suggestions” · yesterday"), summary(tabs("journal_write_section"), input))
        assertEquals(
            PpmToolSummary("Wrote journal section", "“Suggestions” · 2026-11-26", journal = PpmToolJournalLink("2026-11-26", "demo")),
            summary(tabs("journal_write_section"), input, out("Wrote the \"Suggestions\" section of demo's journal for 2026-11-26 (revision 4).")),
        )
        assertEquals(
            PpmToolSummary("Write journal section", "“Weekly review” · emptied"),
            summary(tabs("journal_write_section"), """{"section":"Weekly review","text":""}""", out("`day` must be…"), isError = true),
        )
    }

    @Test
    fun `work_stats - the range, task trouble and how many chats`() {
        val answer = """{"project":"demo","from":"2026-11-20","to":"2026-11-27",
            "chats":{"chats":[{"sessionId":"a"},{"sessionId":"b"}],"more":3},
            "tasks":{"enabled":true,"overdue":[{}],"stuck":[{},{}],"waiting":[],"reopened":[]}}"""
        assertEquals(
            PpmToolSummary("Read work stats", "2026-11-20 → 2026-11-27 · 1 overdue · 2 stuck", badge = "5 chats"),
            summary(tabs("work_stats"), """{"from":"2026-11-20"}""", out(answer)),
        )
        assertEquals(PpmToolSummary("Get work stats", "yesterday"), summary(tabs("work_stats"), """{"day":"yesterday"}"""))
        // Unexpected output: still a line from the input, never "null".
        assertEquals(PpmToolSummary("Read work stats", "today"), summary(tabs("work_stats"), "{}", out("not json")))
    }

    @Test
    fun `draws every journal tool with the journal chip`() {
        for (tool in listOf("journal_append", "journal_read", "journal_write_section", "work_stats")) {
            assertEquals(PpmToolIcon.JOURNAL, ppmToolIcon(tabs(tool)))
            assertEquals(PpmToolIcon.JOURNAL, ppmToolIcon("ppm_tabs:$tool"))
        }
    }

    @Test
    fun `manager_spec_status - specs counted, waiting ones named`() {
        val text = "You manage this project's specs for the user.\n" +
            """{"project":"ppm","specs":[{"slug":"a","waitingForReview":"design"},{"slug":"b","waitingForReview":null}]}"""
        val s = summary(sessions("manager_spec_status"), "{}", out(text))!!
        assertEquals("Read specs", s.label)
        assertEquals("2 specs · 1 waiting", s.badge)
        assertEquals(PpmToolIcon.SPEC, ppmToolIcon(sessions("manager_spec_status")))
        val one = summary(
            "ppm_sessions:manager_spec_status",
            """{"server":"ppm_sessions","tool":"manager_spec_status","arguments":{"slug":"login"}}""",
            out("ok\n" + """{"spec":{"slug":"login","title":"Login form","waitingForReview":"tasks"}}"""),
        )!!
        assertEquals("Login form · tasks waiting", one.detail)
    }

    @Test
    fun `manager_spec_review names the decision, with the reason`() {
        val s = summary(sessions("manager_spec_review"), """{"slug":"login","phase":"design","decision":"approve","reason":"Matches the agreed scope"}""", out("Approved design.md"))!!
        assertEquals("Approved spec document", s.label)
        assertEquals("login · design · Matches the agreed scope", s.detail)
        val left = summary(sessions("manager_spec_review"), """{"slug":"login","phase":"drawing","decision":"leave_to_user","reason":"x"}""")!!
        assertEquals("Leave spec to you", left.label)
        assertTrue(left.detail!!.contains("UI drawing"))
    }

    @Test
    fun `a refused manager_spec call shows the refusal's first line`() {
        val s = summary(
            sessions("manager_spec_task"),
            """{"slug":"login","task":"3","action":"reset","reason":"r"}""",
            out("Only this project's manager chat can manage its specs for the user. Ask the user, or the manager chat, instead."),
            isError = true,
        )!!
        assertEquals("Reset spec task", s.label)
        assertTrue(s.detail!!.startsWith("Only this project's manager chat"))
    }

    @Test
    fun `manager_spec_run - a Run all without confirm is a preview`() {
        val preview = summary(sessions("manager_spec_run"), """{"slug":"login","action":"run_all","reason":"go"}""", out("Run all would open 3 chats"))!!
        assertEquals("Previewed Run all", preview.label)
        assertEquals("preview", preview.badge)
        assertEquals("login · spec chat · go", preview.detail)
        val started = summary(sessions("manager_spec_run"), """{"slug":"login","action":"run_all","mode":"sessions","confirm":true,"reason":"go"}""", out("Started"))!!
        assertEquals("Started Run all", started.label)
        assertNull(started.badge)
        assertTrue(started.detail!!.contains("task chats"))
        assertEquals("Stopped spec run", summary(sessions("manager_spec_run"), """{"slug":"login","action":"stop","reason":"r"}""", out("Stopped"))!!.label)
    }

    @Test
    fun `manager_spec_setup links the chat it attached`() {
        val s = summary(sessions("manager_spec_setup"), """{"action":"attach","slug":"login","session_id":"abc","reason":"r"}""", out("ok"))!!
        assertEquals("Attached chat to spec", s.label)
        assertEquals(PpmToolSessionLink("abc"), s.session)
        val create = summary(sessions("manager_spec_setup"), """{"action":"create","title":"New thing","reason":"r"}""")!!
        assertEquals("Create spec", create.label)
        assertEquals("“New thing” · r", create.detail)
    }

    @Test
    fun `never says null on odd input or output`() {
        val tools = listOf("manager_spec_status", "manager_spec_review", "manager_spec_task", "manager_spec_run", "manager_spec_setup")
        for (t in tools) {
            for (output in listOf(null, out(""), out("{not json"), "garbage")) {
                val s = summary(sessions(t), """{"slug":5,"reason":null,"action":[]}""", output, isError = output == "garbage")!!
                assertFalse(s.toString(), listOf(s.label, s.detail, s.badge).any { it?.contains("null") == true })
                assertTrue(s.label.isNotEmpty())
            }
        }
        for (t in listOf("journal_append", "journal_read", "journal_write_section", "work_stats")) {
            val s = summary(tabs(t), """{"text":5,"kind":[],"day":null}""", out("{not json"))!!
            assertFalse(s.toString(), listOf(s.label, s.detail, s.badge).any { it?.contains("null") == true })
        }
    }
}
