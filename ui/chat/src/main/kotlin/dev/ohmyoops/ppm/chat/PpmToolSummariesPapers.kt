package dev.ohmyoops.ppm.chat

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

/*
 * The header lines of the signed-paper tools (`ppm-tool-summaries-papers.ts`): `paper_propose`,
 * `paper_use`, `paper_list` and `paper_revoke`. Each names the paper and what it allows, from the
 * answer when there is one and from the arguments otherwise. `blind_check_submit` names the PR, the
 * verdict and the commit it checked.
 */

private val PAPER_ACTIONS = mapOf(
    "claude_limit_reset" to "Claude limit reset",
    "codex_reset_credit" to "Codex reset credit",
)

/** What a proposal asks the user to sign: "Claude limit reset · account a-1". */
private fun proposed(args: JsonObject): String? {
    val call = args["call"] as? JsonObject ?: return null
    val action = str(call["action"])
    return joinParts(
        action?.let { PAPER_ACTIONS[it] ?: oneLine(it, 30) },
        str(call["accountId"])?.let { "account ${oneLine(it, 24)}" },
    )
}

private val VERDICTS = mapOf("match" to "matches", "differs" to "differs", "unsure" to "unsure")

/** What a blind check looked at and found: "org/repo #12 · matches · abc1234". */
private fun checked(args: JsonObject): String? {
    val repo = str(args["repo"])?.let { oneLine(it, 40) }
    val number = (args["pr"] as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull }?.doubleOrNull
        ?.takeIf { it > 0 && it == Math.floor(it) && it < 9e15 }?.toLong()
    val pr = number?.let { "#$it" }
    return joinParts(
        if (repo != null && pr != null) "$repo $pr" else repo ?: pr,
        str(args["verdict"])?.let { VERDICTS[it] ?: oneLine(it, 20) },
        str(args["commit"])?.take(7),
    )
}

internal fun paperToolSummary(ctx: PpmToolContext): PpmToolSummary? {
    val answer = if (ctx.ok) jsonAnswer(ctx.text) else null
    val paper = str(answer?.get("paper")) ?: str(ctx.args["paper"])
    val allows = str(answer?.get("allows"))?.let { oneLine(it, 70) }
    return when (ctx.tool) {
        "paper_propose" -> PpmToolSummary(
            label = labelFor(ctx, "Ask to sign a paper", "Paper signed"),
            detail = joinParts(paper, allows ?: proposed(ctx.args)),
        )
        "paper_use" -> {
            val left = (answer?.get("usesLeft") as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull }?.doubleOrNull
                ?.takeIf { it >= 0 && it == Math.floor(it) && it < 9e15 }?.toLong()
            PpmToolSummary(
                label = labelFor(ctx, "Present a paper", "Paper presented"),
                detail = joinParts(paper, allows),
                badge = left?.let { "${plural(it, "use")} left" },
            )
        }
        "paper_list" -> PpmToolSummary(
            label = "Read the paper book",
            detail = paper ?: if ((ctx.args["all"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull == true) "all papers" else null,
            badge = (answer?.get("papers") as? JsonArray)?.let { plural(it.size.toLong(), "paper") },
        )
        "paper_revoke" -> PpmToolSummary(
            label = labelFor(ctx, "Revoke a paper", "Paper revoked"),
            detail = joinParts(paper, allows),
        )
        "blind_check_submit" -> PpmToolSummary(
            label = labelFor(ctx, "Record a blind check", "Blind check recorded"),
            detail = checked(ctx.args),
        )
        else -> null
    }
}
