package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.protocol.UsageCaps

/**
 * The form that sets an account's usage caps (ppm/236), as the web's `account-usage-caps-dialog.tsx` and
 * `shared/account-usage-caps.ts` (ppm-rs) have it. The server enforces every rule here and its refusal is what the
 * screen shows; this only keeps a wrong entry from being sent. Unlike the web, a save names only the windows that
 * changed since the form opened, so a cap another device set meanwhile is not written back over.
 */
object UsageCapsEditor {
    /** `DAILY_5H_MAX`: `daily5h` adds several 5-hour windows, so it may pass 100. */
    const val DAILY_5H_MAX = 1000

    fun maxOf(window: CapWindow): Int = if (window == CapWindow.Daily5h) DAILY_5H_MAX else 100

    /** One line under a window's field (`CAP_WINDOW_HINT`). */
    fun hint(window: CapWindow): String? = when (window) {
        CapWindow.DailyWeek -> "Most of the weekly quota one day may use, counted from midnight."
        CapWindow.Daily5h ->
            "Most 5-hour usage one day may add up to, counted from midnight. Several windows count together, so it may pass 100%."
        else -> null
    }

    /** A preset button: its [label] and the [text] it puts in the field ("" is `daily5h`'s "No cap"). */
    data class Preset(val label: String, val text: String)

    fun presets(window: CapWindow): List<Preset> {
        val values = when (window) {
            CapWindow.DailyWeek -> listOf(10, 20, 30)
            CapWindow.Daily5h -> listOf(100, 200, 300)
            else -> listOf(80, 90, 95)
        }
        val off = if (window == CapWindow.Daily5h) Preset("No cap", "") else Preset("No cap", "100")
        return values.map { Preset("$it%", it.toString()) } + off
    }

    /** The cap in force: 1..max, else none. `weekly` and the like have no cap at 100; `daily5h` has none only when absent. */
    private fun inForce(caps: UsageCaps?, window: CapWindow): Int? {
        val v = caps?.limits?.get(window)?.takeIf { it in 1..maxOf(window) }
        return v ?: if (window == CapWindow.Daily5h) null else 100
    }

    /** What the field holds when the form opens (`capOf`; empty for a `daily5h` with no cap). */
    fun initialText(caps: UsageCaps?, window: CapWindow): String = inForce(caps, window)?.toString().orEmpty()

    fun initialTexts(caps: UsageCaps?, windows: List<CapWindow>): Map<CapWindow, String> =
        windows.associateWith { initialText(caps, it) }

    /**
     * "" when [text] is a valid cap, else why not (`capInputError`): trimmed, ASCII digits only, 1..max. `daily5h` may be
     * empty: that is "off". The digits are never handed to `toInt()` whole, so a very long number is refused, not wrapped.
     */
    fun inputError(text: String, window: CapWindow): String {
        val t = text.trim()
        if (window == CapWindow.Daily5h && t.isEmpty()) return ""
        val max = maxOf(window)
        val bad = "Enter a whole number from 1 to $max"
        if (t.isEmpty() || !t.all { it in '0'..'9' }) return bad
        val n = value(t) ?: return bad
        return if (n in 1..max) "" else bad
    }

    /** The number of already-checked digits, null past four significant ones (above any cap). */
    private fun value(digits: String): Int? {
        val significant = digits.trimStart('0')
        if (significant.length > 4) return null
        return if (significant.isEmpty()) 0 else significant.toInt()
    }

    /** What a valid [text] sends for [window]: null removes the cap (`daily5h` left empty). Only after [inputError] said "". */
    fun parse(text: String, window: CapWindow): Int? {
        val t = text.trim()
        if (window == CapWindow.Daily5h && t.isEmpty()) return null
        return value(t)
    }

    fun isValid(texts: Map<CapWindow, String>, windows: List<CapWindow>): Boolean =
        windows.all { inputError(texts[it].orEmpty(), it).isEmpty() }

    /**
     * The patch a save sends: each window whose value is not the cap in force when the form opened, in [windows]'
     * order. A non-`daily5h` window entered as 100 is sent as 100 (the server drops the cap); an emptied `daily5h`
     * as null. Empty when nothing changed: then nothing is sent at all.
     */
    fun changes(caps: UsageCaps?, windows: List<CapWindow>, texts: Map<CapWindow, String>): Map<CapWindow, Int?> {
        val out = LinkedHashMap<CapWindow, Int?>()
        for (w in windows) {
            val now = parse(texts[w].orEmpty(), w)
            if (now != inForce(caps, w)) out[w] = now
        }
        return out
    }
}
