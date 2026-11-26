package dev.ohmyoops.ppm.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The palette's notice that the file list was cut at the cap (`command-palette-truncated-notice.tsx`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xxhdpi")
class PaletteTruncatedNoticeTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private fun show(mobile: Boolean, onOpen: () -> Unit) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                PaletteTruncatedNotice(300_000, onOpen)
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun `the sentence groups the count`() {
        assertEquals("File list cut at 300,000 entries — some files will not be found here.", paletteTruncatedText(300_000))
    }

    @Test
    fun `tablet - the link runs on in the sentence and opens File Filters`() {
        var opened = 0
        show(mobile = false) { opened++ }
        composeRule.onNodeWithText(
            "File list cut at 300,000 entries — some files will not be found here. Exclude large folders in this project's File Filters",
        ).assertExists()
        composeRule.onNodeWithTag("palette-truncated-filters").performFirstLinkClick()
        composeRule.waitForIdle()
        assertEquals(1, opened)
    }

    @Test
    fun `phone - the link is a whole 44 dp row of its own`() {
        var opened = 0
        show(mobile = true) { opened++ }
        composeRule.onNodeWithText("File list cut at 300,000 entries — some files will not be found here.").assertExists()
        val row = composeRule.onNodeWithTag("palette-truncated-filters")
        val height = with(composeRule.density) { row.fetchSemanticsNode().size.height.toDp() }
        assertTrue("$height", height >= 44.dp)
        row.performClick()
        composeRule.waitForIdle()
        assertEquals(1, opened)
    }
}
