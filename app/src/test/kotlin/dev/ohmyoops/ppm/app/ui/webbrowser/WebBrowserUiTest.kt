package dev.ohmyoops.ppm.app.ui.webbrowser

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserClientMessage
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserServerMessage
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserStates
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserTabInfo
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserConn
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserError
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserViewState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * PPM's browser with no socket (`WebBrowserContent`): the tablet's window layout (tab strip and
 * toolbar above the page, status bar below) and the phone's tab layout (toolbar below, panels in
 * sheets), the screens over the page, the page's dialogs, the AI banner and the panels.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class WebBrowserUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val sent = mutableListOf<WebBrowserClientMessage>()
    private val calls = mutableListOf<String>()

    private val tabs = listOf(
        WebBrowserTabInfo("t1", "https://example.com/", "Example Domain", loading = false, canBack = false, canForward = false, ai = false),
        WebBrowserTabInfo("t2", "http://localhost:5173/", "", loading = true, canBack = true, canForward = false, ai = true),
    )

    private val running = WebBrowserViewState(
        conn = WebBrowserConn.OPEN,
        browser = WebBrowserStates.RUNNING,
        ramMB = 512,
        tabs = tabs,
        activeTabId = "t1",
        maxTabs = 4,
        audioAvailable = true,
    )

    private fun show(state: WebBrowserViewState, phone: Boolean) {
        composeRule.setContent {
            var s by remember { mutableStateOf(state) }
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = phone) {
                WebBrowserContent(
                    s = s,
                    picture = null,
                    phone = phone,
                    latencyMs = 42,
                    muted = false,
                    cb = WebBrowserCallbacks(
                        send = { sent += it },
                        patch = { change -> s = change(s) },
                        reconnect = { calls += "reconnect" },
                        start = { calls += "start" },
                        openSettings = { calls += "settings" },
                        toggleMute = { calls += "mute" },
                        clearData = { calls += "clear" },
                        closeBrowser = { calls += "close" },
                        saveDownload = { calls += "save:${it.id}" },
                        pickFiles = { calls += "pick:${it.chooserId}" },
                        openOutside = { calls += "open:$it" },
                        keyboard = { calls += "keyboard" },
                    ),
                )
            }
        }
    }

    private fun count(text: String) = composeRule.onAllNodesWithText(text).fetchSemanticsNodes().size

    // ---- Tablet: the desktop window ----

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_runningBrowser_showsTabsToolbarAndStatus() {
        show(running, phone = false)
        composeRule.onNodeWithTag("web-browser-tabs").assertExists()
        composeRule.onNodeWithText("Example Domain").assertExists()
        // A tab with no title is named by its host.
        composeRule.onNodeWithText("localhost:5173").assertExists()
        composeRule.onNodeWithText("On host").assertExists()
        composeRule.onNodeWithText("42 ms").assertExists()
        composeRule.onNodeWithText("RAM 512 MB · 2 tabs").assertExists()
        composeRule.onNodeWithTag("web-browser-screen").assertDoesNotExist()

        composeRule.onNodeWithTag("web-browser-tab-t2").performClick()
        composeRule.onNodeWithContentDescription("Reload").performClick()
        composeRule.onNodeWithContentDescription("New tab").performClick()
        composeRule.onNodeWithContentDescription("Close Example Domain").performClick()
        composeRule.onNodeWithText("Stop").performClick()
        composeRule.waitForIdle()
        assertEquals(
            listOf(
                WebBrowserClientMessage.TabActivate("t2"),
                WebBrowserClientMessage.RELOAD,
                WebBrowserClientMessage.TabOpen(),
                WebBrowserClientMessage.TabClose("t1"),
            ),
            sent,
        )
        assertEquals(listOf("close"), calls)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_notDecided_offersSettingsAndTryAgain() {
        show(
            WebBrowserViewState(conn = WebBrowserConn.OPEN, error = WebBrowserError("not-decided", "Turn it on in Settings first.")),
            phone = false,
        )
        composeRule.onNodeWithText("The web browser is not turned on").assertExists()
        composeRule.onNodeWithText("Turn it on in Settings first.").assertExists()
        composeRule.onNodeWithText("Open Settings").performClick()
        composeRule.onNodeWithText("Try again").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("settings", "start"), calls)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_disconnected_reconnects() {
        show(WebBrowserViewState(conn = WebBrowserConn.CLOSED, connError = "Connection reset"), phone = false)
        composeRule.onNodeWithText("Disconnected from the browser").assertExists()
        composeRule.onNodeWithText("Connection reset").assertExists()
        composeRule.onNodeWithText("Reconnect").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("reconnect"), calls)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_stoppedAndElsewhere_screens() {
        show(running.copy(browser = WebBrowserStates.CRASHED, browserMessage = null), phone = false)
        composeRule.onNodeWithText("The browser closed unexpectedly").assertExists()
        composeRule.onNodeWithText("It stops by itself after a while unused, to give its memory back.").assertExists()
        composeRule.onNodeWithText("Start again").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("start"), calls)
        // The status bar shows only while the browser runs.
        composeRule.onNodeWithTag("web-browser-status").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_anotherDeviceInControl_offersUseHere() {
        show(running.copy(isController = false), phone = false)
        composeRule.onNodeWithText("In use on another device").assertExists()
        composeRule.onNodeWithText("Use here").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<WebBrowserClientMessage>(WebBrowserClientMessage.TAKEOVER), sent)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_pagePrompt_isTheSitesOwnCard_andAnswers() {
        show(running.copy(dialog = WebBrowserServerMessage.Dialog("d1", "prompt", "https://example.com", "Your name?", "Ann")), phone = false)
        composeRule.onNodeWithText("https://example.com says:").assertExists()
        composeRule.onNodeWithText("Your name?").assertExists()
        composeRule.onNodeWithText("OK").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<WebBrowserClientMessage>(WebBrowserClientMessage.DialogAnswer("d1", true, "Ann")), sent)
        composeRule.onNodeWithTag("web-browser-page-dialog").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_aiBannerAndBlockedBar() {
        show(
            running.copy(
                ai = WebBrowserServerMessage.Ai(active = true, sessionTitle = "Fix login", heldByUser = false),
                blocked = WebBrowserServerMessage.Blocked("http://169.254.169.254/", "metadata"),
            ),
            phone = false,
        )
        composeRule.onNodeWithText("AI is using the browser (Fix login).").assertExists()
        composeRule.onNodeWithText("Blocked http://169.254.169.254/ — cloud metadata addresses are always blocked").assertExists()
        composeRule.onNodeWithText("Take back").performClick()
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<WebBrowserClientMessage>(WebBrowserClientMessage.AI_RELEASE), sent)
        composeRule.onNodeWithTag("web-browser-blocked").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_downloadsAndMenuPanels() {
        show(
            running.copy(
                downloads = listOf(
                    WebBrowserServerMessage.Download("dl1", "report.pdf", 2048, 2048, "done"),
                    WebBrowserServerMessage.Download("dl2", "big.zip", null, 1_572_864, "progress"),
                ),
            ),
            phone = false,
        )
        // The badge counts only finished downloads.
        composeRule.onNodeWithText("1").assertExists()
        composeRule.onNodeWithContentDescription("Downloads").performClick()
        composeRule.onNodeWithText("report.pdf").assertExists()
        composeRule.onNodeWithText("2 KB").assertExists()
        composeRule.onNodeWithText("1.5 MB…").assertExists()
        composeRule.onNodeWithText("Save").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("save:dl1"), calls)

        // A tap outside the card (here, on More) only closes it, as a click outside the web's card does.
        composeRule.onNodeWithContentDescription("More").performClick()
        composeRule.onNodeWithTag("web-browser-panel").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("More").performClick()
        composeRule.onNodeWithText("Mute").assertExists()
        composeRule.onNodeWithText("Open in my browser").performClick()
        composeRule.onNodeWithText("Clear browsing data…").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("save:dl1", "open:https://example.com/", "clear"), calls)
        composeRule.onNodeWithTag("web-browser-panel").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun tablet_fileChooser_cancels() {
        show(running.copy(chooser = WebBrowserServerMessage.FileChooser("c1", multiple = true, accept = "")), phone = false)
        composeRule.onNodeWithText("The page wants files from you.").assertExists()
        composeRule.onNodeWithText("Choose from this device").performClick()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("pick:c1"), calls)
        assertEquals(listOf<WebBrowserClientMessage>(WebBrowserClientMessage.FileCancel("c1")), sent)
        composeRule.onNodeWithText("The page wants files from you.").assertDoesNotExist()
    }

    // ---- Phone: the tab ----

    @Test
    fun phone_runningBrowser_toolbarBelow_noStrip() {
        show(running, phone = true)
        composeRule.onNodeWithTag("web-browser-toolbar").assertExists()
        composeRule.onNodeWithTag("web-browser-tabs").assertDoesNotExist()
        // The status bar lives in the menu on a phone.
        composeRule.onNodeWithTag("web-browser-status").assertDoesNotExist()
        // The chip keeps only the dot and the latency on a phone.
        assertEquals(0, count("On host"))
        composeRule.onNodeWithText("42 ms").assertExists()
        composeRule.onNodeWithContentDescription("Keyboard").performClick()
        composeRule.onNodeWithContentDescription("Back").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("keyboard"), calls)
        // Back is off on a tab with no history.
        assertTrue(sent.isEmpty())
    }

    @Test
    fun phone_tabsSheet_opensANewTab() {
        show(running, phone = true)
        composeRule.onNodeWithContentDescription("Tabs").performClick()
        composeRule.onNodeWithText("Tabs").assertExists()
        composeRule.onNodeWithText("Example Domain").assertExists()
        composeRule.onNodeWithText("New tab").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf<WebBrowserClientMessage>(WebBrowserClientMessage.TabOpen()), sent)
    }

    @Test
    fun phone_menuSheet_carriesTheStatusBar() {
        show(running, phone = true)
        composeRule.onNodeWithContentDescription("More").performClick()
        composeRule.onNodeWithText("Close the browser on the host").assertExists()
        composeRule.onNodeWithTag("web-browser-status").assertExists()
        composeRule.onNodeWithText("Mute").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("mute"), calls)
    }

    @Test
    fun phone_infoSheet_explainsOnHost() {
        show(running, phone = true)
        composeRule.onNodeWithContentDescription("Runs on the host machine — click for details").performClick()
        composeRule.onNodeWithText("Browser on the host").assertExists()
        composeRule.onNodeWithText("Its own profile: it does not share logins with your Chrome, nor with AI chats' Playwright.").assertExists()
    }

    @Test
    fun phone_starting_showsTheSpinnerScreen() {
        show(WebBrowserViewState(conn = WebBrowserConn.CONNECTING), phone = true)
        composeRule.onNodeWithText("Starting the browser on the host…").assertExists()
        assertEquals(1, composeRule.onAllNodesWithTag("web-browser-screen").fetchSemanticsNodes().size)
    }

    @Test
    fun acceptListBecomesMimeTypes() {
        assertEquals(listOf("*/*"), acceptMimeTypes("").toList())
        assertEquals(listOf("*/*"), acceptMimeTypes(".png,image/jpeg").toList())
        assertEquals(listOf("image/png", "application/pdf"), acceptMimeTypes("image/png, application/pdf").toList())
    }
}
