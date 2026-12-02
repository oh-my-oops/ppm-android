package dev.ohmyoops.ppm.app.update

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.ohmyoops.ppm.app.ui.AppVersionRow
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneAboutContent
import dev.ohmyoops.ppm.app.BuildConfig
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

/** Settings' "Check for updates" on the PPM Android App row, on a phone's About page and a tablet's. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h844dp-xxhdpi")
class AppUpdateCheckUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test
    fun `what a check found reads as one line`() {
        assertEquals("App is up to date (v0.2.2)", appUpdateNote(AppUpdater.CheckResult.UpToDate("0.2.2")))
        assertEquals("v0.2.3 is available", appUpdateNote(AppUpdater.CheckResult.Available("0.2.3")))
        assertEquals("No connection", appUpdateNote(AppUpdater.CheckResult.Failed("No connection")))
        assertEquals("Updates are not available right now.", appUpdateNote(null))
    }

    @Test
    fun `on a phone the button checks, waits, then says the app is up to date`() {
        val answer = CompletableDeferred<AppUpdater.CheckResult?>()
        var asked = 0
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneAboutContent(
                    serverVersion = "v0.27.0",
                    appUpdateCheck = rememberAppUpdateCheck {
                        asked++
                        answer.await()
                    },
                )
            }
        }
        val button = composeRule.onNodeWithTag("phone-about-app-check-updates-btn")
        button.performScrollTo().assertIsDisplayed()
        button.assert(hasText("Check for updates"))
        button.performClick()
        // A disabled pill drops its click semantics, so its label is read from the text inside it.
        composeRule.onNode(
            hasTestTag("phone-about-app-check-updates-btn") and hasAnyDescendant(hasText("Checking…")),
            useUnmergedTree = true,
        ).assertExists()
        // A second tap while it looks asks nothing more.
        button.performClick()
        answer.complete(AppUpdater.CheckResult.UpToDate("0.2.2"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("phone-about-app-update-note", useUnmergedTree = true)
            .assertTextEquals("App is up to date (v0.2.2)")
        assertEquals(1, asked)
    }

    @Test
    fun `on a phone a failed check shows why and can be asked again`() {
        var result: AppUpdater.CheckResult? = AppUpdater.CheckResult.Failed("GitHub could not be reached.")
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneAboutContent(serverVersion = "v0.27.0", appUpdateCheck = rememberAppUpdateCheck { result })
            }
        }
        composeRule.onNodeWithTag("phone-about-app-check-updates-btn").performScrollTo().performClick()
        composeRule.onNodeWithTag("phone-about-app-update-note", useUnmergedTree = true)
            .assertTextEquals("GitHub could not be reached.")
        result = AppUpdater.CheckResult.Available("0.2.3")
        composeRule.onNodeWithTag("phone-about-app-check-updates-btn").performClick()
        composeRule.onNodeWithTag("phone-about-app-update-note", useUnmergedTree = true)
            .assertTextEquals("v0.2.3 is available")
    }

    @Test
    fun `a check that throws leaves a line, never a crash`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneAboutContent(
                    serverVersion = "v0.27.0",
                    appUpdateCheck = rememberAppUpdateCheck { throw IllegalStateException("Unexpected release list") },
                )
            }
        }
        composeRule.onNodeWithTag("phone-about-app-check-updates-btn").performScrollTo().performClick()
        composeRule.onNodeWithTag("phone-about-app-update-note", useUnmergedTree = true)
            .assertTextEquals("Unexpected release list")
        composeRule.onNodeWithTag("phone-about-app-check-updates-btn").assert(hasText("Check for updates"))
    }

    @Test
    @Config(sdk = [34], qualifiers = "sw800dp-w1280dp-h800dp")
    fun `on a tablet the PPM Android App row checks and shows what it found`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                AppVersionRow(
                    appUpdateCheck = rememberAppUpdateCheck { AppUpdater.CheckResult.Available("0.2.3") },
                )
            }
        }
        composeRule.onNodeWithText("PPM Android App").assertIsDisplayed()
        composeRule.onNodeWithTag("settings-app-update-note", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("settings-app-check-updates-btn").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("settings-app-update-note", useUnmergedTree = true)
            .assertTextEquals("v0.2.3 is available")
        // The guided tour opens from General's Learn PPM block, not from this row.
        composeRule.onNodeWithTag("settings-learn-ppm-btn").assertDoesNotExist()
        composeRule.onNodeWithText("v${BuildConfig.VERSION_NAME}").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "sw800dp-w1280dp-h800dp")
    fun `on a tablet an offline check says so`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                AppVersionRow(
                    appUpdateCheck = rememberAppUpdateCheck {
                        AppUpdater.CheckResult.Failed(IOException("Unable to resolve host").message!!)
                    },
                )
            }
        }
        composeRule.onNodeWithTag("settings-app-check-updates-btn").performClick()
        composeRule.onNodeWithTag("settings-app-update-note", useUnmergedTree = true)
            .assertTextEquals("Unable to resolve host")
    }
}
