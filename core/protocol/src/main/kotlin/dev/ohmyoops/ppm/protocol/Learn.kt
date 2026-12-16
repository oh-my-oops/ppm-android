package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/*
 * Learning (ppm/154, ppm-rs only): the run scorecard (`run-outcome.ts`), the lessons PPM proposes after
 * a rough run and keeps only on a person's Save (`learn-items.ts`), and the ledger of every change to
 * them (`learn-ledger.ts`). An older server has none of it: every read answers empty.
 */

private fun strings(json: JsonElement?): List<String> = json.array.orEmpty().mapNotNull { it.string }

/** How a finished turn went (`RunOutcome`): `clean`, `rough`, `failed` or `cancelled`. */
data class RunOutcome(
    val id: Long,
    val sessionId: String,
    val project: String,
    val providerId: String,
    val turnId: String? = null,
    val origin: String = "",
    val startedAt: Long = 0,
    val endedAt: Long = 0,
    val grade: String,
    /** `done`, `run_failed`, `no_done` or `consumer_closed`. */
    val endKind: String = "done",
    val subtype: String? = null,
    val toolErrors: Int = 0,
    val errors: Int = 0,
    val approvalsDenied: Int = 0,
    val hardLimits: Int = 0,
    val corrected: Boolean = false,
    val costUsd: Double? = null,
    /** A spec run's check verdict, e.g. `red:broken`. */
    val specVerdict: String? = null,
    /** Only in the Learning list: the chat's title. */
    val title: String? = null,
) {
    companion object {
        fun from(json: JsonElement?): RunOutcome? {
            val grade = json["grade"].string ?: return null
            return RunOutcome(
                id = json["id"].long ?: 0,
                sessionId = json["sessionId"].string.orEmpty(),
                project = json["project"].string.orEmpty(),
                providerId = json["providerId"].string ?: "claude",
                turnId = json["turnId"].string,
                origin = json["origin"].string.orEmpty(),
                startedAt = json["startedAt"].long ?: 0,
                endedAt = json["endedAt"].long ?: 0,
                grade = grade,
                endKind = json["endKind"].string ?: "done",
                subtype = json["subtype"].string,
                toolErrors = json["toolErrors"].int ?: 0,
                errors = json["errors"].int ?: 0,
                approvalsDenied = json["approvalsDenied"].int ?: 0,
                hardLimits = json["hardLimits"].int ?: 0,
                corrected = json["corrected"].bool ?: false,
                costUsd = json["costUsd"].double,
                specVerdict = json["spec"]["verdict"].string,
                title = json["title"].string,
            )
        }
    }
}

/** The totals of the Runs tab (`RunTotals`). */
data class RunTotals(
    val runs: Int = 0,
    val clean: Int = 0,
    val rough: Int = 0,
    val failed: Int = 0,
    val cancelled: Int = 0,
    val corrections: Int = 0,
)

/** `GET /api/learn/runs` (`RunSummary`): the period's totals and its rough and failed runs. */
data class RunSummary(
    val enabled: Boolean,
    val totals: RunTotals,
    val costPerClosedTask: Double?,
    val runs: List<RunOutcome>,
    val projects: List<String>,
) {
    companion object {
        fun from(json: JsonElement?): RunSummary {
            val t = json["totals"]
            return RunSummary(
                enabled = json["enabled"].bool ?: true,
                totals = RunTotals(
                    runs = t["runs"].int ?: 0,
                    clean = t["clean"].int ?: 0,
                    rough = t["rough"].int ?: 0,
                    failed = t["failed"].int ?: 0,
                    cancelled = t["cancelled"].int ?: 0,
                    corrections = t["corrections"].int ?: 0,
                ),
                costPerClosedTask = json["costPerClosedTask"].double,
                runs = json["runs"].array.orEmpty().mapNotNull(RunOutcome::from),
                projects = strings(json["projects"]),
            )
        }
    }
}

/** Why a lesson was blocked (`LintHit`). */
data class LintHit(val code: String, val reason: String)

private fun lint(json: JsonElement?): List<LintHit>? =
    json.array?.mapNotNull { h -> h["reason"].string?.let { LintHit(h["code"].string.orEmpty(), it) } }

/** What PPM measured for a lesson in force (`LearnEffect`). */
data class LearnEffect(val verdict: String, val line: String)

