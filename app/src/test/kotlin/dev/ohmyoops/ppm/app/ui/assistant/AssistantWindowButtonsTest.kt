package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val TABLET = "w1280dp-h900dp-xhdpi"

/** The minimize, maximize and close the head of an Assistant docked in a tablet's grid carries. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class AssistantWindowButtonsTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test
    fun `each of the three buttons shows and calls its own action`() {
        val calls = mutableListOf<String>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Row { AssistantWindowButtons({ calls += "minimize" }, { calls += "maximize" }, { calls += "close" }) }
            }
        }
        for (tag in listOf("assistant-minimize", "assistant-maximize", "assistant-close")) {
            composeRule.onNodeWithTag(tag).assertIsDisplayed().performClick()
        }
        assertEquals(listOf("minimize", "maximize", "close"), calls)
    }
}
