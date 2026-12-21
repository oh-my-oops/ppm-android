package dev.ohmyoops.ppm.app.ui.phone.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.agyGuard
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.agyNoWeekly
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.agyUsage
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.codexPlus
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.codexWeeklyOnly
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.guard
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.now
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.shoot
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AccountCaps
import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.DailyGuard
import dev.ohmyoops.ppm.protocol.UsageInfo
import dev.ohmyoops.ppm.state.AGY_CAP_WINDOWS
import dev.ohmyoops.ppm.state.antigravityBucketRows
import dev.ohmyoops.ppm.state.capsView
import dev.ohmyoops.ppm.state.claudeCapWindows
import dev.ohmyoops.ppm.state.claudeCardView
import dev.ohmyoops.ppm.state.codexCapWindows
import dev.ohmyoops.ppm.state.formatResetTime
import dev.ohmyoops.ppm.state.usagePercent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * ppm/234 on the phone: the three providers' cards run in one order — name, bars, caps, Daily guard — with a row only where the
 * provider has the data, and the guard from the server's reading. Also the photographs of the three cards.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneAccountCardUnifiedTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private fun claude(guard: DailyGuard?, caps: AccountCaps = AccountCaps()) = PhoneAccountCardData(
        id = "lan",
        provider = "claude",
        label = "Lan",
        subtitle = "lan@example.com",
        status = "active",
        meters = listOf(PhoneUsageMeterItem("5-hour session", 40, "2h"), PhoneUsageMeterItem("7-day weekly", 90, "3d")),
        dailyGuard = guard,
        capsViews = listOf(capsView(null, caps.caps, caps.state, claudeCapWindows(AccountUsage(), caps.caps), now)),
    )

    private fun codex(usage: UsageInfo, caps: AccountCaps = AccountCaps()) = PhoneAccountCardData(
        id = "c1",
        provider = "codex",
        label = "Codex",
        subtitle = "chatgpt · ChatGPT Plus",
        status = "active",
        meters = codexPhoneMeters(usage, now),
        dailyGuard = usage.dailyGuard,
        capsViews = listOf(capsView(null, caps.caps, caps.state, codexCapWindows(usage), now)),
    )

    private fun agy(usage: UsageInfo, caps: Map<String, AccountCaps> = emptyMap()) = PhoneAccountCardData(
        id = "ag-1",
        provider = "antigravity",
        label = "Ann",
        subtitle = "Google Account",
        status = "active",
        meters = antigravityBucketRows(usage, showUnread = true).map { (label, b) ->
            PhoneUsageMeterItem(label, b?.let { usagePercent(it.utilization) }, b?.let { formatResetTime(it, now) })
        },
        dailyGuard = usage.dailyGuard,
        capsViews = listOf("gemini" to "Gemini", "claudeGpt" to "Claude & GPT").map { (key, name) ->
            capsView(name, caps[key]?.caps, caps[key]?.state, AGY_CAP_WINDOWS, now)
        },
    )

    private fun show(provider: String, card: PhoneAccountCardData, onGuard: (PhoneAccountCardData, Boolean) -> Unit = { _, _ -> }) = composeRule.setContent {
        PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
            PhoneAccountsContent(
                activeProvider = provider,
                onSelectProvider = {},
                cards = listOf(card),
                onToggleAccount = { _, _ -> },
                onToggleDailyGuard = onGuard,
                onDeleteAccount = {},
            )
        }
    }

    private fun topTag(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().top
    private fun topText(text: String) = composeRule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot().top

    @Test
    fun `every provider's phone card runs name then bars then caps then Daily guard`() {
        val caps = AccountCaps(AccountCardFixtures.weeklyCapReached.caps, null)
        show("claude", claude(guard(true, 0.3), caps))
        assertTrue(topText("Lan") < topText("5-hour session"))
        assertTrue(topText("7-day weekly") < topTag("cap-summary"))
        assertTrue(topTag("cap-summary") < topTag("daily-guard"))
    }

    @Test
    fun `an Antigravity phone card keeps the order with a line per group`() {
        show("antigravity", agy(agyUsage(agyGuard(true, 0.3, 0.7)), mapOf("gemini" to AccountCaps(AccountCardFixtures.weeklyCapReached.caps, null))))
        assertTrue(topText("Claude and GPT models · Weekly") < topTag("cap-summary"))
        assertTrue(topTag("cap-summary") < topTag("daily-guard-held"))
        composeRule.onNodeWithText("Claude and GPT: 70% used / 60% daily cap. Paused.").assertIsDisplayed()
    }

    @Test
    fun `no weekly window means no guard block on the phone either`() {
        show("antigravity", agy(agyNoWeekly()))
        composeRule.onNodeWithTag("daily-guard").assertDoesNotExist()
        composeRule.onNodeWithTag("daily-guard-held").assertDoesNotExist()
        composeRule.onNodeWithTag("account-usage-caps").assertDoesNotExist()
    }

    @Test
    fun `a blocked guard is red with the server's figures`() {
        show("codex", codex(codexWeeklyOnly(guard(true, 0.9))))
        composeRule.onNodeWithTag("daily-guard-held").assertIsDisplayed()
        composeRule.onNodeWithText("90% used / 60% daily cap. New turns paused.").assertIsDisplayed()
    }

    @Test
    fun `the switch passes the guard's own state, not a flag read from the account record`() {
        var asked: Pair<String, Boolean>? = null
        // The guard says on; PhoneAccountCardData carries no record flag at all, so there is nothing else it could read.
        show("codex", codex(codexWeeklyOnly(guard(true, 0.3))), onGuard = { card, enabled -> asked = card.id to enabled })
        composeRule.onNodeWithTag("daily-guard-toggle").performClick()
        assertEquals("c1" to true, asked)
    }

    @Test
    fun `codex phone meters keep a plus plan's 0 percent row and drop the window a plan lacks`() {
        assertEquals(listOf("5-hour session", "7-day weekly"), codexPhoneMeters(codexPlus(null), now).map { it.label })
        assertEquals(0, codexPhoneMeters(codexPlus(null), now).first().percent)
        assertEquals(listOf("7-day weekly"), codexPhoneMeters(codexWeeklyOnly(null), now).map { it.label })
        // A read of nothing keeps both, as dashes.
        assertEquals(listOf(null, null), codexPhoneMeters(UsageInfo(), now).map { it.percent })
        assertEquals(listOf(null, null), codexPhoneMeters(null, now).map { it.percent })
    }

    @Test
    fun `a claude phone card draws only the windows the account reports`() {
        val view = claudeCardView(null, AccountCardFixtures.claudeUsage(null), now)
        assertEquals(listOf("7-day weekly"), claudePhoneMeters(view, hasSession = false).map { it.label })
        assertEquals(listOf("5-hour session"), claudePhoneMeters(view, hasWeekly = false).map { it.label })
    }

    // ---- photographs ----

    @Test
    fun `photograph claude`() {
        show("claude", claude(guard(true, 0.9), AccountCardFixtures.weeklyCapReached))
        shoot(composeRule, "phone-claude")
    }

    @Test
    fun `photograph codex`() {
        show("codex", codex(codexPlus(guard(false, 0.3)), AccountCardFixtures.capNotChecked))
        shoot(composeRule, "phone-codex")
    }

    @Test
    fun `photograph antigravity`() {
        show("antigravity", agy(agyUsage(agyGuard(true, 0.3, 0.7)), mapOf("gemini" to AccountCaps(AccountCardFixtures.weeklyCapReached.caps, null))))
        shoot(composeRule, "phone-antigravity")
    }

    @Test
    fun `photograph antigravity without a weekly window`() {
        show("antigravity", agy(agyNoWeekly()))
        shoot(composeRule, "phone-antigravity-no-weekly")
    }
}
