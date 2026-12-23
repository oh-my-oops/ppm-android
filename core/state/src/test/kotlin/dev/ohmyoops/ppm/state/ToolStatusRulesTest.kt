package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.ChatEvent
import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.state.ToolRowRules.Status
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The cases of the web's `chat-run.test.tsx`, "a call's state" (ppm/289). */
class ToolStatusRulesTest {
    private fun resource(name: String): JsonElement =
        Json.parseToJsonElement(javaClass.classLoader!!.getResource(name)!!.readText())

    private fun call(
        name: String = "Bash",
        output: String? = null,
        isError: Boolean = false,
        bgStatus: String? = null,
        running: Boolean = false,
        unknown: Boolean = false,
        impliedDone: Boolean = false,
        answered: Boolean = false,
        input: JsonElement = JsonObject(emptyMap()),
        id: String = "a",
    ) = ToolStatusRules.of(
        ToolBlock(id, name, input, result = output?.let { ToolOutcome(it, isError) }, bgStatus = bgStatus),
        running = running, unknown = unknown, impliedDone = impliedDone, answered = answered,
    )

    @Test
    fun readsItFromTheRecord() {
        assertEquals(Status.RUNNING, call(running = true))
        assertEquals(Status.DONE, call(output = "ok"))
        assertEquals(Status.ERROR, call(output = "boom", isError = true))
        assertEquals(Status.STOPPED, call())
        assertEquals(Status.DONE, call(impliedDone = true))
        assertEquals(Status.DONE, call(answered = true))
        assertEquals(Status.STOPPED, call(bgStatus = "stopped", output = "ok"))
        assertEquals(Status.ERROR, call(bgStatus = "failed"))
    }

    @Test
    fun aRecordReadBeforeItsTurnEndedSaysNoResult() {
        assertEquals(Status.NO_RESULT, call(unknown = true))
        assertEquals(Status.NO_RESULT, call(unknown = true, running = true))
        assertEquals(Status.DONE, call(unknown = true, output = "ok"))
    }

    @Test
    fun aCommandKilledByTheClisShutdownSaysStopped() {
        val note = "This command was cut off: it was killed while Claude Code was shutting down, so any exit code comes from the kill."
        assertEquals(Status.STOPPED, call(output = "Exit code 137\nstill running\n\n$note", isError = true))
        // A command that only prints those words failed on its own.
        assertEquals(Status.ERROR, call(output = "Exit code 1\ngrep: $note", isError = true))
    }

    @Test
    fun theClisNotesAreTheWebs() {
        val web = resource("tool-status-web-notes.json").jsonObject.getValue("notes").jsonArray.map { it.jsonPrimitive.content }
        assertEquals(10, web.size)
        assertEquals(web, ToolStatusRules.CLI_INTERRUPT_NOTES)
    }

    @Test
    fun theClisOwnInterruptNotesSayStoppedARefusalDoesNot() {
        val web = resource("tool-status-web-notes.json").jsonObject.getValue("notes").jsonArray.map { it.jsonPrimitive.content }
        for (note in web) {
            val expected = when {
                note.startsWith("[Tool call result not in this copy") -> Status.NO_RESULT
                note.startsWith("The user doesn't want") -> Status.ERROR
                else -> Status.STOPPED
            }
            assertEquals(note, expected, call(output = note, isError = true))
            // Without the error flag it is an answer like any other.
            assertEquals(note, Status.DONE, call(output = note))
        }
    }

    /** The events exactly as ppm-server emits them. */
    private fun states(case: String, running: Boolean = false): List<Status> {
        val events = resource("codex-calls-without-results.json").jsonObject.getValue(case).jsonObject.getValue("events").jsonArray
            .map(ChatEvent::from)
        val turn = TurnBuilder(live = false)
        events.forEach(turn::add)
        return turn.blocks.filterIsInstance<ChatBlock.Tool>().map { ToolStatusRules.of(it.tool, running = running) }
    }

    @Test
    fun aCodexItemPpmHasNoCardForIsDone() {
        assertEquals(listOf(Status.DONE, Status.DONE, Status.DONE), states("historyItems"))
        assertEquals(List(4) { Status.DONE }, states("windowItems"))
        assertEquals(List(4) { Status.DONE }, states("windowItems", running = true))
    }

    @Test
    fun aRecordAnOldRolloutNeverWritesAnOutputForIsDone() {
        assertEquals(listOf(Status.DONE), states("legacyHistory"))
        assertEquals(listOf(Status.DONE), states("legacyWindow"))
    }

    @Test
    fun aSpawnedAgentThatHasNotReportedSaysStoppedOnlyWhenItWasInterrupted() {
        assertEquals(listOf(Status.NO_RESULT, Status.NO_RESULT, Status.STOPPED), states("agents"))
        assertEquals(listOf(Status.RUNNING, Status.RUNNING, Status.STOPPED), states("agents", running = true))
    }

    @Test
    fun aCodexItemsOwnStatusIsRead() {
        fun item(status: String?) = JsonObject(
            listOfNotNull("type" to JsonPrimitive("x_item"), "id" to JsonPrimitive("a"), status?.let { "status" to JsonPrimitive(it) }).toMap(),
        )
        assertEquals(Status.ERROR, call("x_item", input = item("failed")))
        assertEquals(Status.ERROR, call("x_item", input = item("declined")))
        assertEquals(Status.DONE, call("x_item", input = item(null)))
        assertEquals(Status.RUNNING, call("x_item", input = item("inProgress"), running = true))
        assertEquals(Status.STOPPED, call("x_item", input = item("in_progress")))
        // Cut at 8 KB it no longer parses, and is still this item's text.
        assertEquals(Status.DONE, call("x_item", input = JsonPrimitive("""{"type":"x_item","id":"a","data":"qqq""")))
        // Somebody else's object is no record of this call.
        assertEquals(Status.STOPPED, call("x_item", input = item(null), id = "b"))
    }
}
