package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/** `CapWindow` of `shared/account-usage-caps.ts` (ppm-rs): the windows a cap can be set on, by their wire key. */
enum class CapWindow(val key: String, val label: String) {
    Session("session", "5-hour"),
    Weekly("weekly", "Weekly"),
    Fable("fable", "Fable weekly"),
    DailyWeek("dailyWeek", "Weekly per day"),
    Daily5h("daily5h", "5-hour per day"),
    ;

    companion object {
        fun of(key: String?): CapWindow? = entries.firstOrNull { it.key == key }
    }
}

/**
 * What an account record carries as `usageCaps`: a whole percent per window, only the windows
 * that have one. A missing window is 100, which changes nothing (`daily5h` excepted: there 100 is
 * a real cap of one full window a day, and only a missing value means off).
 */
data class UsageCaps(val limits: Map<CapWindow, Int> = emptyMap()) {
    fun isSet(window: CapWindow): Boolean {
        val v = limits[window] ?: return false
        return if (window == CapWindow.Daily5h) v in 1..1000 else v in 1..99
    }

    companion object {
        fun from(value: JsonElement?): UsageCaps? {
            val obj = value.obj ?: return null
            val limits = LinkedHashMap<CapWindow, Int>()
            for (w in CapWindow.entries) obj[w.key].int?.let { limits[w] = it }
            return UsageCaps(limits)
        }
    }
}

/** Why the server holds an account back right now (`CapBlock`). */
data class CapBlock(
    val window: CapWindow,
    val cap: Int,
    /** Percent, as last read. */
    val used: Double,
    val rate: Double?,
    val ageMinutes: Double,
    /** Only the projection crossed the cap, not the reading itself. */
    val early: Boolean,
    val resetsAt: String?,
    val message: String,
) {
    companion object {
        fun from(value: JsonElement?): CapBlock? {
            if (value.obj == null) return null
            val window = CapWindow.of(value["window"].string) ?: return null
            return CapBlock(
                window = window,
                cap = value["cap"].int ?: return null,
                used = value["used"].double ?: 0.0,
                rate = value["rate"].double,
                ageMinutes = value["ageMinutes"].double ?: 0.0,
                early = value["early"].bool == true,
                resetsAt = value["resetsAt"].string,
                message = value["message"].string.orEmpty(),
            )
        }
    }
}

/** A cap below 100 the newest reading has no figure for (`CapUnchecked`): the account keeps serving. */
data class CapUnchecked(val window: CapWindow, val cap: Int, val reason: String) {
    companion object {
        fun from(value: JsonElement?): CapUnchecked? {
            val window = CapWindow.of(value["window"].string) ?: return null
            return CapUnchecked(window, value["cap"].int ?: return null, value["reason"].string.orEmpty())
        }
    }
}

/** `capState` of an account from the list routes: the server's own verdict, which the card only draws. */
data class CapState(
    val blocked: CapBlock? = null,
    val fableBlocked: CapBlock? = null,
    val unchecked: List<CapUnchecked> = emptyList(),
    /** What today has spent against each daily cap, percent; null where that cap is off or unread. */
    val dailyWeekUsed: Double? = null,
    val daily5hUsed: Double? = null,
) {
    companion object {
        fun from(value: JsonElement?): CapState? {
            if (value.obj == null) return null
            val today = value["dailyUsed"]
            return CapState(
                blocked = CapBlock.from(value["blocked"]),
                fableBlocked = CapBlock.from(value["fableBlocked"]),
                unchecked = value["unchecked"].array.orEmpty().mapNotNull(CapUnchecked::from),
                dailyWeekUsed = today["dailyWeek"].double,
                daily5hUsed = today["daily5h"].double,
            )
        }
    }
}

/** An account record's caps and the server's verdict on them; Antigravity has one pair per model group. */
data class AccountCaps(val caps: UsageCaps? = null, val state: CapState? = null) {
    companion object {
        fun from(record: JsonElement?): AccountCaps = AccountCaps(UsageCaps.from(record["usageCaps"]), CapState.from(record["capState"]))

        /** `usageCaps.groups.<group>` and `capState.groups.<group>` of an Antigravity record, by group key; a group with neither is left out. */
        fun groupsFrom(record: JsonElement?): Map<String, AccountCaps> =
            listOf("gemini", "claudeGpt").mapNotNull {
                val group = AccountCaps(UsageCaps.from(record["usageCaps"]["groups"][it]), CapState.from(record["capState"]["groups"][it]))
                if (group.caps == null && group.state == null) null else it to group
            }.toMap()
    }
}
