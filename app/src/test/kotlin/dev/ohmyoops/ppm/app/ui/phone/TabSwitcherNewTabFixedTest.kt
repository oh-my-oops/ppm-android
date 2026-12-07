package dev.ohmyoops.ppm.app.ui.phone

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.kit.NewTabOption
import dev.ohmyoops.ppm.design.kit.TabCardItem
import dev.ohmyoops.ppm.design.kit.TabSwitcherSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The "New tab" grid stays at the foot of the Open tabs sheet while the tab list scrolls (anh, 2026-12-08:
 * with 9 tabs the grid was at the end of the scroll, out of reach until the list was scrolled down).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xxhdpi")
class TabSwitcherNewTabFixedTest {

    private val composeRule = createComposeRule()

    @get:Rule
    val rules: org.junit.rules.RuleChain = dev.ohmyoops.ppm.app.withComposeActivity(composeRule)

    @Test
    fun newTabGridStaysVisibleWhileManyTabsScroll() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                TabSwitcherSheet(
                    tabs = (1..14).map { TabCardItem("t$it", "Tab $it", "Chat", ProductIcon.MessageSquare) },
                    onSelectTab = {},
                    onCloseTab = {},
                    onDismiss = {},
                    newTabOptions = listOf("Chat", "Terminal", "Files", "Database").map { NewTabOption(it, it, ProductIcon.MessageSquare) {} },
                )
            }
        }
        // With 14 tabs the old sheet put the grid at the end of the scroll, off screen.
        composeRule.onNodeWithText("Database").assertIsDisplayed()
        val rootHeight = composeRule.onRoot().getUnclippedBoundsInRoot().bottom
        val grid = composeRule.onNodeWithTag("tab-switcher-new-tab", useUnmergedTree = true)
        val before = grid.getUnclippedBoundsInRoot()
        assertTrue("grid on screen before scrolling (${before.bottom} <= $rootHeight)", before.bottom <= rootHeight)
        composeRule.onNodeWithText("Database").assertIsDisplayed()
        // The first tab is under the header's start; the last one is far below the fold.
        composeRule.onNodeWithTag("tab-switcher-list", useUnmergedTree = true).performScrollToNode(hasText("Tab 14"))
        composeRule.onNodeWithText("Tab 14").assertIsDisplayed()
        val after = grid.getUnclippedBoundsInRoot()
        assertEquals("grid does not move when the list scrolls", before.top.value, after.top.value, 0.5f)
        composeRule.onNodeWithText("Database").assertIsDisplayed()
    }
}