/** One lesson (`LearnItem`). [target]: `skill`, `memory`, `agent_rules` or `project_rules`. */
data class LearnItem(
    val id: String,
    val project: String,
    val target: String,
    val cue: String? = null,
    val lesson: String? = null,
    val evidence: String? = null,
    val confidence: String? = null,
    /** `proposed`, `blocked`, `adopted`, `rejected`, `retired` or `superseded`. */
    val status: String,
    val lint: List<LintHit>? = null,
    /** Saved to rules and waiting for that change's card: the held change's hash. */
    val baseRevision: String? = null,
    val locked: Boolean = false,
    val sourceSession: String? = null,
    val createdAt: Long = 0,
    val replaces: String? = null,
    val replacesLesson: String? = null,
    val skill: String? = null,
    val skillPath: String? = null,
    val patchOld: String? = null,
    val effect: LearnEffect? = null,
) {
    companion object {
        fun from(json: JsonElement?): LearnItem? {
            val id = json["id"].string ?: return null
            return LearnItem(
                id = id,
                project = json["project"].string.orEmpty(),
                target = json["target"].string ?: "memory",
                cue = json["cue"].string,
                lesson = json["lesson"].string,
                evidence = json["evidence"].string,
                confidence = json["confidence"].string,
                status = json["status"].string ?: "proposed",
                lint = lint(json["lint"]),
                baseRevision = json["baseRevision"].string,
                locked = json["locked"].bool ?: false,
                sourceSession = json["sourceSession"].string,
                createdAt = json["createdAt"].long ?: 0,
                replaces = json["replaces"].string,
                replacesLesson = json["replacesLesson"].string,
                skill = json["skill"].string,
                skillPath = json["skillPath"].string,
                patchOld = json["patchOld"].string,
                effect = json["effect"]["verdict"].string?.let { LearnEffect(it, json["effect"]["line"].string.orEmpty()) },
            )
        }
    }
}

/** The reviewer's settings (`LearnItemsView.settings`); the phase D switches default as the web reads them. */
data class LearnSettings(
    val scorecard: Boolean = true,
    val reflector: Boolean = false,
    val dailyUsd: Double = 0.5,
    val model: String = "",
    val effects: Boolean = true,
    val archiveOffers: Boolean = true,
    val autoArchive: Boolean = false,
    val dailyCard: Boolean = true,
    val autoSave: Boolean = false,
)

/** Today's spend of the reviewer (`LearnItemsView.spend`). */
data class LearnSpend(val usd: Double = 0.0, val calls: Int = 0, val capUsd: Double = 0.0, val maxCalls: Int = 0)

/** `GET /api/learn/items` (`LearnItemsView`). */
data class LearnItemsView(val items: List<LearnItem>, val spend: LearnSpend, val settings: LearnSettings) {
    companion object {
        fun from(json: JsonElement?): LearnItemsView {
            val s = json["settings"]
            val p = json["spend"]
            return LearnItemsView(
                items = json["items"].array.orEmpty().mapNotNull(LearnItem::from),
                spend = LearnSpend(p["usd"].double ?: 0.0, p["calls"].int ?: 0, p["capUsd"].double ?: 0.0, p["maxCalls"].int ?: 0),
                settings = LearnSettings(
                    scorecard = s["scorecard"].bool ?: true,
                    reflector = s["reflector"].bool ?: false,
                    dailyUsd = s["daily_usd"].double ?: 0.5,
                    model = s["model"].string.orEmpty(),
                    effects = s["effects"].bool ?: true,
                    // Unset means on for these two, off for the automatic ones (`!== false` / `=== true`).
                    archiveOffers = s["archive_offers"].bool != false,
                    autoArchive = s["auto_archive"].bool == true,
                    dailyCard = s["daily_card"].bool != false,
                    autoSave = s["auto_save"].bool == true,
                ),
            )
        }
    }
}

/** How full the place a lesson would be kept is (`LessonRoom`). */
data class LessonRoom(val cap: Int, val what: String, val used: Int, val full: Boolean, val inForce: List<LearnItem>) {
    companion object {
        fun from(json: JsonElement?): LessonRoom = LessonRoom(
            cap = json["cap"].int ?: 0,
            what = json["what"].string.orEmpty(),
            used = json["used"].int ?: 0,
            full = json["full"].bool ?: false,
            inForce = json["inForce"].array.orEmpty().mapNotNull(LearnItem::from),
        )
    }
}

/** One change to what PPM learned (`LedgerEntry`). [by]: `person` or `auto`. */
data class LedgerEntry(
    val id: Long,
    val itemId: String,
    val project: String,
    val at: Long,
    val by: String,
    /** `saved`, `removed`, `archived` or `restored`. */
    val action: String,
    val place: String,
    val before: JsonObject?,
    val after: JsonObject?,
    val undoneAt: Long?,
    val cue: String?,
    val canUndo: Boolean,
) {
    companion object {
        fun from(json: JsonElement?): LedgerEntry? {
            val id = json["id"].long ?: return null
            return LedgerEntry(
                id = id,
                itemId = json["itemId"].string.orEmpty(),
                project = json["project"].string.orEmpty(),
                at = json["at"].long ?: 0,
                by = json["by"].string ?: "person",
                action = json["action"].string ?: "saved",
                place = json["place"].string ?: "memory",
                before = json["before"] as? JsonObject,
                after = json["after"] as? JsonObject,
                undoneAt = json["undoneAt"].long,
                cue = json["cue"].string,
                canUndo = json["canUndo"].bool ?: false,
            )
        }
    }
}

