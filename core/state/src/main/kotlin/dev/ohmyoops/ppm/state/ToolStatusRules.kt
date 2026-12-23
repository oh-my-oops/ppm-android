package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.state.ToolRowRules.Status
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What state a tool call is in, read from what was recorded (ppm/289, the web's `tool-status.ts`):
 * "Stopped" comes from the CLI's own note or from a turn that ended without an answer, never from
 * how long nothing happened.
 */
object ToolStatusRules {
    /** What the Claude CLI writes as the result of a call it did not let finish: the web's own list. */
    val CLI_INTERRUPT_NOTES: List<String> = listOf(
        "[Request interrupted by user]",
        "[Request interrupted: the session ended before this agent finished. Nobody asked it to stop.]",
        "[Agent call interrupted: the process running this conversation stopped before this agent finished, so it returned no result. Nobody asked it to stop.]",
        "[Request interrupted by user for tool use]",
        "[Tool call did not complete: the turn was ended to deliver the message that follows. Nothing refused it; re-run it if still needed.]",
        "[Tool call interrupted: the session ended before this call's result was recorded, so its outcome is unknown. Check whether it took effect before relying on it or running it again.]",
        "[Tool call result not in this copy: this session was copied from another session before that session recorded this call's result. The call may have finished there, may still be running there, or may never have run. Check whether it took effect before relying on it or running it again.]",
        "The user doesn't want to take this action right now. STOP what you are doing and wait for the user to tell you how to proceed.",
        "[Tool call skipped: the turn was stopped before this call ran, by the check whose denial is on another call in this batch. Nothing refused this call and it had no effects; re-run it if still needed.]",
        "[Tool call skipped: the turn ended to deliver the message that follows before this call ran. Nothing refused it; re-run it if still needed.]",
    )

    /** Not an interruption: the call's outcome is simply not in this copy of the session. */
    private const val NOT_IN_COPY = "[Tool call result not in this copy"

    /** A command the CLI killed on its way out: it keeps the kill's exit code and says so after the output. */
    private const val CUT_OFF = "\n\nThis command was cut off: it was killed while Claude Code was shutting down"

    /** A refusal is the reader's own answer to the call, so it stays a failure. */
    private const val REFUSAL = "The user doesn't want"

    /** Codex record types whose output, if there is one, is never filed under them. */
    private val RESULTLESS_CALLS = setOf("web_search_call", "tool_search_call", "image_generation_call")

    /**
     * [running]: the turn that made the call is still running. [unknown]: the record was read before
     * the turn ended, so how it ended is not in it. [impliedDone]: something later could only have
     * happened once this call finished. [answered]: a question answered or a request allowed, which
     * has no result of its own.
     */
    fun of(tool: ToolBlock, running: Boolean, unknown: Boolean = false, impliedDone: Boolean = false, answered: Boolean = false): Status {
        if (tool.bgStatus == "stopped") return Status.STOPPED
        if (tool.bgStatus == "failed") return Status.ERROR
        val result = tool.result
        if (result != null) return if (!result.isError) Status.DONE else interruption(result.output) ?: Status.ERROR
        if (answered || impliedDone) return Status.DONE
        return withoutResult(tool, running)
            ?: if (unknown) Status.NO_RESULT else if (running) Status.RUNNING else Status.STOPPED
    }

    private fun interruption(output: String): Status? = when {
        output.startsWith("Exit code ") && CUT_OFF in output -> Status.STOPPED
        output.startsWith(NOT_IN_COPY) -> Status.NO_RESULT
        output.startsWith(REFUSAL) -> null
        CLI_INTERRUPT_NOTES.any(output::startsWith) -> Status.STOPPED
        else -> null
    }

    /**
     * What a Codex call says when its record never carries a result, so that a missing one says
     * nothing about whether it was stopped. Null: a result is due.
     */
    private fun withoutResult(tool: ToolBlock, running: Boolean): Status? {
        // A spawned agent reports only once it completed or failed.
        if (tool.name == "Agent" && tool.toolUseId?.startsWith("subagent-") == true) {
            return if (tool.interrupted) Status.STOPPED else if (running) Status.RUNNING else Status.NO_RESULT
        }
        if (tool.name in RESULTLESS_CALLS) return Status.DONE
        val item = codexItem(tool) ?: return null
        // Listed only once it ran, so it is done unless it says otherwise.
        return when (item["status"].string) {
            "failed", "declined" -> Status.ERROR
            "inProgress", "in_progress" -> null
            else -> Status.DONE
        }
    }

    /**
     * The item of a Codex call PPM has no card for: the input itself, or in the Agent-session window
     * the same as redacted JSON text, which is cut at 8 KB and then no longer parses.
     */
    private fun codexItem(tool: ToolBlock): JsonObject? {
        var item: JsonElement = tool.input
        val text = (item as? JsonPrimitive)?.takeIf { it.isString }?.content
        if (text != null) {
            item = runCatching { Json.parseToJsonElement(text) }.getOrNull() ?: run {
                val cut = text.startsWith("{") && "\"type\":" + JsonPrimitive(tool.name) in text &&
                    "\"id\":" + JsonPrimitive(tool.toolUseId) in text
                return if (cut) JsonObject(emptyMap()) else null
            }
        }
        return (item as? JsonObject)?.takeIf { it["type"].string == tool.name && it["id"].string == tool.toolUseId }
    }
}
