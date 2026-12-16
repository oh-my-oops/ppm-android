package dev.ohmyoops.ppm.app.ui.phone.files

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.XlsxSheet
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A sheet far taller than Compose can lay out in one box (10,000 rows of 20 dp is 600,000 px at
 * xxhdpi; a constraint holds 262,143): the grid scrolls it without ever sizing anything to it, and a
 * merged area spanning nearly all of it is one cell. On a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class XlsxLargeSheetUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private fun sheet(): XlsxSheet {
        val rows = List(10_000) { r ->
            List<String?>(20) { c ->
                when {
                    r == 0 && c == 0 -> "Top"
                    r == 1 && c == 2 -> "Merged notes"
                    r % 500 == 0 && c == 5 -> "Row ${r + 1}"
                    else -> null
                }
            }
        }
        return XlsxSheet(
            sheets = listOf("Big"), sheet = 0, rows = rows, columns = 20, truncatedRows = false, truncatedColumns = false,
            colWidths = List(20) { 64.0 }, defaultRowHeight = 20.0,
            // C2 down to row 9,999, three columns wide; and a sparse wide band.
            merges = listOf(listOf(1, 2, 9_998, 4), listOf(5_000, 8, 5_000, 19)),
        )
    }

    private fun grid() = composeRule.onNodeWithTag("phone-xlsx-grid").fetchSemanticsNode().boundsInRoot

    private fun cell(ref: String) = composeRule.onNodeWithTag("phone-xlsx-cell-$ref", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun shown(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun scrollsTheBigSheet(mobile: Boolean) {
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        val controller = PhoneXlsxController({ sheet() }, model.scope)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { PhoneXlsxViewer(controller) }
        }
        controller.start()
        composeRule.waitUntil(10_000) { shown("phone-xlsx-cell-A1") }
        assertTrue("the merged area is drawn from its first cell", shown("phone-xlsx-cell-C2"))
        assertFalse("and covers the cells under it", shown("phone-xlsx-cell-D2") || shown("phone-xlsx-cell-C3"))
        // Scrolling down moves the rows; the merged area stays drawn while any of it is on screen.
        repeat(3) { composeRule.onNodeWithTag("phone-xlsx-grid").performTouchInput { swipeUp() } }
        composeRule.waitForIdle()
        assertFalse("row 1 has scrolled away", shown("phone-xlsx-cell-A1"))
        assertTrue("the area that started above is still one cell", shown("phone-xlsx-cell-C2"))
        composeRule.onNodeWithTag("phone-xlsx-grid").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertFalse("columns scroll too", shown("phone-xlsx-cell-A2"))
        // Back to the top-left corner, and no further.
        repeat(20) { composeRule.onNodeWithTag("phone-xlsx-grid").performTouchInput { swipeDown() } }
        repeat(5) { composeRule.onNodeWithTag("phone-xlsx-grid").performTouchInput { swipeRight() } }
        composeRule.waitForIdle()
        assertTrue(shown("phone-xlsx-cell-A1") && shown("phone-xlsx-cell-C2"))
        assertEquals("A1 sits at the grid's top-left corner", grid().top, cell("A1").top)
        assertEquals(grid().left, cell("A1").left)
        controller.close()
    }

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - a 10,000-row sheet scrolls without being laid out whole`() = scrollsTheBigSheet(mobile = true)

    @Config(qualifiers = "w800dp-h1280dp-xxhdpi")
    @Test fun `tablet - a 10,000-row sheet scrolls without being laid out whole`() = scrollsTheBigSheet(mobile = false)
}
