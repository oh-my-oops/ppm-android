package dev.ohmyoops.ppm.chat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/*
 * The header line of the PPM Assistant's `card_lookup` (`ppm-tool-summaries-assistant-cards.ts`): one
 * card looked up — its title and how the user answered it, with Open chat for the chat it came from —
 * or the list of the cards the user answered last.
 *
 * Everything comes from an AI or from a tool's output, so every field is checked; a refusal (plain
 * text) or an answer of another shape gives a line from the input alone.
 */

private val PROVIDER_FREE_SESSION = Regex("""^[A-Za-z0-9_-]{1,128}$""")

/** How the user answered, in a few words, from the tool's `answer` facts; null when there is none. */
internal fun cardAnswerWords(answer: JsonElement?): String? {
    if (answer !is JsonObject) return null
    val label = str(answer["label"])
    return when (str(answer["what"])) {
        "ok" -> "OK"
        "choice" -> if (label != null) "chose “${oneLine(label, 40)}”" else "chose a choice"
        "reply" -> "replied"
        "allowed" -> "allowed"
        "denied" -> "denied"
        "answered" -> "answered"
        "skipped" -> "skipped"
        "dismissed" -> "dismissed"
        "withdrawn" -> "withdrawn"
        else -> null
    }
}

private fun cardRef(args: JsonObject): String? = str(args["card"])?.let { oneLine(it.take(8), 8) }

private fun objects(v: JsonElement?): List<JsonObject>? = (v as? JsonArray)?.filterIsInstance<JsonObject>()

private fun lookup(ctx: PpmToolContext): PpmToolSummary {
    val answer = jsonAnswer(ctx.text)
    val ref = cardRef(ctx.args)
    if (ref == null) {
        val list = objects(answer?.get("answered"))
            ?: return PpmToolSummary(labelFor(ctx, "List answered cards", "Listed answered cards"))
        val latest = list.firstOrNull()
        val title = str(latest?.get("title"))
        return PpmToolSummary(
            label = "Listed answered cards",
            detail = if (list.isNotEmpty()) joinParts(title?.let { "latest: “${oneLine(it, 50)}”" }, cardAnswerWords(latest?.get("answer"))) else "none yet",
            badge = plural(list.size.toLong(), "card"),
        )
    }
    val matches = objects(answer?.get("matches"))
    if (matches != null) {
        return PpmToolSummary("Looked up card", "$ref…: several cards match", "${matches.size} ${if (matches.size == 1) "match" else "matches"}")
    }
    val card = answer?.get("card") as? JsonObject
    if (card != null) {
        val title = str(card["title"])
        val chat = str(card["chat"])
        val project = str(card["project"])
        return PpmToolSummary(
            label = "Looked up card",
            detail = joinParts(
                title?.let { "“${oneLine(it, 60)}”" } ?: ref,
                cardAnswerWords(card["answer"]) ?: if (str(card["status"]) == "open") "still waiting" else null,
            ),
            session = chat?.takeIf { PROVIDER_FREE_SESSION.matches(it) }?.let { PpmToolSessionLink(it, project = project) },
        )
    }
    return PpmToolSummary(labelFor(ctx, "Look up card", "Looked up card"), ref)
}

/** The line for one of these tools, or null for any other tool. */
internal fun assistantCardToolSummary(ctx: PpmToolContext): PpmToolSummary? = if (ctx.tool == "card_lookup") lookup(ctx) else null
