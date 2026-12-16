package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.LearnItem
import dev.ohmyoops.ppm.protocol.LearnItemsView
import dev.ohmyoops.ppm.protocol.LearnTurnResult
import dev.ohmyoops.ppm.protocol.LedgerEntry
import dev.ohmyoops.ppm.protocol.LessonRoom
import dev.ohmyoops.ppm.protocol.RunSummary
import dev.ohmyoops.ppm.protocol.SessionLessons
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.int
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * Learning (ppm/154, ppm-rs only, `learn-api.ts`): the run scorecard, the lessons PPM proposed and
 * kept, a person's presses on them, the ledger with Undo, and "Learn from this turn".
 */

private fun projectQuery(project: String?) = if (project != null) listOf("project" to project) else emptyList()

private fun itemPath(id: String, action: String) = "/api/learn/items/" + ApiClient.escape(id) + "/" + action

private suspend fun ApiClient.itemAction(id: String, action: String, body: JsonObject = JsonObject(emptyMap())): LearnItem? =
    LearnItem.from(call("POST", itemPath(id, action), body = body))

/** `GET /api/learn/runs`: the period's totals and its rough and failed runs, for one project or all. */
suspend fun ApiClient.learnRuns(project: String?, days: Int): RunSummary =
    RunSummary.from(call("GET", "/api/learn/runs", query = listOf("days" to days.toString()) + projectQuery(project)))

/** `GET /api/learn/items`. */
suspend fun ApiClient.learnItems(project: String?): LearnItemsView = LearnItemsView.from(call("GET", "/api/learn/items", query = projectQuery(project)))

/** Save a proposal to [target]; [lesson] when the person edited it; [retire] the lesson to take out when the place is full. */
suspend fun ApiClient.saveLesson(id: String, target: String, lesson: String? = null, retire: String? = null): LearnItem? =
    itemAction(
        id,
        "save",
        buildJsonObject {
            put("target", target)
            if (lesson != null) put("lesson", lesson)
            if (retire != null) put("retire", retire)
        },
    )

suspend fun ApiClient.rejectLesson(id: String) = itemAction(id, "reject")
suspend fun ApiClient.retireLesson(id: String) = itemAction(id, "retire")
suspend fun ApiClient.restoreLesson(id: String) = itemAction(id, "restore")
suspend fun ApiClient.archiveLesson(id: String) = itemAction(id, "archive")

/** A retire card's Keep: nothing changes, the card is answered. */
suspend fun ApiClient.keepLesson(id: String) = itemAction(id, "keep")
suspend fun ApiClient.lockLesson(id: String, locked: Boolean) = itemAction(id, "lock", buildJsonObject { put("locked", locked) })

/** `GET /api/learn/room`: how full the place [target] is for this lesson. */
suspend fun ApiClient.lessonRoom(id: String, target: String): LessonRoom =
    LessonRoom.from(call("GET", "/api/learn/room", query = listOf("item" to id, "target" to target)))

/** [lessonRoom], or null when it cannot be read: Save then goes ahead without a pick, as the web's does. */
suspend fun ApiClient.learnRoomOrNull(id: String, target: String): LessonRoom? = try {
    lessonRoom(id, target)
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Exception) {
    null
}

/** `GET /api/learn/ledger`: every change, newest first. */
suspend fun ApiClient.learnLedger(project: String?): List<LedgerEntry> =
    call("GET", "/api/learn/ledger", query = projectQuery(project))["entries"].array.orEmpty().mapNotNull(LedgerEntry::from)

suspend fun ApiClient.undoLearnChange(ledgerId: Long) {
    call("POST", "/api/learn/ledger/$ledgerId/undo", body = JsonObject(emptyMap()))
}

/** Lessons in force nobody used for 30 days (empty when the offers are off). */
suspend fun ApiClient.unusedLessons(project: String?): List<LearnItem> =
    call("GET", "/api/learn/unused", query = projectQuery(project))["items"].array.orEmpty().mapNotNull(LearnItem::from)

/** The "Lessons today" card's buttons: what the server says it did. */
suspend fun ApiClient.dailyLessonsSaveAll(): String = call("POST", "/api/learn/daily/save-all", body = JsonObject(emptyMap()))["said"].string.orEmpty()
suspend fun ApiClient.dailyLessonsReviewEach(): String = call("POST", "/api/learn/daily/review-each", body = JsonObject(emptyMap()))["said"].string.orEmpty()

/** The line under a chat; null from a server that does not answer it as an object. */
suspend fun ApiClient.sessionLessons(sessionId: String): SessionLessons? =
    SessionLessons.from(call("GET", "/api/learn/sessions/" + ApiClient.escape(sessionId) + "/lessons"))

/** Measure every lesson now (SQL only, no tokens): how many, and how many retire cards it raised. */
suspend fun ApiClient.measureLessonEffects(): Pair<Int, Int> {
    val r = call("POST", "/api/learn/effects/run", body = JsonObject(emptyMap()))
    return (r["measured"].int ?: 0) to (r["retireCards"].int ?: 0)
}

/** One review of the chat's newest graded turn (one Haiku call). */
suspend fun ApiClient.learnFromTurn(sessionId: String): LearnTurnResult {
    val r = call("POST", "/api/learn/turn", body = buildJsonObject { put("sessionId", sessionId) })
    return LearnTurnResult(r["verdict"].string ?: "", r["message"].string)
}

/** `PUT /api/settings/learn` with the switches or the cap that changed. */
suspend fun ApiClient.putLearnSettings(changes: Map<String, JsonElement>) {
    call("PUT", "/api/settings/learn", body = JsonObject(changes))
}
