package dev.ohmyoops.ppm.app.ui

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import dev.ohmyoops.ppm.protocol.AccountCaps
import dev.ohmyoops.ppm.protocol.AntigravityAccount
import dev.ohmyoops.ppm.protocol.CapBlock
import dev.ohmyoops.ppm.protocol.CapState
import dev.ohmyoops.ppm.protocol.CapUnchecked
import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.protocol.CodexAccount
import dev.ohmyoops.ppm.protocol.DailyGuard
import dev.ohmyoops.ppm.protocol.DailyGuardGroup
import dev.ohmyoops.ppm.protocol.LimitBucket
import dev.ohmyoops.ppm.protocol.UsageCaps
import dev.ohmyoops.ppm.protocol.UsageInfo
import java.io.File
import java.time.Instant

/**
 * The readings the three providers' cards are tested and photographed with (ppm/234). Every value is what ppm-rs answers
 * (ppm/232 contract P2.7), built by hand from the JSON its own tests make: `daily_guard::usage_json`
 * (`accounts/daily_guard.rs`), `usage_caps::agy_pacing_json`, `block_json` and `state_for` (`accounts/usage_caps.rs`).
 */
internal object AccountCardFixtures {
    val now: Long = Instant.parse("2026-12-21T10:00:00Z").toEpochMilli()
    private const val RESETS_5H = "2026-12-21T12:00:00Z"
    private const val RESETS_WEEK = "2026-12-24T10:00:00Z"

    fun fiveHour(utilization: Double) = LimitBucket(utilization, RESETS_5H, null, null, 5.0)

    fun weekly(utilization: Double, label: String? = null) = LimitBucket(utilization, RESETS_WEEK, null, null, 168.0, label)

    /** `usage_json(enabled, state)`: a weekday-3 allowance of 60 %. */
    fun guard(enabled: Boolean, used: Double, cap: Double = 0.6, day: Int = 3) = DailyGuard(
        enabled,
        day,
        cap,
        used,
        used >= cap,
        "Daily guard reached: ${(used * 100).toInt()}% used of a ${(cap * 100).toInt()}% daily cap.",
    )

    /** `agy_pacing_json`: the top level is the Gemini group's, `groups` has each group with a weekly window. */
    fun agyGuard(enabled: Boolean, gemini: Double, claudeGpt: Double): DailyGuard = guard(enabled, gemini).copy(
        groups = listOf(
            DailyGuardGroup("Gemini", guard(enabled, gemini)),
            DailyGuardGroup("Claude and GPT", guard(enabled, claudeGpt)),
        ),
    )

    // Claude: 5-hour at 40 %, weekly at 90 % (web shot after-claude-phone-1).
    fun claudeUsage(guard: DailyGuard?) = dev.ohmyoops.ppm.protocol.AccountUsage(
        lastFetchedAt = "2026-12-21T09:58:00Z",
        session = fiveHour(0.4),
        weekly = weekly(0.9),
        dailyGuard = guard,
    )

    // Codex Plus: a five-hour window that is really at 0 %, and a weekly one.
    fun codexPlus(guard: DailyGuard?) = UsageInfo(session = fiveHour(0.0), weekly = weekly(0.3), dailyGuard = guard)

    // Codex Business: the weekly window alone.
    fun codexWeeklyOnly(guard: DailyGuard?) = UsageInfo(weekly = weekly(0.9), dailyGuard = guard)

    fun codexAccount(caps: AccountCaps = AccountCaps()) =
        CodexAccount("c1", "Codex Plus", "chatgpt", "plus", "active", dailyGuardEnabled = false, signedOut = false, caps = caps)

    /** `usageCaps` weekly 80 and the server's verdict that the account is at it. */
    val weeklyCapReached = AccountCaps(
        UsageCaps(mapOf(CapWindow.Session to 95, CapWindow.Weekly to 80)),
        CapState(
            blocked = CapBlock(CapWindow.Weekly, 80, 90.0, null, 2.0, false, "2026-12-24T10:00:00Z", "held"),
            dailyWeekUsed = 12.5,
        ),
    )

    val capNotChecked = AccountCaps(
        UsageCaps(mapOf(CapWindow.Weekly to 95)),
        CapState(unchecked = listOf(CapUnchecked(CapWindow.Weekly, 95, "no usage has been read yet"))),
    )

    // Antigravity "Ann": Gemini weekly 30 % and 5-hour 20 %, Claude and GPT weekly 70 % (web shot after-antigravity-phone-1).
    fun agyUsage(guard: DailyGuard?) = UsageInfo(
        lastFetchedAt = "2026-12-21T09:58:00Z",
        session = fiveHour(0.2),
        weekly = weekly(0.3),
        weeklyScoped = listOf(
            LimitBucket(0.7, RESETS_WEEK, null, null, 168.0, "Claude and GPT models · Weekly", "Claude and GPT models"),
        ),
        dailyGuard = guard,
    )

    // A plan with no weekly window: no `dailyGuard` key at all.
    fun agyNoWeekly() = UsageInfo(lastFetchedAt = "2026-12-21T09:58:00Z", session = fiveHour(0.2))

    fun agyAccount(id: String = "ag-1", groupCaps: Map<String, AccountCaps> = emptyMap()) = AntigravityAccount(
        id = id,
        label = "Ann",
        email = null,
        planType = null,
        home = "/h/$id",
        status = "active",
        addedAt = "now",
        groupCaps = groupCaps,
    )

    /** What was drawn, as a PNG under `app/build/p234-shots`, for whoever reads the result. */
    fun shoot(rule: ComposeContentTestRule, name: String) {
        val dir = File("build/p234-shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use {
            rule.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
