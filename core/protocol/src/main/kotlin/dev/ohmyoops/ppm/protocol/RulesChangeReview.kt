package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/*
 * A held rules change as the user reviews it (`shared/rules-change-review.ts`), read fresh from the
 * layer it belongs to rather than from the card's stored copy (which keeps at most 40 lines, each cut
 * to 500 characters): `GET /api/assistant/cards/<id>/rules-change`. The card in the Assistant and the
 * `/rules-change/<card id>` link on a Telegram card both show it. Read field by field: an absent flag
 * is false, so a server that answers less only offers less.
 */

/** Every line the change adds and removes, in file order, or the whole proposed text when it cannot be compared. */
data class RulesChangeReview(
    /** Still the change waiting on its layer: false once approved, reverted, replaced or overwritten by the user's own edit. */
    val waiting: Boolean,
    /** In file order; null when the change cannot be compared line by line. */
    val changes: List<RulesLine>?,
    /** The whole proposed text, given only when [changes] is null. */
    val proposed: String?,
    /** Some line holds characters that draw nothing; they are shown as `⟨U+XXXX⟩`. */
    val hiddenCharacters: Boolean,
    /** The rules in force moved after an agent proposed this: only Revert can act on it, and nothing is drawn. */
    val baseChanged: Boolean,
) {
    /** Something the card can show whole and put in force with Approve (`shown` in `RulesChangeCard`). */
    val showable: Boolean get() = waiting && (changes != null || proposed != null)

    companion object {
        fun from(json: JsonElement?): RulesChangeReview? {
            if (json?.obj == null) return null
            val changes = json["changes"].array?.mapNotNull { c ->
                val line = c["line"].string ?: return@mapNotNull null
                RulesLine(c["op"].string == "add", line)
            }
            return RulesChangeReview(
                waiting = json["waiting"].bool ?: false,
                changes = changes,
                proposed = json["proposed"].string,
                hiddenCharacters = json["hiddenCharacters"].bool ?: false,
                baseChanged = json["baseChanged"].bool ?: false,
            )
        }
    }
}

/** A `rules_change` card and its held change read whole (`LoadedRulesChange`). */
data class LoadedRulesChange(val card: AssistantCard, val change: RulesChangeReview) {
    companion object {
        fun from(json: JsonElement?): LoadedRulesChange? {
            val card = AssistantCard.from(json["card"]) ?: return null
            val change = RulesChangeReview.from(json["change"]) ?: return null
            return LoadedRulesChange(card, change)
        }
    }
}

/** The card id a `/rules-change/<id>` address names, or null when it is not one (`rulesChangeCardIdFromLocation`). */
fun rulesChangeCardIdFromLocation(path: String): String? = RULES_CHANGE_PATH.matchEntire(path)?.groupValues?.get(1)

private val RULES_CHANGE_PATH = Regex("""^/rules-change/([0-9a-fA-F-]{36})/?$""")
