package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The header line of the journal tools (`journal_append`, `journal_read`, `journal_write_section`,
 * `work_stats`; `ppm-tool-summaries-journal.ts`) with the page the call wrote or read to open, and
 * of a manager chat's Spec mode tools (`manager_spec_*`; `ppm-tool-summaries-manager-specs.ts`).
 */

/** The entry's kind as the card names it (the page itself says it in the journal's language). */
private val KIND = mapOf("done" to "Done", "decision" to "Decision", "blocker" to "Blocker", "note" to "Note")

private val DAY = Regex("""^\d{4}-\d{2}-\d{2}$""")

/** `Added to <project>'s journal for <day>:` */
private val ADDED = Regex("""^Added to (.+)'s journal for (\d{4}-\d{2}-\d{2}):""")

/** `Wrote the "<section>" section of <project>'s journal for <day> (revision n).` */
private val WROTE = Regex("""^Wrote the "(.+)" section of (.+)'s journal for (\d{4}-\d{2}-\d{2})""")

/** `## <project> — <day> (revision n)`: one page of a read. */
private val READ_PAGE = Regex("""^## .+\(revision \d+\)$""", RegexOption.MULTILINE)

private fun dayArg(ctx: PpmToolContext, key: String): String? =
    str(ctx.args[key])?.takeIf { DAY.matches(it) || it == "today" || it == "yesterday" }

/** What days a read or stats call asked for: "2026-11-27", "2026-11-20 → 2026-11-27", or nothing (today). */
private fun rangeOf(ctx: PpmToolContext): String? {
    dayArg(ctx, "day")?.let { return it }
    val from = dayArg(ctx, "from") ?: return null
    return "$from → ${dayArg(ctx, "to") ?: "today"}"
}

private fun append(ctx: PpmToolContext): PpmToolSummary {
    val kind = str(ctx.args["kind"])?.let { KIND[it] }
    val text = str(ctx.args["text"])
    val m = if (ctx.ok) ADDED.find(ctx.text.trim()) else null
    return PpmToolSummary(
        label = labelFor(ctx, "Add to journal", "Added to journal"),
        detail = joinParts(kind, text?.let { oneLine(it, 80) }),
        journal = m?.let { PpmToolJournalLink(it.groupValues[2], it.groupValues[1]) },
    )
}

private fun read(ctx: PpmToolContext): PpmToolSummary {
    val all = str(ctx.args["project"]) == "all"
    val pages = if (ctx.ok) READ_PAGE.findAll(ctx.text).count().toLong() else null
    val day = dayArg(ctx, "day")
    return PpmToolSummary(
        label = labelFor(ctx, "Read journal", "Read journal"),
        detail = joinParts(if (all) "all projects" else null, rangeOf(ctx) ?: "today"),
        badge = pages?.let { if (it == 0L) "nothing written" else plural(it, "page") },
        journal = if (ctx.ok && day != null && DAY.matches(day)) PpmToolJournalLink(day, if (all) "all" else null) else null,
    )
}

