package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.LearnItem
import dev.ohmyoops.ppm.protocol.LedgerEntry
import dev.ohmyoops.ppm.protocol.RunOutcome
import dev.ohmyoops.ppm.protocol.RunSummary
import dev.ohmyoops.ppm.protocol.SessionLessons
import dev.ohmyoops.ppm.protocol.TurnStop
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonObject
import java.util.Locale
import kotlin.math.roundToInt

/*
 * The words of Learning (ppm/154, ppm-rs only), as `run-outcome.ts`, `learn-items.ts`,
 * `learn-ledger.ts` and `learn-api.ts` write them.
 */

private val GRADE_LABEL = mapOf("clean" to "Clean run", "rough" to "Rough run", "failed" to "Failed run", "cancelled" to "Stopped")

private fun plural(n: Int, one: String, many: String = one + "s") = "$n " + if (n == 1) one else many

/** Why a run ended the way it did, most telling first (`runOutcomeReasons`). */
fun runOutcomeReasons(o: RunOutcome): List<String> {
    val out = mutableListOf<String>()
    when {
        o.subtype == "error_max_turns" -> out += "hit the turn limit"
        o.endKind == "run_failed" || o.endKind == "no_done" -> out += "the provider stopped mid-turn"
        o.subtype?.startsWith("error") == true -> out += "ended in an error"
    }
    if (o.corrected) out += "you corrected it"
    if (o.approvalsDenied > 0) out += plural(o.approvalsDenied, "approval") + " denied"
    if (o.toolErrors > 0) out += plural(o.toolErrors, "tool error")
    if (o.errors > 0) out += plural(o.errors, "error")
    val verdict = o.specVerdict
    if (verdict != null && Regex(":(broken|empty|timeout)$").containsMatchIn(verdict)) {
        val kind = verdict.substringBefore(':')
        val what = verdict.substringAfter(':')
        out += kind + " check: tests " + when (what) {
            "broken" -> "did not load"
            "empty" -> "found none"
            else -> "timed out"
        }
    }
    return out
}

/** "Rough run · 2 tool errors · you corrected it" (`describeRunOutcome`). */
fun describeRunOutcome(o: RunOutcome): String = (listOf(GRADE_LABEL[o.grade] ?: o.grade) + runOutcomeReasons(o)).joinToString(" · ")

/** A chat shows a line only for a turn that was rough or failed (`showsRunLine`). */
fun showsRunLine(o: RunOutcome?): Boolean = o != null && (o.grade == "rough" || o.grade == "failed")

/** The stop bar already says why this run ended: a stop at or after the run started is its own (`stopCoversRun`). */
fun stopCoversRun(stop: TurnStop?, o: RunOutcome?): Boolean {
    val at = stop?.at ?: return false
    return o != null && at >= o.startedAt
}

private fun pct(n: Int, of: Int) = if (of > 0) ((n.toDouble() / of) * 100).roundToInt().toString() + "%" else "–"

/** "Clean 82% · Rough 14% · …" as separate parts (`describeTotals`). */
fun describeTotals(s: RunSummary): List<String> {
    val t = s.totals
    val graded = t.runs - t.cancelled
    val parts = mutableListOf("Clean " + pct(t.clean, graded), "Rough " + pct(t.rough, graded), "Failed " + pct(t.failed, graded), "Corrections " + t.corrections)
    s.costPerClosedTask?.let { parts += "Avg cost per closed task $" + String.format(Locale.US, "%.2f", it) + " (API-equivalent on a subscription)" }
    return parts
}

/** "PPM learned: …" or "PPM suggested 2 lessons"; null when the chat has nothing (`sessionLessonsText`). */
fun sessionLessonsText(v: SessionLessons?): String? {
    if (v == null) return null
    val first = v.learned.firstOrNull()
    if (first != null) return "PPM learned: " + first.lesson + if (v.learned.size > 1) " (+" + (v.learned.size - 1) + " more)" else ""
    if (v.suggested > 0) return "PPM suggested " + v.suggested + if (v.suggested == 1) " lesson" else " lessons"
    return null
}

