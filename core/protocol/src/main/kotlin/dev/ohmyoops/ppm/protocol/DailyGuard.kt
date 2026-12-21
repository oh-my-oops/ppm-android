package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/**
 * An account's Daily guard as the server answers it in the account's usage (`dailyGuard`,
 * `shared/daily-guard.ts` of ppm-rs, ppm/232): the same keys for Claude, Codex and Antigravity.
 * The server counts the weekdays by its own calendar, so the app only draws it and never works it
 * out. The key is absent when the account reports no running weekly window; [from] answers null
 * then, and the card shows no block and no switch.
 */
data class DailyGuard(
    /** The account's switch, already read with its provider's default. */
    val enabled: Boolean,
    /** Weekday 0 to 5. */
    val day: Int,
    /** Today's allowance and what is used of the week, 0 to 1. */
    val cap: Double,
    val used: Double,
    /** `used >= cap`; the guard is holding turns back only while [enabled] too. */
    val blocked: Boolean,
    /** The words a refused turn carries. */
    val message: String,
    /** Antigravity only: each model group that has a weekly window, in the order Gemini, Claude and GPT. */
    val groups: List<DailyGuardGroup> = emptyList(),
) {
    /** Red when the guard is on and holding turns back: for Antigravity any group, whichever the top level says. */
    val held: Boolean
        get() = if (groups.isEmpty()) enabled && blocked else groups.any { it.guard.enabled && it.guard.blocked }

    companion object {
        fun from(value: JsonElement?): DailyGuard? {
            if (value.obj == null) return null
            val enabled = value["enabled"].bool ?: return null
            val cap = value["cap"].double ?: return null
            val used = value["used"].double ?: return null
            val groups = listOf("gemini" to "Gemini", "claudeGpt" to "Claude and GPT").mapNotNull { (key, name) ->
                from(value["groups"][key])?.let { DailyGuardGroup(name, it) }
            }
            return DailyGuard(
                enabled = enabled,
                day = value["day"].int ?: 0,
                cap = cap,
                used = used,
                blocked = value["blocked"].bool == true,
                message = value["message"].string.orEmpty(),
                groups = groups,
            )
        }
    }
}

/** One Antigravity model group's reading, named as the card names it. */
data class DailyGuardGroup(val name: String, val guard: DailyGuard)
