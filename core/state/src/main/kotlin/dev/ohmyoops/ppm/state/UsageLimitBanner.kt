package dev.ohmyoops.ppm.state

/**
 * The usage-limit banner over the composer (ppm/152, `usage-limit-banner.ts`): which window to warn
 * about, whether the person dismissed it for this window already, and which other account still has room.
 */
object UsageLimitBanner {
    /** The banner shows from this share of a window. */
    const val THRESHOLD_PCT = 75

    enum class Key(val wire: String, val label: String) { FIVE_HOUR("five_hour", "5-hour limit"), WEEK("week", "weekly limit") }

    data class Window(val key: Key, val pct: Int, val resetsAt: String?)

    /**
     * This chat's windows, read the way the footer reads them. Nothing while the chat is moving to an
     * account whose figures have not arrived: the previous account's numbers would be wrong.
     */
    fun windows(summary: FooterUsageSummary): List<Window> {
        if (!summary.usageMatches) return emptyList()
        return listOfNotNull(
            summary.fiveHourPct?.let { Window(Key.FIVE_HOUR, it, summary.fiveHourResetsAt) },
            summary.weekPct?.let { Window(Key.WEEK, it, summary.weekResetsAt) },
        )
    }

    /** Where a dismissal is kept: one per provider, account and window. */
    fun dismissKey(providerId: String?, accountId: String?, key: Key): String =
        "${providerId?.ifEmpty { null } ?: "claude"}:${accountId ?: "default"}:${key.wire}"

    /** The period a dismissal belongs to: its reset time, or "unknown" when the API gave none. */
    fun periodOf(w: Window): String = w.resetsAt ?: "unknown"

    /**
     * The window to warn about: the fullest one at or past the threshold that was not dismissed for its
     * current period; on a tie the weekly window, which takes longer to come back.
     */
    fun bannerWindow(list: List<Window>, dismissed: Map<String, String>, keyOf: (Key) -> String): Window? =
        list.filter { it.pct >= THRESHOLD_PCT && dismissed[keyOf(it.key)] != periodOf(it) }
            .sortedWith(compareByDescending<Window> { it.pct }.thenBy { if (it.key == Key.WEEK) 0 else 1 })
            .firstOrNull()

    /** "You've used 76% of your weekly limit", and "resets …" as its own part. */
    fun text(w: Window, now: Long = System.currentTimeMillis()): Pair<String, String?> {
        val used = if (w.pct >= 100) "You've hit your ${w.key.label}" else "You've used ${w.pct}% of your ${w.key.label}"
        return used to formatResetClock(w.resetsAt, now)?.let { "resets $it" }
    }

    /** Another signed-in account below the threshold on both windows, the one with most room first. */
    fun accountWithRoom(accounts: List<SwitchAccount>, currentId: String?): SwitchAccount? =
        orderSwitchAccounts(accounts, currentId).usable.firstOrNull { a ->
            if (a.id == currentId || a.signedOut || a.refusal != null) return@firstOrNull false
            val top = highestPct(a)
            top != null && top < THRESHOLD_PCT
        }

    /**
     * The dismissals after one more, for this window's current period; periods already over are
     * dropped on the way, so the record stays one entry per account and window.
     */
    fun withDismissal(current: Map<String, String>, key: String, period: String, now: Long = System.currentTimeMillis()): Map<String, String> {
        val next = current.filterValues { v -> isoMillis(v)?.let { it > now } ?: true }.toMutableMap()
        next[key] = period
        return next
    }
}
