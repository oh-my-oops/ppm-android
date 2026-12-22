package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.claudeUsage
import dev.ohmyoops.ppm.app.ui.AccountCardFixtures.now
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneAccountCardData
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneAccountsContent
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneUsageMeterItem
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AccountUsage
import dev.ohmyoops.ppm.protocol.AccountUsageEntry
import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.protocol.UsageCaps
import dev.ohmyoops.ppm.state.AGY_CAP_WINDOWS
import dev.ohmyoops.ppm.state.CapsView
import dev.ohmyoops.ppm.state.capsView
import dev.ohmyoops.ppm.state.claudeCapWindows
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The Edit caps button on the account card (ppm/236): there on every card that can be edited, even one with no caps yet,
 * one per Antigravity model group; a card with no way to edit stays as ppm/234 drew it, with no caps row when it has nothing
 * to say. On the phone, the button opens the sheet and a save reaches the page's callback with the card, the group and the patch.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AccountCardEditCapsTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val usage = claudeUsage(null)
    private val weekly90 = UsageCaps(mapOf(CapWindow.Weekly to 90))

    private fun card(views: List<CapsView>, onEdit: ((CapsView) -> Unit)?) = composeRule.setContent {
        PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
            Column(Modifier.fillMaxWidth()) {
                AccountCard(
                    entry = AccountUsageEntry("lan", "Lan", "active", true, usage),
                    isActive = false,
                    accountInfo = null,
                    layout = AccountCardLayout.Grid,
                    now = now,
                    capsViews = views,
                    onEditCaps = onEdit,
                    onToggle = { _, _ -> },
                )
            }
        }
    }

    @Test
    fun `a card with no caps and no way to edit has no caps row, as in ppm-234`() {
        card(listOf(capsView(null, null, null, claudeCapWindows(usage, null), now)), onEdit = null)
        composeRule.onNodeWithTag("account-usage-caps").assertDoesNotExist()
    }

    @Test
    fun `a card with no caps yet still has the button, so a first cap can be set`() {
        var opened: CapsView? = null
        card(listOf(capsView(null, null, null, claudeCapWindows(usage, null), now)), onEdit = { opened = it })
        composeRule.onNodeWithTag("account-usage-caps").assertIsDisplayed()
        composeRule.onNodeWithTag("cap-summary", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("cap-edit-0", useUnmergedTree = true).performClick()
        assertEquals(claudeCapWindows(usage, null), opened!!.windows)
        assertNull(opened!!.caps?.limits?.get(CapWindow.Weekly))
    }

    @Test
    fun `a card with caps shows them and the button hands the form its caps`() {
        var opened: CapsView? = null
        card(listOf(capsView(null, weekly90, null, claudeCapWindows(usage, weekly90), now)), onEdit = { opened = it })
        composeRule.onNodeWithTag("cap-edit-0", useUnmergedTree = true).performClick()
        assertEquals(90, opened!!.caps!!.limits[CapWindow.Weekly])
    }

    @Test
    fun `each Antigravity group has its own button that names its group`() {
        val opened = mutableListOf<String?>()
        val views = listOf("gemini" to "Gemini", "claudeGpt" to "Claude & GPT").map { (key, name) -> capsView(name, null, null, AGY_CAP_WINDOWS, now, group = key) }
        card(views, onEdit = { opened += it.group })
        composeRule.onNodeWithTag("cap-edit-1", useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag("cap-edit-0", useUnmergedTree = true).performClick()
        assertEquals(listOf<String?>("claudeGpt", "gemini"), opened)
    }

    @Test
    fun `on the phone the button opens the sheet and a save reaches the page with the card, the group and the patch`() {
        val saved = mutableListOf<Triple<String, String?, Map<CapWindow, Int?>>>()
        val agy = PhoneAccountCardData(
            id = "ag-1",
            provider = "antigravity",
            label = "Ann",
            subtitle = "Google Account",
            status = "active",
            meters = listOf(PhoneUsageMeterItem("Gemini", 10, "1h")),
            dailyGuard = null,
            capsViews = listOf("gemini" to "Gemini", "claudeGpt" to "Claude & GPT").map { (key, name) -> capsView(name, null, null, AGY_CAP_WINDOWS, now, group = key) },
        )
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneAccountsContent(
                    activeProvider = "antigravity",
                    onSelectProvider = {},
                    cards = listOf(agy),
                    onToggleAccount = { _, _ -> },
                    onDeleteAccount = {},
                    onSaveCaps = { card, view, patch -> saved += Triple(card.id, view.group, patch) },
                )
            }
        }
        val dir = File(System.getProperty("user.home"), ".cache/p236/shots").apply { mkdirs() }
        File(dir, "phone-card-edit-caps.png").outputStream().use { composeRule.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        composeRule.onNodeWithTag("cap-edit-1", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("cap-editor", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("cap-preset-weekly-90", useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag("cap-save", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(Triple("ag-1", "claudeGpt" as String?, mapOf<CapWindow, Int?>(CapWindow.Weekly to 90))), saved)
        composeRule.onNodeWithTag("cap-editor", useUnmergedTree = true).assertDoesNotExist()
    }
}
