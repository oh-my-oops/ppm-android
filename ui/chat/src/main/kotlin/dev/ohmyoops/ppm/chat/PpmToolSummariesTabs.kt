package dev.ohmyoops.ppm.chat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/*
 * The header lines of ppm-rs's own tools on the tab server (`ppm-tool-summaries-tabs.ts`,
 * `-logs.ts`, `-next-step.ts`) and of `open_for_user` on the sessions server
 * (`ppm-tool-summaries-sessions.ts`). Each reads the call's arguments and, when it answered, its
 * JSON answer; an answer that cannot be read leaves a line from the arguments alone.
 */

private fun strings(v: Any?): List<String> = (v as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

private fun objects(v: Any?): List<JsonObject>? = (v as? JsonArray)?.mapNotNull { it as? JsonObject }

private fun onDevice(ctx: PpmToolContext): String? = str(ctx.args["device"])?.let { "on " + oneLine(it, 30) }

/** `list_tabs`: how many tabs on how many devices, and how many devices did not answer. */
private fun listTabs(ctx: PpmToolContext): PpmToolSummary {
    val label = labelFor(ctx, "List tabs", "Listed tabs")
    val answer = if (ctx.ok) jsonAnswer(ctx.text) else null
    val devices = objects(answer?.get("devices")) ?: return PpmToolSummary(label, onDevice(ctx))
    val tabs = devices.sumOf { (it["tabs"] as? JsonArray)?.size ?: 0 }
    val silent = (answer?.get("unanswered") as? JsonArray)?.size ?: 0
    return PpmToolSummary(label, plural(tabs.toLong(), "tab") + " on " + plural(devices.size.toLong(), "device") + (if (silent > 0) ", $silent silent" else ""))
}

/** `close_tabs`: what was asked, then how many closed, skipped or were not found. */
private fun closeTabs(ctx: PpmToolContext): PpmToolSummary {
    val ids = strings(ctx.args["tabIds"])
    val asked = if (ids.isNotEmpty()) listOfNotNull(plural(ids.size.toLong(), "tab"), onDevice(ctx)).joinToString(" ") else onDevice(ctx)
    val answer = if (ctx.ok) jsonAnswer(ctx.text) else null
    val results = objects(answer?.get("results")) ?: return PpmToolSummary(labelFor(ctx, "Close tabs", "Closed tabs"), asked)
    fun count(outcome: String) = results.count { str(it["outcome"]) == outcome }
    val closed = count("closed")
    val skipped = count("skipped")
    val missing = count("not_found")
    val parts = listOfNotNull("Closed " + plural(closed.toLong(), "tab"), if (skipped > 0) "skipped $skipped" else null, if (missing > 0) "$missing not found" else null)
    return PpmToolSummary("Close tabs", parts.joinToString(", "))
}

/** `ppm_logs_search`: what was searched (pattern, source, level) and how many lines came back. */
private fun logsSearch(ctx: PpmToolContext): PpmToolSummary {
    val label = labelFor(ctx, "Search logs", "Searched logs")
    val pattern = str(ctx.args["pattern"])
    val source = str(ctx.args["source"])
    val level = str(ctx.args["level"])
    val searched = joinParts(
        pattern?.let { "“" + oneLine(it, 40) + "”" },
        source?.takeIf { it != "all" }?.let { oneLine(it, 12) },
        level?.let { oneLine(it, 8) + " and above" },
    )
    val answer = if (ctx.ok) jsonAnswer(ctx.text) else null
    val returned = (answer?.get("returned") as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull?.takeIf { it >= 0 }
    return PpmToolSummary(label, joinParts(searched, returned?.let { plural(it.toLong(), "line") }))
}

/** How `next_step`'s answer opens when a box is refused because the turn has no answer yet (`shared/next-step.ts`). */
private const val NEXT_STEP_NO_ANSWER = "Not shown: your turn has no answer text after its last tool call"

/**
 * `next_step`: the question and its replies (the recommendation first), else the recap. Read from the arguments: the
 * answer only says whether it was shown. One refused for want of an answer is the AI's to fix, so it is a quiet line.
 */
private fun nextStep(ctx: PpmToolContext): PpmToolSummary {
    if (ctx.text.startsWith(NEXT_STEP_NO_ANSWER)) return PpmToolSummary("Next step", "not shown, the answer comes first", quiet = true)
    val ask = str(ctx.args["ask"])
    val replies = strings(ctx.args["replies"]).filter { it.isNotBlank() }
    val recap = str(ctx.args["recap"])
    val detail = when {
        ask != null -> joinParts(oneLine(ask, 60), replies.takeIf { it.isNotEmpty() }?.joinToString(" · ") { oneLine(it, 24) })
        recap != null -> oneLine(recap, 90)
        else -> null
    }
    return PpmToolSummary("Next step", detail)
}

/**
 * `open_for_user`: what a manager opened on the user's screen (a chat by its title, a file by its path)
 * and what came of it — opened, a link sent on Telegram, no device, or why it was refused. The chat it
 * named can be opened from the card.
 */
internal fun openForUser(ctx: PpmToolContext): PpmToolSummary {
    val answer = jsonAnswer(ctx.text)
    val file = str(ctx.args["file"]) ?: str(answer?.get("file"))
    val chat = str(answer?.get("chat")) ?: str(ctx.args["chat"])
    val title = str(answer?.get("title"))
    val what = when {
        file != null -> oneLine(file, 70)
        title != null -> "“" + oneLine(title, 60) + "”"
        chat != null -> oneLine(chat, 40)
        else -> null
    }
    val session = if (file == null && chat != null) PpmToolSessionLink(chat) else null
    val noun = if (file != null) "file" else "chat"
    return when (str(answer?.get("status"))) {
        "opened" -> PpmToolSummary("Opened $noun for you", what, session = session)
        "link_sent" -> PpmToolSummary("Sent link on Telegram", what, session = session)
        "no-device" -> PpmToolSummary("No device to open on", what, session = session)
        "refused", "failed", "timeout" -> PpmToolSummary("Could not open $noun", joinParts(what, str(answer?.get("message"))?.let { oneLine(it, 120) }))
        else -> PpmToolSummary(labelFor(ctx, "Open $noun for you", "Opened $noun for you"), what, session = session)
    }
}

internal fun tabsToolSummary(ctx: PpmToolContext): PpmToolSummary? = when (ctx.tool) {
    "list_tabs" -> listTabs(ctx)
    "close_tabs" -> closeTabs(ctx)
    "ppm_logs_search" -> logsSearch(ctx)
    "next_step" -> nextStep(ctx)
    else -> null
}
