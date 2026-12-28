package dev.ohmyoops.ppm.app.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.settings.UsageSnapshotPoint
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1600dp-xhdpi")
class UsagePatternChartUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test
    fun `the chart reads the 5 hour window first and switches to a model's own`() {
        // Noon UTC on a Monday is still Monday in any zone the machine may run in.
        val points = listOf(
            UsageSnapshotPoint("a", 1798459200000L, fiveHour = 0.4, sevenDay = 0.8, scoped = listOf("Fable" to 0.9)),
        )
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { UsagePatternChart(points) }
        }

        composeRule.onNode(hasContentDescription("Mon 40%")).assertExists()
        composeRule.onNodeWithTag("usage-heatmap").assertExists()
        composeRule.onNode(hasText("Wk")).performClick()
        composeRule.onNode(hasContentDescription("Mon 80%")).assertExists()
        composeRule.onNode(hasText("Fable")).performClick()
        composeRule.onNode(hasContentDescription("Mon 90%")).assertExists()
        composeRule.onNode(hasText("Avg Fable weekly limit usage over 1d (1 samples). Higher % = closer to rate limit.")).assertExists()
    }
}
