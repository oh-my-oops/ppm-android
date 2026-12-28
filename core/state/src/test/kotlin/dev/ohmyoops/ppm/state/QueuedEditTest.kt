package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.ChatClientMessage
import dev.ohmyoops.ppm.protocol.QueuedMessage
import dev.ohmyoops.ppm.state.QueuedEditStatus.EDITING
import dev.ohmyoops.ppm.state.QueuedEditStatus.PAUSED
import dev.ohmyoops.ppm.state.QueuedEditStatus.READING
import dev.ohmyoops.ppm.state.QueuedEditStatus.RETURNED
import dev.ohmyoops.ppm.state.QueuedEditStatus.SENT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueuedEditTest {
    private val waiting = listOf(QueuedMessage("q1", "fix it"))
    private val held = listOf(QueuedMessage("q1", "fix it", editing = true))
    private val paused = listOf(QueuedMessage("q1", "fix it", paused = true))
    private val started = QueuedEdit().begin("q1", now = 5)

    @Test
    fun `a draft written by the web opens here and is saved back the same`() {
        val web = "<ppm-queued-edit-v1>{\"id\":\"q1\",\"since\":5}</ppm-queued-edit-v1>\nfix it\ntoo"
        val (text, link) = QueuedEditDraft.split(web)
        assertEquals("fix it\ntoo", text)
        assertEquals(QueuedEditLink("q1", 5), link)
        assertEquals(web, QueuedEditDraft.with(text, link))
        assertEquals("plain", QueuedEditDraft.with("plain", null))
        assertEquals("plain" to null, QueuedEditDraft.split("plain"))
    }

    @Test
    fun `a block that cannot be read drops the link and keeps the text`() {
        listOf("{oops", "{\"id\":\"\",\"since\":5}", "{\"id\":\"q1\"}").forEach { bad ->
            assertEquals("kept" to null, QueuedEditDraft.split("<ppm-queued-edit-v1>$bad</ppm-queued-edit-v1>\nkept"))
        }
    }

    @Test
    fun `editing until sent, and the send replaces the original`() {
        assertEquals(EDITING, started.status(waiting))
        assertTrue(started.unanswered)
        assertFalse(started.answered("q1", null).unanswered)
        val on = started.answered("q1", null).settled(held)
        assertFalse(on.pending)
        assertEquals(EDITING, on.status(held))
        assertEquals(QueuedEdit() to "q1", on.send(held))
        assertEquals("sent before the queue showed it", "q1", started.send(waiting).second)
    }

    @Test
    fun `a late refusal means the original is being read, and nothing is replaced`() {
        val late = started.answered("q1", "too late")
        assertEquals(READING, late.status(emptyList()))
        assertEquals(QueuedEdit() to null, late.send(emptyList()))
        assertNull(late.cancel(emptyList()).second)
        assertEquals("another message's answer changes nothing", started, started.answered("q2", "no"))
    }

    @Test
    fun `cancelled on another device, paused, and asked for again`() {
        val on = started.settled(held)
        assertEquals(RETURNED, on.status(waiting))
        assertNull(on.send(waiting).second)
        assertEquals(PAUSED, on.status(paused))
        val again = on.editAgain(9)
        assertEquals(EDITING, again.status(paused))
        assertEquals(9L, again.link?.since)
        val refused = again.answered("q1", "no")
        assertFalse(refused.refused)
        assertEquals(PAUSED, refused.status(paused))
    }

    @Test
    fun `after a reload the edit is not taken again by itself`() {
        val adopted = QueuedEdit(QueuedEditLink("q1", 5))
        assertEquals(RETURNED, adopted.status(waiting))
        assertFalse(adopted.pending)
        assertFalse(adopted.unanswered)
        assertEquals(EDITING, adopted.status(held))
    }

    @Test
    fun `cancel lets the original go, unless it already went`() {
        val on = started.settled(held)
        assertEquals(QueuedEdit() to "q1", on.cancel(held))
        assertEquals(SENT, on.status(emptyList()))
        assertNull(on.cancel(emptyList()).second)
    }

    @Test
    fun `only a person's queued message is editable, and the frames match the web`() {
        assertTrue(QueuedMessage("a", "x").canEdit)
        assertTrue(QueuedMessage("a", "x", from = "user").canEdit)
        assertFalse(QueuedMessage("a", "x", from = "ai").canEdit)
        assertEquals("""{"type":"queue_edit_start","id":"q1"}""", ChatClientMessage.QueueEditStart("q1").json.toString())
        assertEquals("""{"type":"queue_edit_cancel","id":"q1"}""", ChatClientMessage.QueueEditCancel("q1").json.toString())
        assertEquals("""{"type":"queue_take_back","id":"q1","discard":true}""", ChatClientMessage.QueueTakeBack("q1", true).json.toString())
    }
}