val LESSON_TARGET_LABEL = mapOf("skill" to "The skill", "memory" to "Memory", "agent_rules" to "This agent's rules", "project_rules" to "Project rules")

/** A place's name, with the skill's own name for a skill lesson (`lessonTargetLabel`). */
fun lessonTargetLabel(target: String, skill: String? = null): String =
    if (target == "skill" && !skill.isNullOrEmpty()) "Skill: $skill" else LESSON_TARGET_LABEL[target] ?: target

/** Where a proposal can be saved from the Learning list (`proposalTargets`). */
fun proposalTargets(item: LearnItem): List<String> {
    if (item.replaces != null) return listOf(item.target)
    if (item.patchOld != null) return listOf("skill")
    val out = if (item.skillPath != null) mutableListOf("skill", "memory") else mutableListOf("memory")
    if (item.target !in out) out += item.target
    return out
}

/** Saved to rules and still waiting for the person to approve that change (`isHeld`). */
fun isHeld(item: LearnItem): Boolean =
    item.status == "proposed" && !item.baseRevision.isNullOrEmpty() && (item.target == "agent_rules" || item.target == "project_rules")

/** The Learning window's lists (`lessonLists`): waiting on the person, in force, removed. */
data class LessonLists(val proposals: List<LearnItem>, val learned: List<LearnItem>, val removed: List<LearnItem>)

fun lessonLists(items: List<LearnItem>): LessonLists = LessonLists(
    proposals = items.filter { it.status == "proposed" || it.status == "blocked" },
    learned = items.filter { it.status == "adopted" },
    removed = items.filter { it.status == "retired" },
)

private fun text(o: JsonObject?, key: String): String? = o?.get(key).string?.takeIf { it.isNotEmpty() }

/** `…/skills/deploy/SKILL.md` or `…/skills/deploy/references/…` → `deploy` (`skillFromFile`). */
fun skillFromFile(file: String?): String? = file?.let { Regex("skills/([^/]+)/(?:SKILL\\.md|references/)").find(it)?.groupValues?.get(1) }

private fun skillOf(e: LedgerEntry): String? =
    text(e.before, "skill") ?: text(e.after, "skill") ?: skillFromFile(text(e.after, "file") ?: text(e.before, "file"))

/** One line saying what happened (`ledgerHeadline`). */
fun ledgerHeadline(e: LedgerEntry): String {
    val place = lessonTargetLabel(e.place, skillOf(e))
    val auto = e.by == "auto"
    return when (e.action) {
        "saved" -> if (e.place == "agent_rules" || e.place == "project_rules") "Rules change approved: $place" else (if (auto) "PPM saved it to " else "Saved to ") + place
        "removed" -> (if (auto) "PPM removed it from " else "Removed from ") + place
        "archived" -> (if (auto) "PPM archived it from " else "Archived from ") + place + " (unused 30 days)"
        "restored" -> "Brought back to $place"
        else -> place
    }
}

/** The text that stood before and after the change (`ledgerDiff`). */
fun ledgerDiff(e: LedgerEntry): Pair<String?, String?> {
    fun of(o: JsonObject?) = text(o, "text") ?: text(o, "line") ?: text(o, "lesson")
    return of(e.before) to of(e.after)
}

/** What "Learn from this turn" says afterwards (`learnTurnText`). */
fun learnTurnText(verdict: String, message: String? = null): String = when (verdict) {
    "lesson" -> "PPM proposed a lesson: see the card."
    "no_entry" -> "Nothing worth keeping in that turn."
    "duplicate" -> "PPM already proposed that lesson in this project."
    "budget" -> "Today's learning budget is spent. Raise it in Learning."
    "assistant" -> "PPM does not learn from the PPM Assistant's own chats."
    "no_turn" -> "That turn is no longer in PPM's trace."
    "failed" -> "The review failed" + if (!message.isNullOrEmpty()) ": $message" else "."
    else -> "Not reviewed."
}

/** "This uses one Claude Haiku call…": the first Learn from this turn each day asks before it spends. */
const val LEARN_TURN_COST_NOTE = "This uses one Claude Haiku call on your account (about 2 cents)."
