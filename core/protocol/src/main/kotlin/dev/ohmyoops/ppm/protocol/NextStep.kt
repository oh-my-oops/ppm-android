package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/**
 * The next-step box under the last answer (ppm/155, `src/web/lib/next-step.ts`): the AI's short recap,
 * the one question it leaves the person, and one to three reply buttons, the first being its
 * recommendation. Read from `next_step` or the greeting's `nextStep`.
 */
data class NextStepBox(
    val id: String,
    val turnId: String? = null,
    /** Empty when the fallback filled the box. */
    val recap: String = "",
    val ask: String,
    val replies: List<String>,
    /** `tool` or `fallback`. */
    val source: String = "tool",
) {
    companion object {
        const val RECAP_MAX = 300
        const val ASK_MAX = 100
        const val REPLY_MAX = 24
        const val REPLIES_MAX = 3

        private fun line(v: JsonElement?, max: Int): String? {
            val t = v.string?.trim() ?: return null
            return t.takeIf { it.isNotEmpty() && '\n' !in it && it.length <= max }
        }

        /** Anything that is not a box with a question and at least one reply is none (`nextStepFromWire`). */
        fun from(json: JsonElement?): NextStepBox? {
            val id = json["id"].string?.takeIf { it.isNotEmpty() } ?: return null
            val ask = line(json["ask"], ASK_MAX) ?: return null
            val raw = json["replies"].array ?: return null
            val replies = raw.mapNotNull { line(it, REPLY_MAX) }.take(REPLIES_MAX)
            if (replies.isEmpty()) return null
            return NextStepBox(
                id = id,
                turnId = json["turnId"].string,
                recap = json["recap"].string?.trim()?.take(RECAP_MAX).orEmpty(),
                ask = ask,
                replies = replies,
                source = if (json["source"].string == "fallback") "fallback" else "tool",
            )
        }
    }
}

/**
 * A next-message suggestion (`src/web/lib/next-message-suggestion.ts`): the message PPM expects the
 * person to send next, from `next_message_suggestion` or the greeting's `suggestion`.
 */
data class ChatSuggestion(val id: String, val turnId: String? = null, val text: String) {
    companion object {
        /** Null when missing or malformed; the text is trimmed, and whitespace alone is nothing. */
        fun from(json: JsonElement?): ChatSuggestion? {
            val id = json["id"].string?.takeIf { it.isNotEmpty() } ?: return null
            val text = json["text"].string?.trim()?.takeIf { it.isNotEmpty() } ?: return null
            return ChatSuggestion(id, json["turnId"].string?.takeIf { it.isNotEmpty() }, text)
        }
    }
}

/** The settings route of next-message suggestions: GET answers `{ settings, spentTodayUsd }`, PUT any subset. */
const val NEXT_MESSAGE_SUGGESTIONS_PATH = "/api/settings/next-message-suggestions"

/** `GET/PUT /api/settings/next-step`: `{ tool, fallback, daily_budget_usd }`. */
const val NEXT_STEP_SETTINGS_PATH = "/api/settings/next-step"

/** `GET/PUT /api/settings/next-message-suggestions` (`NextMessageSuggestionSettings` + `spentTodayUsd`). */
data class SuggestionSettings(
    val enabled: Boolean,
    val provider: String,
    val model: String,
    val claudeNative: Boolean,
    val dailyBudgetUsd: Double,
    val telegram: Boolean,
    val spentTodayUsd: Double,
) {
    companion object {
        const val DEFAULT_MODEL = "claude-haiku-5-5"
        const val BUDGET_MIN = 0.0
        const val BUDGET_MAX = 20.0

        /** Anything without a settings object is an error, not defaults (`parseResponse`). */
        fun from(json: JsonElement?): SuggestionSettings? {
            val s = json["settings"] as? kotlinx.serialization.json.JsonObject ?: return null
            return SuggestionSettings(
                enabled = s["enabled"].bool == true,
                provider = s["provider"].string?.trim()?.ifEmpty { null } ?: "claude",
                model = s["model"].string?.trim()?.ifEmpty { null } ?: DEFAULT_MODEL,
                claudeNative = s["claude_native"].bool == true,
                dailyBudgetUsd = (s["daily_budget_usd"].double ?: 0.5).coerceIn(BUDGET_MIN, BUDGET_MAX),
                telegram = s["telegram"].bool != false,
                spentTodayUsd = json["spentTodayUsd"].double?.takeIf { it.isFinite() } ?: 0.0,
            )
        }
    }
}

/** `GET/PUT /api/settings/next-step`: `{ tool, fallback, daily_budget_usd, spentTodayUsd }`. */
data class NextStepSettings(val tool: Boolean, val fallback: Boolean, val dailyBudgetUsd: Double, val spentTodayUsd: Double) {
    companion object {
        const val BUDGET_MIN = 0.0
        const val BUDGET_MAX = 20.0

        fun from(json: JsonElement?): NextStepSettings? {
            val tool = json["tool"].bool ?: return null
            val fallback = json["fallback"].bool ?: return null
            val cap = json["daily_budget_usd"].double ?: return null
            return NextStepSettings(tool, fallback, cap, json["spentTodayUsd"].double ?: 0.0)
        }
    }
}
