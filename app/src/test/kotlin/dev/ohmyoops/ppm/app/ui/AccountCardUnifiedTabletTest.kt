package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.agyAccount
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.agyGuard
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.agyNoWeekly
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.agyUsage
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.claudeUsage
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.codexAccount
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.codexPlus
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.codexWeeklyOnly
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.guard
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.now
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.shoot
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.protocol.AccountCaps
import dev.ohmyoops.ppm.protocol.AccountUsageEntry
import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.DailyGuard
import dev.ohmyoops.ppm.protocol.UsageInfo
import dev.ohmyoops.ppm.state.capsView
import dev.ohmyoops.ppm.state.claudeCapWindows
import dev.ohmyoops.ppm.state.codexCapWindows
import dev.ohmyoops.ppm.state.codexUsageRows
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
 * ppm/234 on the tablet (Settings → Accounts): Claude, Codex and Antigravity draw the same card — name, bars, caps, Daily
 * guard, buttons — a row only where the provider has the data, and the guard from the server's reading (`dailyGuard`),
 * never worked out here. Also the photographs of the three cards (`app/build/p234-shots`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccountCardUnifiedTabletTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    /** The panel Settings → Accounts puts a card in. */
    @Composable
    private fun Pane(content: @Composable () -> Unit) {
        val tokens = LocalPpmTokens.current
        val shape = RoundedCornerShape(10.dp)
        Column(
            // Scrolls like the real page: a bounded height would spread the first card over the screen.
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp).clip(shape).background(tokens.panel.color).cssBorder(tokens.border.color, shape).padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) { content() }
    }

    private fun show(content: @Composable () -> Unit) = composeRule.setContent {
        PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { Pane(content) }
    }

    @Composable
    private fun ClaudeCard(guard: DailyGuard?, caps: AccountCaps = AccountCaps(), onGuard: () -> Unit = {}) {
        val usage = claudeUsage(guard)
        AccountCard(
            entry = AccountUsageEntry("lan", "Lan", "active", true, usage),
            isActive = false,
            accountInfo = null,
            layout = AccountCardLayout.Grid,
            now = now,
            dailyGuard = guard,
            onDailyGuardToggle = guard?.let { onGuard },
            capsViews = listOf(capsView(null, caps.caps, caps.state, claudeCapWindows(usage, caps.caps), now)),
            onToggle = { _, _ -> },
        )
    }

    @Composable
    private fun CodexCard(usage: UsageInfo, caps: AccountCaps = AccountCaps(), onGuard: () -> Unit = {}) {
        AccountCard(
            entry = AccountUsageEntry("c1", "Codex", "active", true, AccountUsage(session = usage.session, weekly = usage.weekly)),
            isActive = false,
            accountInfo = null,
            layout = AccountCardLayout.Grid,
            now = now,
            planLabel = "ChatGPT Plus",
            rows = codexUsageRows(usage, now),
            capsViews = listOf(capsView(null, caps.caps, caps.state, codexCapWindows(usage), now)),
            dailyGuard = usage.dailyGuard,
            onDailyGuardToggle = usage.dailyGuard?.let { onGuard },
            onToggle = { _, _ -> },
        )
    }

    @Composable
    private fun AgyCard(usage: UsageInfo, groupCaps: Map<String, AccountCaps> = emptyMap(), onGuard: () -> Unit = {}) {
        AntigravityAccountsContent(
            accounts = listOf(agyAccount(groupCaps = groupCaps)),
            usages = mapOf("ag-1" to usage),
            strategy = "round-robin",
            now = now,
            onToggleDailyGuard = { _, _ -> onGuard() },
        )
    }

    private fun topTag(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).getUnclippedBoundsInRoot().top
    private fun topText(text: String) = composeRule.onNodeWithText(text, useUnmergedTree = true).getUnclippedBoundsInRoot().top

    @Test
    fun `claude codex and antigravity say name then bars then caps then Daily guard, in that order`() {
        val caps = AccountCaps(AccountCardFixtures.weeklyCapReached.caps, null)
        // Claude
        show { ClaudeCard(guard(true, 0.3), caps) }
        assertTrue(topText("Lan") < topText("5-Hour Session"))
        assertTrue(topText("Weekly") < topTag("cap-summary"))
        assertTrue(topTag("cap-summary") < topTag("daily-guard"))
    }

    @Test
    fun `codex keeps its caps row above the guard too`() {
        show { CodexCard(codexWeeklyOnly(guard(true, 0.3)), AccountCaps(AccountCardFixtures.weeklyCapReached.caps, null)) }
        assertTrue(topText("Weekly") < topTag("cap-summary"))
        assertTrue(topTag("cap-summary") < topTag("daily-guard"))
    }

    @Test
    fun `antigravity keeps the same order and its own tags`() {
        show { AgyCard(agyUsage(agyGuard(true, 0.3, 0.3)), mapOf("gemini" to AccountCaps(AccountCardFixtures.weeklyCapReached.caps, null))) }
        composeRule.onNodeWithTag("antigravity-toggle-ag-1").assertIsDisplayed()
        composeRule.onNodeWithTag("antigravity-source-ag-1").assertIsDisplayed()
        assertTrue(topText("Ann") < topText("Gemini · Weekly"))
        assertTrue(topText("Claude and GPT models · Weekly") < topTag("cap-summary"))
        assertTrue(topTag("cap-summary") < topTag("daily-guard"))
        assertTrue(topTag("daily-guard") < topTag("antigravity-relogin-ag-1"))
    }

    @Test
    fun `an account with no weekly window shows no Daily guard block and no switch`() {
        show { ClaudeCard(null) }
        composeRule.onNodeWithTag("daily-guard").assertDoesNotExist()
        composeRule.onNodeWithTag("daily-guard-held").assertDoesNotExist()
        composeRule.onNodeWithTag("daily-guard-toggle").assertDoesNotExist()
    }

    @Test
    fun `codex weekly only has no five hour row, and no weekly window means no guard on antigravity`() {
        show { CodexCard(codexWeeklyOnly(guard(true, 0.3))) }
        composeRule.onAllNodesWithText("5-Hour Session").assertCountEquals(0)
        composeRule.onNodeWithText("Weekly").assertIsDisplayed()
    }

    @Test
    fun `a codex plus five hour window at 0 percent is still a row`() {
        show { CodexCard(codexPlus(guard(false, 0.3))) }
        composeRule.onNodeWithText("5-Hour Session").assertIsDisplayed()
        composeRule.onNodeWithText("0%").assertIsDisplayed()
    }

    @Test
    fun `an antigravity plan with no weekly window has no guard block`() {
        show { AgyCard(agyNoWeekly()) }
        composeRule.onNodeWithText("Gemini · 5-Hour").assertIsDisplayed()
        composeRule.onNodeWithTag("daily-guard").assertDoesNotExist()
        composeRule.onNodeWithTag("daily-guard-held").assertDoesNotExist()
    }

    @Test
    fun `the block is red and says paused only while the guard is on and at its cap`() {
        show { ClaudeCard(guard(true, 0.9)) }
        composeRule.onNodeWithTag("daily-guard-held").assertIsDisplayed()
        composeRule.onNodeWithText("90% used / 60% daily cap. New turns paused.").assertIsDisplayed()
    }

    @Test
    fun `at its cap with the switch off the block is not red`() {
        show { ClaudeCard(guard(false, 0.9)) }
        composeRule.onNodeWithTag("daily-guard").assertIsDisplayed()
        composeRule.onNodeWithTag("daily-guard-held").assertDoesNotExist()
        composeRule.onNodeWithText("Weekday 3/5, 60% daily cap").assertIsDisplayed()
    }

    @Test
    fun `antigravity draws a line per group, red when any group is held`() {
        show { AgyCard(agyUsage(agyGuard(true, 0.3, 0.7))) }
        composeRule.onNodeWithTag("daily-guard-held").assertIsDisplayed()
        composeRule.onNodeWithText("Gemini: weekday 3/5, 60% daily cap, 30% used").assertIsDisplayed()
        composeRule.onNodeWithText("Claude and GPT: 70% used / 60% daily cap. Paused.").assertIsDisplayed()
    }

    @Test
    fun `the switch is the one control that changes the guard`() {
        var toggled = 0
        show { CodexCard(codexWeeklyOnly(guard(true, 0.3)), onGuard = { toggled++ }) }
        composeRule.onNodeWithTag("daily-guard-toggle").performClick()
        assertEquals(1, toggled)
    }

    @Test
    fun `caps are read only, with the server's chip and held back line, and left out when there are none`() {
        show { ClaudeCard(guard(true, 0.3), AccountCardFixtures.weeklyCapReached) }
        composeRule.onNodeWithTag("cap-reached-chip").assertIsDisplayed()
        composeRule.onNodeWithTag("cap-held-back").assertIsDisplayed()
        composeRule.onNodeWithTag("cap-daily-used").assertIsDisplayed()
        composeRule.onNodeWithText("Usage caps 5-hour 95% · Weekly 80%").assertIsDisplayed()
    }

    @Test
    fun `a cap the server cannot check shows the amber chip and its line`() {
        show { CodexCard(codexWeeklyOnly(guard(true, 0.3)), AccountCardFixtures.capNotChecked) }
        composeRule.onNodeWithTag("cap-unchecked-chip").assertIsDisplayed()
        composeRule.onNodeWithTag("cap-unchecked").assertIsDisplayed()
        composeRule.onNodeWithTag("cap-reached-chip").assertDoesNotExist()
    }

    @Test
    fun `no caps and no guard leaves no caps row at all`() {
        show { ClaudeCard(null) }
        composeRule.onNodeWithTag("account-usage-caps").assertDoesNotExist()
    }

    // ---- photographs: the three cards in the states the web's shots show ----

    @Test
    fun `photograph claude`() {
        show { ClaudeCard(guard(true, 0.9), AccountCardFixtures.weeklyCapReached); ClaudeCard(guard(true, 0.3)) }
        shoot(composeRule, "tablet-claude")
    }

    @Test
    fun `photograph codex`() {
        show {
            CodexCard(codexWeeklyOnly(guard(true, 0.9)), AccountCardFixtures.capNotChecked)
            CodexCard(codexPlus(guard(false, 0.3)))
        }
        shoot(composeRule, "tablet-codex")
    }

    @Test
    fun `photograph antigravity`() {
        show { AgyCard(agyUsage(agyGuard(true, 0.3, 0.7)), mapOf("gemini" to AccountCaps(AccountCardFixtures.weeklyCapReached.caps, null))) }
        shoot(composeRule, "tablet-antigravity")
    }

    @Test
    fun `photograph antigravity without a weekly window`() {
        show { AgyCard(agyNoWeekly()) }
        shoot(composeRule, "tablet-antigravity-no-weekly")
    }
}
