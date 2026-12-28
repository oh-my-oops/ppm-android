package dev.ohmyoops.ppm.state.tasks

import dev.ohmyoops.ppm.protocol.TaskMilestone
import java.time.LocalDateTime
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Task milestones (`shared/ppm-tasks-timed.ts`). */
object MilestoneLimits {
    const val COUNT = 10
    const val LABEL = 80
}

/** Why the milestone cannot be added, or null when it can. */
fun milestoneInputError(label: String, at: String, zone: String, existing: Int): String? {
    val name = label.trim()
    return when {
        name.isEmpty() -> "Give the milestone a name"
        name.codePointCount(0, name.length) > MilestoneLimits.LABEL -> "A name is at most ${MilestoneLimits.LABEL} characters"
        runCatching { LocalDateTime.parse(at) }.isFailure -> "Pick a date and time"
        zone.isEmpty() -> "Pick a time zone"
        existing >= MilestoneLimits.COUNT -> "A task holds at most ${MilestoneLimits.COUNT} milestones"
        else -> null
    }
}

private fun input(label: String, at: String, zone: String) =
    JsonObject(mapOf("label" to JsonPrimitive(label), "at" to JsonPrimitive(at), "timezone" to JsonPrimitive(zone)))

private fun patchOfList(list: List<JsonObject>) = JsonObject(mapOf("milestones" to JsonArray(list)))

/** A write always carries the whole list. */
fun milestoneAddedPatch(list: List<TaskMilestone>, label: String, at: String, zone: String): JsonObject =
    patchOfList(list.map { input(it.label, it.at, it.timezone) } + input(label.trim(), at, zone))

fun milestoneRemovedPatch(list: List<TaskMilestone>, id: String): JsonObject =
    patchOfList(list.filter { it.id != id }.map { input(it.label, it.at, it.timezone) })

/** The schedules the milestones own, so the reminders card does not list them again. */
fun milestoneScheduleIds(list: List<TaskMilestone>?): Set<Int> = list.orEmpty().mapNotNull { it.scheduleId }.toSet()

fun milestoneWakes(m: TaskMilestone, nowMs: Long): Boolean = m.scheduleId != null && m.atMs > nowMs

fun milestoneWakeText(m: TaskMilestone, nowMs: Long): String = when {
    m.atMs <= nowMs -> "passed"
    m.scheduleId != null -> "wakes the chat at that time"
    else -> "no wake-up"
}