private fun writeSection(ctx: PpmToolContext): PpmToolSummary {
    val section = str(ctx.args["section"])
    val m = if (ctx.ok) WROTE.find(ctx.text.trim()) else null
    val day = m?.groupValues?.get(3) ?: dayArg(ctx, "day")
    val text = (ctx.args["text"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    return PpmToolSummary(
        label = labelFor(ctx, "Write journal section", "Wrote journal section"),
        detail = joinParts(section?.let { "“${oneLine(it, 40)}”" }, day, if (text != null && text.isBlank()) "emptied" else null),
        journal = m?.let { PpmToolJournalLink(it.groupValues[3], it.groupValues[2]) },
    )
}

private fun stats(ctx: PpmToolContext): PpmToolSummary {
    val answer = if (ctx.ok) jsonAnswer(ctx.text) else null
    val chatsObj = answer?.get("chats") as? JsonObject
    val chats = (chatsObj?.get("chats") as? JsonArray)?.let { list ->
        list.size + ((chatsObj["more"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()?.toInt() ?: 0)
    }
    val tasks = (answer?.get("tasks") as? JsonObject)?.takeIf { (it["enabled"] as? JsonPrimitive)?.let { e -> !e.isString && e.content == "true" } == true }
    fun count(key: String) = (tasks?.get(key) as? JsonArray)?.size ?: 0
    val taskLine = tasks?.let {
        joinParts(
            count("overdue").takeIf { it > 0 }?.let { "$it overdue" },
            count("stuck").takeIf { it > 0 }?.let { "$it stuck" },
            count("waiting").takeIf { it > 0 }?.let { "$it waiting" },
        )
    }
    val from = str(answer?.get("from"))
    val to = str(answer?.get("to"))
    val range = if (from != null && to != null) (if (from == to) from else "$from → $to") else rangeOf(ctx) ?: "today"
    return PpmToolSummary(
        label = labelFor(ctx, "Get work stats", "Read work stats"),
        detail = joinParts(range, taskLine),
        badge = chats?.let { plural(it.toLong(), "chat") },
    )
}

internal fun journalToolSummary(ctx: PpmToolContext): PpmToolSummary? = when (ctx.tool) {
    "journal_append" -> append(ctx)
    "journal_read" -> read(ctx)
    "journal_write_section" -> writeSection(ctx)
    "work_stats" -> stats(ctx)
    else -> null
}

// Manager chats' Spec mode tools (`ppm-tool-summaries-manager-specs.ts`)

private val PHASE_FILE = mapOf("requirements" to "requirements", "design" to "design", "tasks" to "tasks", "drawing" to "UI drawing")

/** The answer's first line, and the JSON object after it when there is one. */
private fun answerOf(text: String): Pair<String?, JsonObject?> {
    val raw = text.trim()
    if (raw.isEmpty()) return null to null
    val nl = raw.indexOf('\n')
    if (nl < 0) return raw to null
    return raw.substring(0, nl) to (WireJson.parseOrNull(raw.substring(nl + 1)) as? JsonObject)
}

/** A refused or failed call: its first line, so the card says why rather than nothing. */
private fun refusal(ctx: PpmToolContext): String? =
    if (ctx.isError) answerOf(ctx.text).first?.takeIf { it.isNotEmpty() }?.let { oneLine(it, 80) } else null

/** JavaScript's truthiness of a JSON value. */
private fun truthy(v: JsonElement?): Boolean = when (v) {
    null, JsonNull -> false
    is JsonPrimitive -> if (v.isString) v.content.isNotEmpty() else v.content != "false" && v.content != "0"
    else -> true
}

private fun reasonOf(ctx: PpmToolContext): String? = str(ctx.args["reason"])?.let { oneLine(it, 60) }

private fun specStatus(ctx: PpmToolContext): PpmToolSummary {
    val slug = str(ctx.args["slug"])
    val data = if (ctx.ok) answerOf(ctx.text).second else null
    var badge: String? = null
    var detail: String? = slug
    val specs = data?.get("specs") as? JsonArray
    val spec = data?.get("spec") as? JsonObject
    if (specs != null) {
        val waiting = specs.count { s -> truthy((s as? JsonObject)?.get("waitingForReview")) }
        badge = joinParts(plural(specs.size.toLong(), "spec"), if (waiting > 0) "$waiting waiting" else null)
    } else if (spec != null) {
        val waiting = (spec["waitingForReview"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        detail = joinParts(str(spec["title"]) ?: slug, waiting?.let { "${PHASE_FILE[it] ?: it} waiting" })
    }
    return PpmToolSummary(labelFor(ctx, "Read specs", "Read specs"), detail ?: refusal(ctx), badge)
}

private fun specReview(ctx: PpmToolContext): PpmToolSummary {
    val phase = str(ctx.args["phase"])
    val (present, past) = when (str(ctx.args["decision"])) {
        "approve" -> "Approve spec document" to "Approved spec document"
        "request_changes" -> "Request spec changes" to "Requested spec changes"
        "leave_to_user" -> "Leave spec to you" to "Left spec to you"
        else -> "Review spec" to "Reviewed spec"
    }
    return PpmToolSummary(
        labelFor(ctx, present, past),
        refusal(ctx) ?: joinParts(str(ctx.args["slug"]), phase?.let { PHASE_FILE[it] ?: it }, reasonOf(ctx)),
    )
}

private fun specTask(ctx: PpmToolContext): PpmToolSummary {
    val reset = str(ctx.args["action"]) == "reset"
    val id = str(ctx.args["task"])
    return PpmToolSummary(
        if (reset) labelFor(ctx, "Reset spec task", "Reset spec task") else labelFor(ctx, "Run spec task", "Ran spec task"),
        refusal(ctx) ?: joinParts(str(ctx.args["slug"]), id?.let { "task $it" }, reasonOf(ctx)),
    )
}

private fun specRun(ctx: PpmToolContext): PpmToolSummary {
    val action = str(ctx.args["action"])
    val confirm = (ctx.args["confirm"] as? JsonPrimitive)?.takeIf { !it.isString }?.content == "true"
    val preview = !confirm && action != "stop"
    val (present, past) = when (action) {
        "stop" -> "Stop spec run" to "Stopped spec run"
        "check_suite" -> "Check test suite" to (if (preview) "Previewed suite check" else "Checked test suite")
        else -> "Run all spec tasks" to (if (preview) "Previewed Run all" else "Started Run all")
    }
    val mode = if (action == "run_all") (if (str(ctx.args["mode"]) == "sessions") "task chats" else "spec chat") else null
    return PpmToolSummary(
        labelFor(ctx, present, past),
        refusal(ctx) ?: joinParts(str(ctx.args["slug"]), mode, reasonOf(ctx)),
        badge = if (ctx.ok && preview) "preview" else null,
    )
}

private fun specSetup(ctx: PpmToolContext): PpmToolSummary {
    val action = str(ctx.args["action"])
    val sessionId = str(ctx.args["session_id"])
    val (present, past) = when (action) {
        "checks" -> "Switch spec checks" to "Switched spec checks"
        "attach" -> "Attach chat to spec" to "Attached chat to spec"
        "create" -> "Create spec" to "Created spec"
        else -> "Set up spec" to "Set up spec"
    }
    val about = if (action == "create") str(ctx.args["title"])?.let { "“${oneLine(it, 50)}”" } else str(ctx.args["slug"])
    val checks = if (action == "checks") {
        when (str(ctx.args["checks"])) {
            "thorough" -> "Thorough TDD"
            "standard" -> "Standard"
            else -> null
        }
    } else {
        null
    }
    return PpmToolSummary(
        labelFor(ctx, present, past),
        refusal(ctx) ?: joinParts(about, checks, reasonOf(ctx)),
        session = if (sessionId != null && (action == "attach" || action == "create")) PpmToolSessionLink(sessionId) else null,
    )
}

internal fun managerSpecToolSummary(ctx: PpmToolContext): PpmToolSummary? = when (ctx.tool) {
    "manager_spec_status" -> specStatus(ctx)
    "manager_spec_review" -> specReview(ctx)
    "manager_spec_task" -> specTask(ctx)
    "manager_spec_run" -> specRun(ctx)
    "manager_spec_setup" -> specSetup(ctx)
    else -> null
}
