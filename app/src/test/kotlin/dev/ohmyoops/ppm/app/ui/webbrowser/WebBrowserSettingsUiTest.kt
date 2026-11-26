package dev.ohmyoops.ppm.app.ui.webbrowser

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.CollabApprovalCard
import dev.ohmyoops.ppm.chat.LocalPpmApprovals
import dev.ohmyoops.ppm.chat.PpmApprovals
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.SessionCollabAnswer
import dev.ohmyoops.ppm.protocol.SessionCollabApprovalInput
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserBinary
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserCapabilities
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Settings → Web Browser with no server behind it, on the phone and on a tablet, and the chat's
 * card asking to drive the browser.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WebBrowserSettingsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val saved = mutableListOf<WebBrowserSettings>()
    private val calls = mutableListOf<String>()

    private fun caps(settings: WebBrowserSettings = WebBrowserSettings(), browsers: Boolean = true, publicRequest: Boolean = false) = WebBrowserCapabilities(
        available = browsers,
        enabled = settings.enabled,
        browsers = if (browsers) listOf(WebBrowserBinary("/usr/bin/google-chrome", "Google Chrome", "131.0")) else emptyList(),
        installHint = if (browsers) null else "Install Chrome: sudo pacman -S chromium",
        publicRequest = publicRequest,
        state = "stopped",
        settings = settings,
    )

    private fun show(caps: WebBrowserCapabilities?, phone: Boolean, loadError: String? = null) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = phone) {
                Box(Modifier.verticalScroll(rememberScrollState())) {
                    WebBrowserSettingsContent(
                        caps = caps,
                        loadError = loadError,
                        save = { saved += it },
                        openBrowser = { calls += "open" },
                        clearData = { calls += "clear" },
                    )
                }
            }
        }
    }

    private fun count(text: String) = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun turningItOnSavesAndOffersTheBrowser(phone: Boolean) {
        show(caps(), phone)
        composeRule.onNodeWithText("Turn on the web browser").assertExists()
        assertEquals(0, count("Open the browser"))
        composeRule.onNodeWithText("Auto (up to 30 fps, follows the connection)").assertExists()
        // Both reach warnings: a public link with local reach, and AI control.
        composeRule.onNodeWithText(
            "With a public link on, anyone holding PPM's password over the Internet can use this browser to open this machine's local services and the devices on your home network.",
        ).assertExists()
        composeRule.onNodeWithText("A page can try to talk an AI into clicking things on sites this browser is signed in to.").assertExists()
        composeRule.onNodeWithTag("web-browser-settings-enabled").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(WebBrowserSettings(enabled = true)), saved)
        composeRule.onNodeWithTag("web-browser-settings-ai").performScrollTo().performClick()
        composeRule.onNodeWithText("Clear browsing data…").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(WebBrowserSettings(aiControl = false), saved.last())
        assertEquals(listOf("clear"), calls)
    }

    @Test
    fun turningItOn_onThePhone() = turningItOnSavesAndOffersTheBrowser(phone = true)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun turningItOn_onTheTablet() = turningItOnSavesAndOffersTheBrowser(phone = false)

    private fun aPublicLinkLocksTheReachSwitches(phone: Boolean) {
        show(caps(WebBrowserSettings(enabled = true, autoFps = false, fpsCap = 9, jpegQuality = 50), browsers = false, publicRequest = true), phone)
        composeRule.onNodeWithText("Open the browser").performClick()
        composeRule.onNodeWithText("No Chrome or Edge found on this host. Install Chrome: sudo pacman -S chromium").assertExists()
        composeRule.onNodeWithText("You are on a public link: these can only be changed from the LAN or Tailscale.").assertExists()
        composeRule.onNodeWithText("Custom (9 fps)").assertExists()
        composeRule.onNodeWithTag("web-browser-settings-lan").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(emptyList<WebBrowserSettings>(), saved)
        assertEquals(listOf("open"), calls)
    }

    @Test
    fun publicLink_onThePhone() = aPublicLinkLocksTheReachSwitches(phone = true)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun publicLink_onTheTablet() = aPublicLinkLocksTheReachSwitches(phone = false)

    @Test
    fun anOlderServer_saysSoInline() {
        show(null, phone = true, loadError = "Not found")
        composeRule.onNodeWithText("Not found").assertExists()
    }

    private val answers = mutableListOf<Pair<String, SessionCollabAnswer>>()
    private val approvals = object : PpmApprovals {
        override suspend fun answerCollab(requestId: String, answer: SessionCollabAnswer) {
            answers += requestId to answer
        }

        override suspend fun answerDb(requestId: String, approved: Boolean, password: String?) = Unit
    }

    private fun theBrowserCardAsksOnce(phone: Boolean) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = phone) {
                CompositionLocalProvider(LocalPpmApprovals provides approvals) {
                    CollabApprovalCard("wb-1", SessionCollabApprovalInput.Browser("https://example.com"))
                }
            }
        }
        composeRule.onNodeWithText("The AI wants to use PPM's web browser").assertExists()
        composeRule.onNodeWithText("First page: https://example.com").assertExists()
        composeRule.onNodeWithText(
            "Sites that browser is signed in to are signed in for the AI too. Allow for this chat lasts until PPM restarts.",
        ).assertExists()
        composeRule.onNodeWithText("Deny").assertExists()
        composeRule.onNodeWithText("Allow once").assertExists()
        composeRule.onNodeWithText("Allow for this session").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("wb-1" to SessionCollabAnswer.ALLOW_SESSION), answers)
    }

    @Test
    fun browserApprovalCard_onThePhone() = theBrowserCardAsksOnce(phone = true)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun browserApprovalCard_onTheTablet() = theBrowserCardAsksOnce(phone = false)
}
