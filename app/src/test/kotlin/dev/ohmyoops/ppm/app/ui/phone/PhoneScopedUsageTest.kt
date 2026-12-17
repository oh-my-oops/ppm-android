package dev.ohmyoops.ppm.app.ui.phone

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.ui.AccountUsagePanel
import dev.ohmyoops.ppm.app.ui.ChatFooterTools
import dev.ohmyoops.ppm.app.ui.LocalReducedMotion
import dev.ohmyoops.ppm.app.ui.LocalResetClock
import dev.ohmyoops.ppm.app.ui.LocalResetZone
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneContextChipRow
import dev.ohmyoops.ppm.app.ui.phone.chat.phoneAccountUsageText
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneAccountCardData
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneAccountsContent
import dev.ohmyoops.ppm.app.ui.phone.settings.claudePhoneMeters
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.ContributingCause
import dev.ohmyoops.ppm.protocol.ContributingMcp
import dev.ohmyoops.ppm.protocol.ContributingRange
import dev.ohmyoops.ppm.protocol.LimitBucket
import dev.ohmyoops.ppm.protocol.UsageContributing
import dev.ohmyoops.ppm.protocol.UsageInfo
import dev.ohmyoops.ppm.state.AccountBuckets
import dev.ohmyoops.ppm.state.claudeCardView
import dev.ohmyoops.ppm.state.limitRows
import dev.ohmyoops.ppm.state.manageUsageLink
import dev.ohmyoops.ppm.state.resolveFooterUsage
import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * UI tests for ppm/198 on Android phone layout:
 * 1. Phone Claude account card shows per-model weekly limits (`weeklyScoped`, e.g. Fable).
 * 2. Phone account chip & footer usage ring include Claude scoped limits.
 * 3. "Account and usage" panel shows all limits, manage link, and Day/Week contributing breakdown.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xxhdpi")
class PhoneScopedUsageTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val now = Instant.parse("2026-12-17T05:00:00Z").toEpochMilli()
    private val utc = ZoneId.of("UTC")

    private fun bucket(u: Double, resetsAt: String, hours: Double = 168.0, label: String? = null) =
        LimitBucket(u, resetsAt, null, null, hours, label)

    @Test
    fun phoneClaudeAccountCard_buildsAndDisplaysScopedMetersWithResetTimes() {
        val usage = AccountUsage(
            lastFetchedAt = Instant.ofEpochMilli(now - 60_000).toString(),
            session = bucket(0.42, "2026-12-17T07:10:00Z", hours = 5.0),
            weekly = bucket(0.55, "2026-12-20T12:00:00Z"),
            weeklyScoped = listOf(
                bucket(0.25, "2026-12-19T13:00:00Z", label = "Fable"),
                bucket(0.70, "2026-12-21T05:00:00Z", label = "Opus"),
            ),
        )
        val meters = claudePhoneMeters(claudeCardView(null, usage, now))
        assertEquals(
            listOf("5-hour session", "7-day weekly", "Weekly (Fable)", "Weekly (Opus)"),
            meters.map { it.label },
        )
        assertEquals(listOf(42, 55, 25, 70), meters.map { it.percent })
        assertEquals(listOf("2h 10m", "3d 7h", "2d 8h", "4d"), meters.map { it.resetHint })

        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneAccountsContent(
                    activeProvider = "claude",
                    onSelectProvider = {},
                    cards = listOf(
                        PhoneAccountCardData(
                            id = "acc-1",
                            provider = "claude",
                            label = "Victor",
                            subtitle = "victor@example.com",
                            status = "active",
                            isActive = true,
                            meters = meters,
                        ),
                    ),
                    onToggleAccount = { _, _ -> },
                    onDeleteAccount = {},
                )
            }
        }

        composeRule.onNodeWithText("5-hour session").assertIsDisplayed()
        composeRule.onNodeWithText("7-day weekly").assertIsDisplayed()
        composeRule.onNodeWithText("Weekly (Fable)").assertIsDisplayed()
        composeRule.onNodeWithText("25% · 2d 8h").assertIsDisplayed()
        composeRule.onNodeWithText("Weekly (Opus)").assertIsDisplayed()
        composeRule.onNodeWithText("70% · 4d").assertIsDisplayed()
    }

    @Test
    fun phoneAccountChipAndChatFooterRing_includeClaudeScopedLimits() {
        val usageInfo = UsageInfo(
            activeAccountId = "a1",
            activeAccountLabel = "Victor",
            fiveHour = 0.47,
            sevenDay = 0.52,
            session = bucket(0.47, "2026-12-17T08:12:00Z", hours = 5.0),
            weekly = bucket(0.52, "2026-12-19T13:00:00Z"),
            weeklyScoped = listOf(bucket(0.25, "2026-12-19T13:00:00Z", label = "Fable")),
        )
        val summary = resolveFooterUsage("claude", usageInfo, now = now)
        val chipText = phoneAccountUsageText(summary)
        assertEquals("5h 47% · Wk 52% · Fable 25%", chipText)

        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                CompositionLocalProvider(
                    LocalReducedMotion provides true,
                    LocalResetClock provides { now },
                    LocalResetZone provides utc,
                ) {
                    Column {
                        PhoneContextChipRow(
                            accountName = "Victor",
                            accountUsageText = chipText,
                            specModeEnabled = false,
                            changes = null,
                            onOpenAccountSwitcher = {},
                            onToggleSpecMode = null,
                            onOpenSessionChangesSheet = {},
                            onOpenSessionInfoSheet = {},
                        )
                        ChatFooterTools(
                            usageInfo = usageInfo,
                            providerId = "claude",
                            narrow = true,
                        )
                    }
                }
            }
        }

        composeRule.onNodeWithText("5h 47% · Wk 52% · Fable 25%").assertIsDisplayed()
        composeRule.onNodeWithTag("usage-window:5h", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("usage-window:Wk", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("usage-window:Fable", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun accountUsagePanel_displaysLimitsManageLinkAndContributingDayWeekTabs() {
        val requested = mutableListOf<Pair<ContributingRange, String?>>()
        val rows = limitRows(
            AccountBuckets(
                session = bucket(0.47, "2026-12-17T08:12:00Z", hours = 5.0),
                weekly = bucket(0.82, "2026-12-19T13:00:00Z"),
                weeklyScoped = listOf(bucket(0.25, "2026-12-19T13:00:00Z", label = "Fable")),
            ),
            now = now,
        )

        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                CompositionLocalProvider(
                    LocalReducedMotion provides true,
                    LocalResetClock provides { now },
                    LocalResetZone provides utc,
                ) {
                    AccountUsagePanel(
                        account = "victor@nxsys.io",
                        plan = "Claude Team · Nxsys",
                        rows = rows,
                        manage = manageUsageLink("claude"),
                        showContributing = true,
                        contributingAccountId = "acc-1",
                        loadContributing = { range, accountId ->
                            requested += range to accountId
                            if (range == ContributingRange.DAY) {
                                UsageContributing(
                                    range = ContributingRange.DAY,
                                    turns = 12,
                                    unknownAccountTurns = 2,
                                    contextThresholdTokens = 150_000L,
                                    causes = listOf(
                                        ContributingCause("context", 0.42),
                                        ContributingCause("idle", 0.15),
                                    ),
                                    mcp = listOf(ContributingMcp("slack-relia-mcp", 0.21)),
                                )
                            } else {
                                UsageContributing(
                                    range = ContributingRange.WEEK,
                                    turns = 0,
                                    unknownAccountTurns = 0,
                                    contextThresholdTokens = 150_000L,
                                    causes = emptyList(),
                                    mcp = emptyList(),
                                )
                            }
                        },
                        onClose = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Account and usage").assertIsDisplayed()
        composeRule.onNodeWithText("victor@nxsys.io").assertIsDisplayed()
        composeRule.onNodeWithText("Claude Team · Nxsys").assertIsDisplayed()
        composeRule.onNodeWithTag("limit-row:five_hour").assertIsDisplayed()
        composeRule.onNodeWithTag("limit-row:week").assertIsDisplayed()
        composeRule.onNodeWithTag("limit-row:scoped:Fable").assertIsDisplayed()
        composeRule.onNodeWithText("Fable limit").assertIsDisplayed()
        composeRule.onNodeWithText("Manage usage on claude.ai").assertIsDisplayed()
        composeRule.onNodeWithText("What's contributing to your limits usage?").assertIsDisplayed()
        composeRule.onNodeWithTag("contributing-cause:context").assertIsDisplayed()
        composeRule.onNodeWithText("Turns run with 150k+ tokens in context").assertIsDisplayed()
        composeRule.onNodeWithTag("contributing-cause:idle").assertIsDisplayed()
        composeRule.onNodeWithTag("contributing-mcp:slack-relia-mcp").assertIsDisplayed()
        composeRule.onNodeWithText("2 turns with unknown account not counted").assertIsDisplayed()
        assertEquals(listOf(ContributingRange.DAY to "acc-1"), requested)

        // Switching to Week fetches range=week and renders empty state when turns == 0.
        composeRule.onNodeWithTag("contributing-range-week").performClick()
        composeRule.waitForIdle()
        assertEquals(
            listOf(ContributingRange.DAY to "acc-1", ContributingRange.WEEK to "acc-1"),
            requested,
        )
        composeRule.onNodeWithText("Last 7 days · shares overlap").assertIsDisplayed()
        composeRule.onNodeWithText("Nothing stands out: no turns in this range.").assertIsDisplayed()
    }
}
