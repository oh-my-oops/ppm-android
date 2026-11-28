package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.int
import dev.ohmyoops.ppm.protocol.long
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * The Journal's REST calls (`/api/journal`, routes/journal.ts) as the web's `journal-client.ts`
 * makes them, and the shapes they answer (`shared/journal.ts`), read field by field so a field the
 * server adds later never fails a decode. A server older than the Journal answers 404 (or the web
 * app's page), which the views show inline.
 */

/** What `?project=` names the All-projects journal by (`JOURNAL_ALL_PROJECTS`). */
const val JOURNAL_ALL_PROJECTS = "all"

/** Who made a page's last change, or one change of its history. */
data class JournalActor(val kind: String, val label: String, val sessionId: String?) {
    companion object {
        fun from(json: JsonElement?): JournalActor? {
            if (json.obj == null) return null
            return JournalActor(json["kind"].string ?: "user", json["label"].string.orEmpty(), json["sessionId"].string)
        }
    }
}

/** One page (`JournalPageDto`): revision 0 and an empty body for a page that does not exist yet. */
data class JournalPage(
    val project: String,
    val day: String,
    val body: String,
    val revision: Int,
    val updatedAt: Long?,
    val updatedBy: JournalActor?,
) {
    companion object {
        fun from(json: JsonElement?): JournalPage? {
            val day = json["day"].string ?: return null
            return JournalPage(
                project = json["project"].string.orEmpty(),
                day = day,
                body = json["body"].string.orEmpty(),
                revision = json["revision"].int ?: 0,
                updatedAt = json["updatedAt"].long,
                updatedBy = JournalActor.from(json["updatedBy"]),
            )
        }
    }
}

/** A day with pages (`JournalDayEntry`); [projects] and [summary] only in the All-projects journal. */
data class JournalDayEntry(val day: String, val projects: List<String>? = null, val summary: Boolean? = null)

/** `JournalDaysResponse`: newest first, and the day to ask for next when there are older ones. */
data class JournalDays(val days: List<JournalDayEntry>, val nextBefore: String?)

/** One day (`JournalDayResponse`): a project's [page], or All projects' [summary] then every project's [pages]. */
data class JournalDay(val day: String, val page: JournalPage?, val summary: JournalPage?, val pages: List<JournalPage>?)

/** One change of a page (`JournalHistoryItem`). */
data class JournalHistoryItem(
    val id: Long,
    val at: Long,
    /** `edit`, `append`, `summary`, `section` or `undo`. */
    val kind: String,
    val actor: JournalActor,
    val revision: Int,
    val undoOf: Long?,
    val undoneBy: Long?,
)

/** When the daily summary last ran (`JournalRunInfo`). */
data class JournalRunInfo(val day: String, val at: Long, val projects: Int, val error: String?)

/** `JournalSettingsResponse`. */
data class JournalSettings(val dailySummary: Boolean, val summaryTime: String, val lastRun: JournalRunInfo?)

/** What "write the summary now" did (`JournalRunResult`). */
data class JournalRunResult(val day: String, val written: List<String>, val failed: List<Pair<String, String>>)

/**
 * A save that named an old revision (409 `stale`): the page has moved on to [revision] (null when the
 * server did not say). The editor keeps the user's text and offers to load the newer page.
 */
class StaleJournalException(message: String, val revision: Int?) : Exception(message)

private fun q(project: String) = listOf("project" to project)

private fun page(json: JsonElement): JournalPage = JournalPage.from(json) ?: throw PpmError.BadResponse("Unexpected journal page.")

/** Today on the server's calendar. */
suspend fun ApiClient.journalToday(): String =
    call("GET", "/api/journal/today")["day"].string ?: throw PpmError.BadResponse("Unexpected journal day.")

/** The days of [project]'s journal (or [JOURNAL_ALL_PROJECTS]') that have pages, newest first. */
suspend fun ApiClient.journalDays(project: String, before: String? = null, limit: Int = 120): JournalDays {
    val query = q(project) + ("limit" to "$limit") + listOfNotNull(before?.let { "before" to it })
    val json = call("GET", "/api/journal/days", query)
    val days = json["days"].array.orEmpty().mapNotNull { d ->
        val day = d["day"].string ?: return@mapNotNull null
        JournalDayEntry(day, d["projects"].array?.mapNotNull { it.string }, d["summary"].bool)
    }
    return JournalDays(days, json["nextBefore"].string)
}

suspend fun ApiClient.journalDay(project: String, day: String): JournalDay {
    val json = call("GET", "/api/journal/day/${ApiClient.escape(day)}", q(project))
    return JournalDay(
        day = json["day"].string ?: day,
        page = JournalPage.from(json["page"]),
        summary = JournalPage.from(json["summary"]),
        pages = json["pages"].array?.mapNotNull(JournalPage::from),
    )
}

/** Saves the page at the [revision] its text was read at; a newer page throws [StaleJournalException]. */
suspend fun ApiClient.saveJournalPage(project: String, day: String, body: String, revision: Int): JournalPage {
    val json = try {
        call(
            "PUT",
            "/api/journal/day/${ApiClient.escape(day)}",
            q(project),
            buildJsonObject {
                put("body", body)
                put("revision", revision)
            },
        )
    } catch (e: PpmError.Server) {
        if (e.code == "stale") throw StaleJournalException(e.serverMessage, e.body["revision"].int)
        throw e
    }
    return page(json)
}

suspend fun ApiClient.journalHistory(project: String, day: String): List<JournalHistoryItem> =
    call("GET", "/api/journal/day/${ApiClient.escape(day)}/history", q(project))["items"].array.orEmpty().mapNotNull { i ->
        val id = i["id"].long ?: return@mapNotNull null
        JournalHistoryItem(
            id = id,
            at = i["at"].long ?: 0L,
            kind = i["kind"].string ?: "edit",
            actor = JournalActor.from(i["actor"]) ?: JournalActor("user", "", null),
            revision = i["revision"].int ?: 0,
            undoOf = i["undoOf"].long,
            undoneBy = i["undoneBy"].long,
        )
    }

/** Puts the page back as it was before change [id]; the undo is a change of its own. */
suspend fun ApiClient.undoJournalChange(id: Long): JournalPage = page(call("POST", "/api/journal/history/$id/undo"))

private fun settings(json: JsonElement): JournalSettings {
    val run = json["lastRun"].takeIf { it.obj != null }?.let { r ->
        JournalRunInfo(r["day"].string.orEmpty(), r["at"].long ?: 0L, r["projects"].int ?: 0, r["error"].string)
    }
    return JournalSettings(json["dailySummary"].bool ?: true, json["summaryTime"].string ?: "23:00", run)
}

suspend fun ApiClient.journalSettings(): JournalSettings = settings(call("GET", "/api/journal/settings"))

suspend fun ApiClient.saveJournalSettings(dailySummary: Boolean? = null, summaryTime: String? = null): JournalSettings = settings(
    call(
        "PUT",
        "/api/journal/settings",
        body = buildJsonObject {
            dailySummary?.let { put("dailySummary", it) }
            summaryTime?.let { put("summaryTime", it) }
        },
    ),
)

/** Writes today's summaries now. */
suspend fun ApiClient.summarizeJournalNow(): JournalRunResult {
    val json = call("POST", "/api/journal/summary", body = buildJsonObject {})
    return JournalRunResult(
        day = json["day"].string.orEmpty(),
        written = json["written"].array.orEmpty().mapNotNull { it.string },
        failed = json["failed"].array.orEmpty().mapNotNull { f -> f["project"].string?.let { it to (f["error"].string ?: "") } },
    )
}
