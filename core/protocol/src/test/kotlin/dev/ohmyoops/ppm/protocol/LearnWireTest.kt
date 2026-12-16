package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Learning's wire shapes (ppm/154, ppm-rs `learn-items.ts`, `run-outcome.ts`, `learn-ledger.ts`). */
class LearnWireTest {
    private fun parse(text: String) = WireJson.parse(text)

    private val run = """{"id":7,"sessionId":"s1","project":"web","providerId":"codex","startedAt":10,"endedAt":20,"grade":"rough",
        "endKind":"done","subtype":"error_max_turns","toolErrors":2,"approvalsDenied":1,"corrected":true,"spec":{"verdict":"thorough:broken"},"title":"Fix"}"""

    @Test fun `a run outcome reads every count and the spec verdict`() {
        val o = RunOutcome.from(parse(run))!!
        assertEquals(7L, o.id)
        assertEquals("codex", o.providerId)
        assertEquals("rough", o.grade)
        assertEquals(2, o.toolErrors)
        assertEquals(1, o.approvalsDenied)
        assertTrue(o.corrected)
        assertEquals("thorough:broken", o.specVerdict)
        assertEquals("Fix", o.title)
        assertNull(RunOutcome.from(parse("""{"id":1}""")))
    }

    @Test fun `the runs summary keeps totals, cost and projects`() {
        val s = RunSummary.from(parse("""{"enabled":false,"totals":{"runs":10,"clean":7,"rough":2,"failed":1,"cancelled":0,"corrections":3},
            "costPerClosedTask":1.5,"runs":[$run],"projects":["web","api"]}"""))
        assertFalse(s.enabled)
        assertEquals(10, s.totals.runs)
        assertEquals(1.5, s.costPerClosedTask!!, 0.0)
        assertEquals(listOf("web", "api"), s.projects)
        assertEquals(1, s.runs.size)
    }

    @Test fun `settings left unset read as the web reads them`() {
        val v = LearnItemsView.from(parse("""{"items":[{"id":"i1","project":"web","target":"memory","status":"proposed","lesson":"L",
            "lint":[{"code":"c","reason":"too long"}],"effect":{"verdict":"hurt","line":"Worse"}}],
            "spend":{"usd":0.04,"calls":2,"capUsd":0.5,"maxCalls":25},"settings":{"daily_usd":0.5,"model":"haiku"}}"""))
        assertEquals(true, v.settings.scorecard)
        assertEquals(false, v.settings.reflector)
        assertEquals(true, v.settings.archiveOffers)
        assertEquals(true, v.settings.dailyCard)
        assertEquals(false, v.settings.autoArchive)
        assertEquals(false, v.settings.autoSave)
        assertEquals(25, v.spend.maxCalls)
        assertEquals("too long", v.items.single().lint!!.single().reason)
        assertEquals("hurt", v.items.single().effect!!.verdict)
    }

    @Test fun `a ledger entry keeps before and after`() {
        val e = LedgerEntry.from(parse("""{"id":3,"itemId":"i","project":"web","at":5,"by":"auto","action":"archived","place":"skill",
            "before":{"text":"old"},"after":null,"undoneAt":null,"cue":"when","canUndo":true}"""))!!
        assertEquals("auto", e.by)
        assertEquals("old", e.before!!["text"].string)
        assertNull(e.after)
        assertTrue(e.canUndo)
    }

    @Test fun `session lessons are null unless an object`() {
        assertNull(SessionLessons.from(parse("null")))
        val v = SessionLessons.from(parse("""{"suggested":2,"learned":[{"ledgerId":9,"itemId":"i","lesson":"L","place":"memory","canUndo":true}]}"""))!!
        assertEquals(2, v.suggested)
        assertEquals(9L, v.learned.single().ledgerId)
    }

    @Test fun `a lesson card carries its learn, retire or daily block and the digest its waiting count`() {
        val lesson = CardPayload.from(parse("""{"learnItem":"i1","learn":{"cue":"c","lesson":"L","evidence":"e","confidence":"high","target":"memory",
            "targets":["memory","project_rules"],"status":"blocked","lint":[{"code":"x","reason":"secret"}]}}"""))
        assertEquals("i1", lesson.learnItem)
        assertTrue(lesson.learn!!.blocked)
        assertEquals(listOf("memory", "project_rules"), lesson.learn!!.targets)
        val retire = CardPayload.from(parse("""{"learnItem":"i2","retire":{"verdict":"hurt","line":"Worse since","lesson":"L","target":"agent_rules"}}"""))
        assertEquals("agent_rules", retire.retire!!.target)
        val daily = CardPayload.from(parse("""{"daily":{"day":"2026-12-16","waiting":[{"id":"w","project":"web","lesson":"L","target":"memory","status":"proposed"}],
            "waitingCount":3,"saveable":1,"autoSaved":[{"ledgerId":4,"itemId":"a","project":"web","place":"memory","lesson":"A","canUndo":true}],
            "unused":[],"unusedCount":0}}"""))
        assertEquals(3, daily.daily!!.waitingCount)
        assertEquals(4L, daily.daily!!.autoSaved.single().ledgerId)
        assertEquals(2, CardPayload.from(parse("""{"learning":{"waiting":2}}""")).learningWaiting)
    }

    @Test fun `run_outcome and a greeting's runOutcome are read`() {
        val f = ChatFrame.from(parse("""{"type":"run_outcome","outcome":$run}"""))
        assertEquals("rough", (f as ChatFrame.RunGraded).outcome!!.grade)
        val greeting = ChatFrame.from(parse("""{"type":"session_state","phase":"idle","runOutcome":$run}""")) as ChatFrame.SessionState
        assertEquals("rough", (greeting.state.runOutcome as Reported.Value).value!!.grade)
        val none = ChatFrame.from(parse("""{"type":"session_state","phase":"idle"}""")) as ChatFrame.SessionState
        assertEquals(Reported.NotReported, none.state.runOutcome)
    }
}
