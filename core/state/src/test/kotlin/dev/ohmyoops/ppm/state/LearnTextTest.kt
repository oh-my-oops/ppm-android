package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.LearnItem
import dev.ohmyoops.ppm.protocol.LedgerEntry
import dev.ohmyoops.ppm.protocol.RunOutcome
import dev.ohmyoops.ppm.protocol.RunSummary
import dev.ohmyoops.ppm.protocol.SessionLessons
import dev.ohmyoops.ppm.protocol.TurnStop
import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Learning's words (`run-outcome.ts`, `learn-items.ts`, `learn-ledger.ts`, `learn-api.ts`), and the run line on a chat. */
class LearnTextTest {
    private fun outcome(grade: String, extra: String = "") =
        RunOutcome.from(WireJson.parse("""{"id":1,"sessionId":"s","project":"web","startedAt":100,"endedAt":200,"grade":"$grade"$extra}"""))!!

    private fun item(json: String) = LearnItem.from(WireJson.parse(json))!!

    private fun ledger(json: String) = LedgerEntry.from(WireJson.parse(json))!!

    @Test fun `a run reads its grade and reasons, most telling first`() {
        val o = outcome("rough", ""","subtype":"error_max_turns","corrected":true,"approvalsDenied":2,"toolErrors":1,"errors":3,"spec":{"verdict":"thorough:empty"}""")
        assertEquals(
            "Rough run · hit the turn limit · you corrected it · 2 approvals denied · 1 tool error · 3 errors · thorough check: tests found none",
            describeRunOutcome(o),
        )
        assertEquals("Failed run · the provider stopped mid-turn", describeRunOutcome(outcome("failed", ""","endKind":"no_done"""")))
        assertEquals("Stopped", describeRunOutcome(outcome("cancelled")))
    }

    @Test fun `only a rough or failed run shows a line, and a stop of its own covers it`() {
        assertTrue(showsRunLine(outcome("rough")))
        assertTrue(showsRunLine(outcome("failed")))
        assertFalse(showsRunLine(outcome("clean")))
        assertFalse(showsRunLine(null))
        assertTrue(stopCoversRun(TurnStop(message = "x", at = 150), outcome("rough")))
        assertFalse(stopCoversRun(TurnStop(message = "x", at = 50), outcome("rough")))
        assertFalse(stopCoversRun(null, outcome("rough")))
    }

    @Test fun `totals leave stopped runs out of the shares`() {
        val s = RunSummary.from(WireJson.parse("""{"totals":{"runs":5,"clean":2,"rough":1,"failed":1,"cancelled":1,"corrections":2},"costPerClosedTask":0.5}"""))
        assertEquals(
            listOf("Clean 50%", "Rough 25%", "Failed 25%", "Corrections 2", "Avg cost per closed task $0.50 (API-equivalent on a subscription)"),
            describeTotals(s),
        )
        assertEquals("Clean –", describeTotals(RunSummary.from(WireJson.parse("{}"))).first())
    }

    @Test fun `the chat line says what was learned or suggested`() {
        assertNull(sessionLessonsText(null))
        assertNull(sessionLessonsText(SessionLessons(0, emptyList(), emptyList())))
        assertEquals("PPM suggested 1 lesson", sessionLessonsText(SessionLessons(1, emptyList(), emptyList())))
        assertEquals("PPM suggested 3 lessons", sessionLessonsText(SessionLessons(3, emptyList(), emptyList())))
        val learned = List(2) { SessionLessons.SessionLearned(it.toLong(), "i", "Run tests first", "memory", true) }
        assertEquals("PPM learned: Run tests first (+1 more)", sessionLessonsText(SessionLessons(5, emptyList(), learned)))
    }

    @Test fun `a proposal is saved where it can go`() {
        assertEquals(listOf("memory", "agent_rules"), proposalTargets(item("""{"id":"a","project":"p","target":"agent_rules","status":"proposed"}""")))
        assertEquals(listOf("skill", "memory"), proposalTargets(item("""{"id":"a","project":"p","target":"memory","status":"proposed","skillPath":"/s"}""")))
        assertEquals(listOf("project_rules"), proposalTargets(item("""{"id":"a","project":"p","target":"project_rules","status":"proposed","replaces":"b"}""")))
        assertEquals(listOf("skill"), proposalTargets(item("""{"id":"a","project":"p","target":"skill","status":"proposed","patchOld":"x"}""")))
        assertEquals("Skill: deploy", lessonTargetLabel("skill", "deploy"))
        assertEquals("The skill", lessonTargetLabel("skill"))
        assertEquals("Project rules", lessonTargetLabel("project_rules"))
    }

    @Test fun `the lists split by status and a rules lesson with a base revision is held`() {
        val items = listOf("proposed", "blocked", "adopted", "retired", "rejected").map { item("""{"id":"$it","project":"p","target":"memory","status":"$it"}""") }
        val lists = lessonLists(items)
        assertEquals(listOf("proposed", "blocked"), lists.proposals.map { it.id })
        assertEquals(listOf("adopted"), lists.learned.map { it.id })
        assertEquals(listOf("retired"), lists.removed.map { it.id })
        assertTrue(isHeld(item("""{"id":"a","project":"p","target":"agent_rules","status":"proposed","baseRevision":"r"}""")))
        assertFalse(isHeld(item("""{"id":"a","project":"p","target":"memory","status":"proposed","baseRevision":"r"}""")))
    }

    @Test fun `a ledger entry reads as one line and its diff`() {
        assertEquals("PPM saved it to Memory", ledgerHeadline(ledger("""{"id":1,"by":"auto","action":"saved","place":"memory"}""")))
        assertEquals("Rules change approved: Project rules", ledgerHeadline(ledger("""{"id":1,"action":"saved","place":"project_rules"}""")))
        assertEquals(
            "Archived from Skill: deploy (unused 30 days)",
            ledgerHeadline(ledger("""{"id":1,"action":"archived","place":"skill","before":{"file":"/r/.claude/skills/deploy/SKILL.md"}}""")),
        )
        assertEquals("Brought back to Memory", ledgerHeadline(ledger("""{"id":1,"action":"restored","place":"memory"}""")))
        assertEquals("old" to "new", ledgerDiff(ledger("""{"id":1,"before":{"line":"old"},"after":{"lesson":"new"}}""")))
        assertEquals("deploy", skillFromFile("x/skills/deploy/references/ppm-lessons.md"))
        assertNull(skillFromFile("x/other.md"))
    }

    @Test fun `learn from this turn says how it went`() {
        assertEquals("PPM proposed a lesson: see the card.", learnTurnText("lesson"))
        assertEquals("The review failed: boom", learnTurnText("failed", "boom"))
        assertEquals("The review failed.", learnTurnText("failed"))
        assertEquals("Not reviewed.", learnTurnText("other"))
    }

    @Test fun `a rough turn's line comes after it ends and goes with the next send`() {
        val chat = ChatTranscript()
        val rough = """{"id":1,"sessionId":"s","project":"web","startedAt":1,"endedAt":2,"grade":"rough","toolErrors":1}"""
        chat.handle(frame("""{"type":"phase_changed","phase":"thinking"}"""))
        chat.handle(frame("""{"type":"run_outcome","outcome":$rough}"""))
        assertNull("a grade that lands while a turn runs is about the turn before", chat.runOutcome)
        chat.handle(frame("""{"type":"phase_changed","phase":"idle"}"""))
        chat.handle(frame("""{"type":"run_outcome","outcome":$rough}"""))
        assertEquals("rough", chat.runOutcome?.grade)
        chat.handle(frame("""{"type":"session_state","phase":"idle"}"""))
        assertEquals("a greeting without the field keeps it", "rough", chat.runOutcome?.grade)
        chat.send("again")
        assertNull(chat.runOutcome)
        chat.handle(frame("""{"type":"session_state","phase":"idle","runOutcome":$rough}"""))
        assertEquals("rough", chat.runOutcome?.grade)
        chat.handle(frame("""{"type":"session_state","phase":"idle","runOutcome":{"id":2,"grade":"clean"}}"""))
        assertNull("a clean run shows nothing", chat.runOutcome)
    }
}