/** The line under a chat (`SessionLessons`): lessons it suggested, and those PPM saved from it today. */
data class SessionLessons(val suggested: Int, val items: List<String>, val learned: List<SessionLearned>) {
    data class SessionLearned(val ledgerId: Long, val itemId: String, val lesson: String, val place: String, val canUndo: Boolean)

    companion object {
        /** Null for anything that is not an object; missing lists read as empty (`asSessionLessons`). */
        fun from(json: JsonElement?): SessionLessons? {
            if (json !is JsonObject) return null
            return SessionLessons(
                suggested = json["suggested"].int ?: 0,
                items = strings(json["items"]),
                learned = json["learned"].array.orEmpty().mapNotNull { l ->
                    val ledgerId = l["ledgerId"].long ?: return@mapNotNull null
                    SessionLearned(ledgerId, l["itemId"].string.orEmpty(), l["lesson"].string.orEmpty(), l["place"].string ?: "memory", l["canUndo"].bool ?: false)
                },
            )
        }
    }
}

/** The `learn` block of a `lesson` card (`LessonCardData`). */
data class LessonCardData(
    val cue: String,
    val lesson: String,
    val evidence: String,
    val confidence: String,
    val target: String,
    val targets: List<String>,
    val status: String,
    val lint: List<LintHit>?,
    val replaces: String? = null,
    val replacesLesson: String? = null,
    val skill: String? = null,
    val patchOld: String? = null,
) {
    val blocked: Boolean get() = status == "blocked"

    companion object {
        fun from(json: JsonElement?): LessonCardData? {
            if (json !is JsonObject) return null
            val target = json["target"].string ?: "memory"
            return LessonCardData(
                cue = json["cue"].string.orEmpty(),
                lesson = json["lesson"].string.orEmpty(),
                evidence = json["evidence"].string.orEmpty(),
                confidence = json["confidence"].string.orEmpty(),
                target = target,
                targets = strings(json["targets"]).ifEmpty { listOf(target) },
                status = json["status"].string ?: "proposed",
                lint = lint(json["lint"]),
                replaces = json["replaces"].string,
                replacesLesson = json["replacesLesson"].string,
                skill = json["skill"].string,
                patchOld = json["patchOld"].string,
            )
        }
    }
}

/** The `retire` block of a retire card (`RetireCardData`). */
data class RetireCardData(val verdict: String, val line: String, val lesson: String?, val target: String) {
    companion object {
        fun from(json: JsonElement?): RetireCardData? {
            if (json !is JsonObject) return null
            return RetireCardData(json["verdict"].string.orEmpty(), json["line"].string.orEmpty(), json["lesson"].string, json["target"].string ?: "memory")
        }
    }
}

/** The `daily` block of the "Lessons today" card (`DailyLessonsData`). */
data class DailyLessonsData(
    val day: String,
    val waiting: List<Waiting>,
    val waitingCount: Int,
    val saveable: Int,
    val autoSaved: List<AutoSaved>,
    val unused: List<Unused>,
    val unusedCount: Int,
) {
    data class Waiting(val id: String, val project: String, val cue: String?, val lesson: String?, val target: String, val status: String, val skill: String?)
    data class AutoSaved(val ledgerId: Long, val itemId: String, val project: String, val place: String, val lesson: String, val canUndo: Boolean)
    data class Unused(val id: String, val project: String, val lesson: String?, val target: String, val skill: String?)

    companion object {
        fun from(json: JsonElement?): DailyLessonsData? {
            if (json !is JsonObject) return null
            val waiting = json["waiting"].array.orEmpty().mapNotNull { w ->
                val id = w["id"].string ?: return@mapNotNull null
                Waiting(id, w["project"].string.orEmpty(), w["cue"].string, w["lesson"].string, w["target"].string ?: "memory", w["status"].string ?: "proposed", w["skill"].string)
            }
            val unused = json["unused"].array.orEmpty().mapNotNull { u ->
                val id = u["id"].string ?: return@mapNotNull null
                Unused(id, u["project"].string.orEmpty(), u["lesson"].string, u["target"].string ?: "memory", u["skill"].string)
            }
            return DailyLessonsData(
                day = json["day"].string.orEmpty(),
                waiting = waiting,
                waitingCount = json["waitingCount"].int ?: waiting.size,
                saveable = json["saveable"].int ?: 0,
                autoSaved = json["autoSaved"].array.orEmpty().mapNotNull { a ->
                    val ledgerId = a["ledgerId"].long ?: return@mapNotNull null
                    AutoSaved(ledgerId, a["itemId"].string.orEmpty(), a["project"].string.orEmpty(), a["place"].string ?: "memory", a["lesson"].string.orEmpty(), a["canUndo"].bool ?: false)
                },
                unused = unused,
                unusedCount = json["unusedCount"].int ?: unused.size,
            )
        }
    }
}

/** What "Learn from this turn" came to (`POST /api/learn/turn`). */
data class LearnTurnResult(val verdict: String, val message: String?)
