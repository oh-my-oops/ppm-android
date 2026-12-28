package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TaskDueAtTest {
    private fun task(extra: String) = TaskDto.from(WireJson.parse("""{"id":"t1","dueDate":"2026-12-12"$extra}"""))!!

    @Test
    fun `a task's due time carries its wall clock, zone and instant`() {
        val due = task(""","dueAt":{"at":"2026-12-12T19:00","timezone":"Europe/London","atMs":1797102000000}""").dueAt
        assertEquals(TaskDueAt("2026-12-12T19:00", "Europe/London", 1797102000000), due)
        assertNull(task("").dueAt)
        assertNull(task(""","dueAt":null""").dueAt)
        assertNull(task(""","dueAt":{"at":"2026-12-12T19:00"}""").dueAt)
    }
}
