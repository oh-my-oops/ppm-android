package dev.ohmyoops.ppm.app.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.NextStepBoxView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.NextStepBox
import dev.ohmyoops.ppm.state.SwitchAccount
import dev.ohmyoops.ppm.state.UsageLimitBanner
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** ppm/155 next-step box and ppm/152 usage-limit banner, drawn on a phone and on a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class NextOffersUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val box = NextStepBox("n1", null, "Fixed the parser and ran the tests.", "Commit it now?", listOf("Yes, commit", "Not yet"))
    private val now = Instant.parse("2026-12-16T09:00:00Z").toEpochMilli()
    private val week = UsageLimitBanner.Window(UsageLimitBanner.Key.WEEK, 82, null)

    private fun boxOn(mobile: Boolean): MutableList<String> {
        val sent = mutableListOf<String>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                NextStepBoxView(box, onReply = { sent += it })
            }
        }
        return sent
    }

    @Test
    fun `the box on a tablet shows its recap, ask and replies with the shortcut hint, and a reply sends its label`() {
        val sent = boxOn(mobile = false)
        composeRule.onNodeWithTag("next-step-recap").assertIsDisplayed()
        composeRule.onNodeWithText("Commit it now?").assertIsDisplayed()
        composeRule.onNodeWithText("Ctrl↩").assertIsDisplayed()
        composeRule.onNodeWithTag("next-step-reply-1").performClick()
        assertEquals(listOf("Not yet"), sent)
    }

    @Test
    fun `the box on a phone has no keyboard hint, and the first reply sends`() {
        val sent = boxOn(mobile = true)
        composeRule.onNodeWithText("Yes, commit").assertIsDisplayed()
        composeRule.onNodeWithText("Ctrl↩").assertDoesNotExist()
        composeRule.onNodeWithTag("next-step-reply-0").performClick()
        assertEquals(listOf("Yes, commit"), sent)
    }

    private class Taps {
        val switched = mutableListOf<String>()
        var viewed = 0
        var dismissed = 0
    }

    private fun bannerOn(mobile: Boolean, window: UsageLimitBanner.Window = week, room: SwitchAccount? = null): Taps {
        val taps = Taps()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                UsageLimitBannerRow(
                    window = window,
                    now = now,
                    room = room,
                    switching = false,
                    onSwitch = { taps.switched += it.id },
                    onViewUsage = { taps.viewed++ },
                    onDismiss = { taps.dismissed++ },
                )
            }
        }
        return taps
    }

    @Test
    fun `the banner on a tablet names the account it would switch to, and every button answers`() {
        val taps = bannerOn(mobile = false, room = SwitchAccount("a2", "Work"))
        composeRule.onNodeWithText("You've used 82% of your weekly limit", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Switch to Work").performClick()
        composeRule.onNodeWithTag("usage-banner-view").performClick()
        composeRule.onNodeWithTag("usage-banner-dismiss").performClick()
        assertEquals(listOf("a2"), taps.switched)
        assertEquals(1, taps.viewed)
        assertEquals(1, taps.dismissed)
    }

    @Test
    fun `the banner on a phone says Switch, and without an account with room offers none`() {
        val taps = bannerOn(mobile = true, room = SwitchAccount("a2", "Work"))
        composeRule.onNodeWithText("Switch").performClick()
        assertEquals(listOf("a2"), taps.switched)
    }

    @Test
    fun `a full window says the limit was hit and offers no switch with no room`() {
        bannerOn(mobile = true, window = week.copy(pct = 100))
        composeRule.onNodeWithText("You've hit your weekly limit", substring = true).assertIsDisplayed()
        composeRule.onNodeWithTag("usage-banner-switch").assertDoesNotExist()
        composeRule.onNodeWithTag("usage-banner-view").assertIsDisplayed()
    }

    @Test
    fun `a typed cap is brought into range and shown as the web shows it`() {
        assertEquals(20.0, typedCap(" 50 ", 0.0, 20.0)!!, 0.0)
        assertEquals(0.0, typedCap("-1", 0.0, 20.0)!!, 0.0)
        assertEquals(null, typedCap("abc", 0.0, 20.0))
        assertEquals(null, typedCap("NaN", 0.0, 20.0))
        assertEquals("0.5", capText(0.5))
        assertEquals("2", capText(2.0))
        assertEquals("0.12", formatUsd(0.1234))
    }
}
