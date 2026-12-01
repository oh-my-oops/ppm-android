package dev.ohmyoops.ppm.chat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * The header line of the agent org chart's tools, read from the call's arguments and from what they
 * answer (`ppm-tool-summaries-org.ts`): `org_rules_propose`, `org_member_update` and the PPM
 * Assistant's `org_overview`. Everything comes from an AI or from a tool's output, so every field is
 * checked; a plain-text refusal (which is how the tools say no) has no JSON in it and gives a line
 * from the input alone.
 */

private val SCOPE_WORDS = mapOf(
    "project" to "project rules", "dept" to "department rules", "reports" to "rules for its reports", "self" to "its own rules",
)

/** A scope as the AI asked for it, in words. */
private fun scopeWords(ctx: PpmToolContext): String? = str(ctx.args["scope"])?.let { SCOPE_WORDS[it] ?: oneLine(it, 20) }

private fun bool(v: kotlinx.serialization.json.JsonElement?): Boolean? =
    (v as? JsonPrimitive)?.takeIf { !it.isString }?.content?.let { if (it == "true") true else if (it == "false") false else null }

private fun propose(ctx: PpmToolContext): PpmToolSummary {
    val answer = jsonAnswer(ctx.text)
    val where = str(answer?.get("layer"))?.let { oneLine(it, 40) } ?: scopeWords(ctx)
    if (answer != null && bool(answer["held"]) == true) {
        // Only the lines that wait (`waiting`) are held when the rest of the change applied.
        val waiting = (answer["waiting"] as? JsonArray)?.size ?: 0
        return PpmToolSummary(
            if (bool(answer["applied"]) == true) "Changed rules" else "Proposed a rule change",
            where,
            if (waiting > 0) "${plural(waiting.toLong(), "line")} wait for the user" else "waits for the user",
        )
    }
    if (answer != null && bool(answer["applied"]) == true) {
        // An older answer said only how many lines it added (`lines`).
        val added = posInt(answer["added"]) ?: posInt(answer["lines"])
        val removed = posInt(answer["removed"])
        if (removed != null) return PpmToolSummary("Changed rules", where, "+${added ?: 0} −$removed")
        return PpmToolSummary("Added rules", where, added?.let { plural(it, "line") })
    }
    if (answer != null && bool(answer["applied"]) == false) return PpmToolSummary("Proposed rules", where, "no change")
    return PpmToolSummary(labelFor(ctx, "Propose rules", "Proposed rules"), where)
}

private val FIELDS = setOf("Title", "Icon", "Reports to", "Department", "Archived")

private fun quoted(v: String?): String? = v?.let { "“${oneLine(it, 50)}”" }

private fun memberUpdate(ctx: PpmToolContext): PpmToolSummary {
    // Read on an error too: a refused or stale card answers `{ done: false, outcome }` as an error.
    val answer = jsonAnswer(ctx.text)
    val agent = answer?.get("agent") as? JsonObject
    val session = (str(agent?.get("session")) ?: str(ctx.args["session"]))?.let { PpmToolSessionLink(it) }
    if (answer != null && bool(answer["updated"]) == true && agent != null) {
        val changed = (agent["changed"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
            .filter { it in FIELDS }
        val archived = "Archived" in changed
        return PpmToolSummary(
            label = if (archived) "Archived agent" else "Changed agent",
            detail = joinParts(quoted(str(agent["title"])), changed.takeIf { it.isNotEmpty() && !archived }?.joinToString(", ")?.lowercase()),
            session = session,
        )
    }
    val outcome = if (answer != null && bool(answer["done"]) == false) str(answer["outcome"]) else null
    val asked = listOf("title", "icon", "superior", "department").filter { ctx.args.containsKey(it) }
    return PpmToolSummary(
        label = if (bool(ctx.args["archive"]) == true) labelFor(ctx, "Archive agent", "Archived agent") else labelFor(ctx, "Change agent", "Changed agent"),
        detail = joinParts(quoted(str(ctx.args["title"])), asked.takeIf { it.isNotEmpty() }?.joinToString(", ")),
        badge = outcome?.let { oneLine(it.replace('_', ' '), 20) },
        session = session,
    )
}

/** One agent line of the overview: `<n>. <title> · <state> · session <id>`. */
private val AGENT_LINE = Regex("""^\s*(?:└ )?\d+\. .+ · session \S+""")

private fun overview(ctx: PpmToolContext): PpmToolSummary {
    val project = str(ctx.args["project"])?.let { oneLine(it, 40) }
    if (!ctx.ok) return PpmToolSummary("Show agent team", project)
    val agents = ctx.text.split("\n").count { AGENT_LINE.containsMatchIn(it) }.toLong()
    val none = ctx.text.contains("has no agents yet")
    return PpmToolSummary("Showed agent team", project, if (agents > 0 || none) plural(agents, "agent") else null)
}

internal fun orgToolSummary(ctx: PpmToolContext): PpmToolSummary? = when (ctx.tool) {
    "org_rules_propose" -> propose(ctx)
    "org_member_update" -> memberUpdate(ctx)
    "org_overview" -> overview(ctx)
    else -> null
}
