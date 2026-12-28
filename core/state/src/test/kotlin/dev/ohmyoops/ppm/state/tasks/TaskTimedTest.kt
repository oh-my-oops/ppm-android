package dev.ohmyoops.ppm.state.tasks

import dev.ohmyoops.ppm.protocol.TaskDetail
import dev.ohmyoops.ppm.protocol.TaskMilestone
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import kotlinx.serialization.json.Json

class TaskTimedTest {
    private val draft = TaskMilestone("a", "Draft", "2026-12-12T19:00", "Europe/London", 2_000, 7)
    private val review = TaskMilestone("b", "Review", "2026-12-13T09:00", "Asia/Ho_Chi_Minh", 3_000, null)

    @Test
    fun errorsComeInTheWebsOrder() {
        assertEquals("Give the milestone a name", milestoneInputError("  ", "", "", 10))
        assertEquals("A name is at most 80 characters", milestoneInputError("x".repeat(81), "", "", 10))
        assertEquals("Pick a date and time", milestoneInputError("x", "soon", "", 10))
        assertEquals("Pick a time zone", milestoneInputError("x", "2026-12-12T19:00", "", 10))
        assertEquals("A task holds at most 10 milestones", milestoneInputError("x", "2026-12-12T19:00", "UTC", 10))
        assertNull(milestoneInputError("x", "2026-12-12T19:00", "UTC", 9))
    }

    @Test
    fun theLabelIsCountedInCodePoints() {
        assertNull(milestoneInputError("\uD83D\uDE00".repeat(80), "2026-12-12T19:00", "UTC", 0))
    }

    @Test
    fun aWriteCarriesTheWholeListAsInputsOnly() {
        assertEquals(
            """{"milestones":[{"label":"Draft","at":"2026-12-12T19:00","timezone":"Europe/London"},{"label":"Ship","at":"2026-12-14T10:00","timezone":"UTC"}]}""",
            milestoneAddedPatch(listOf(draft), " Ship ", "2026-12-14T10:00", "UTC").toString(),
        )
        assertEquals(
            """{"milestones":[{"label":"Review","at":"2026-12-13T09:00","timezone":"Asia/Ho_Chi_Minh"}]}""",
            milestoneRemovedPatch(listOf(draft, review), "a").toString(),
        )
    }

    @Test
    fun wakeTextAndOwnedSchedules() {
        assertEquals("wakes the chat at that time", milestoneWakeText(draft, 1_000))
        assertEquals("no wake-up", milestoneWakeText(review, 1_000))
        assertEquals("passed", milestoneWakeText(draft, 2_000))
        assertEquals(setOf(7), milestoneScheduleIds(listOf(draft, review)))
        assertEquals(emptySet<Int>(), milestoneScheduleIds(null))
    }

    @Test
    fun theAnswerIsReadAndAnOlderServerSendsNothing() {
        val task = """"id":"t1","title":"T""""
        val new = TaskDetail.from(
            Json.parseToJsonElement(
                """{"task":{$task,"milestones":[{"id":"a","label":"Draft","at":"2026-12-12T19:00","timezone":"Europe/London","atMs":2000,"scheduleId":7}]},
                "wakeWarnings":[{"label":"Draft","at":"2026-12-12T19:00","timezone":"Europe/London","atMs":2000,"message":"Nothing set."}]}""",
            ),
        )!!
        assertEquals(listOf(draft), new.task.milestones)
        assertEquals(listOf("Nothing set."), new.wakeWarnings.map { it.message })
        val old = TaskDetail.from(Json.parseToJsonElement("""{"task":{$task}}"""))!!
        assertNull(old.task.milestones)
        assertEquals(emptyList<Any>(), old.wakeWarnings)
    }
}
