package dev.ohmyoops.ppm.app.ui.remotedesktop

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.remotedesktop.HostActionResult
import dev.ohmyoops.ppm.state.remotedesktop.InputBlocked
import dev.ohmyoops.ppm.state.remotedesktop.RemoteDesktopCapabilities
import dev.ohmyoops.ppm.protocol.WireJson
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The Windows host's side of the checklist and the viewer (`c81ca5464`…`19bb26e67`): a `choice` row with
 * its steps, warning, safety note and its own Continue; a host action that reports back; the safety net's
 * one notice; the "Windows is ignoring input" bar; and Settings → Run without a monitor. Phone and tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h900dp-xhdpi")
class RemoteDesktopWindowsHostUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<String>()

    @After fun tearDown() = server.close()

    private fun json(body: String, status: Int = 200) =
        MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()

    private fun serve(answer: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += "${request.method} ${request.url.encodedPath}"
                return answer(request)
            }
        }
        server.start()
    }

    private fun model() = AppModel(ApplicationProvider.getApplicationContext<Application>()).also {
        it.api = ApiClient(server.url("/"), "t")
    }

    private fun waitForTag(tag: String) = composeRule.waitUntil(5_000) {
        composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForText(text: String) = composeRule.waitUntil(5_000) {
        composeRule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private val capsJson = """{"platform":"win32","videoReady":true,"inputReady":true,"requirements":[
        {"id":"ffmpeg","ok":true,"gates":"video","title":"FFmpeg","detail":"ok","actions":[]},
        {"id":"session","ok":false,"gates":"choice","title":"Your Windows session is disconnected",
         "detail":"An RDP window closed, so Windows draws nothing.",
         "steps":["Bring the session back to this PC's screen.","Connect again."],
         "warning":"The session is left unlocked at the PC.",
         "safety":"If you cannot reach the PC within 5 minutes, Windows turns a virtual display on.",
         "actions":[{"kind":"host","label":"Bring my session back","action":"reattach"},{"kind":"continue","label":"Continue as it is"}]}
    ]}"""

    private fun checkGate(mobile: Boolean) {
        serve { req ->
            when (req.url.encodedPath) {
                "/api/remote-desktop/capabilities" -> json("""{"ok":true,"data":$capsJson}""")
                "/api/remote-desktop/headless-helper/rescue" ->
                    json("""{"ok":true,"data":{"armed":null,"notice":{"at":"2026-11-28T10:00:00Z","outcome":"display-on"}}}""")
                "/api/remote-desktop/requirements/session/reattach" ->
                    json("""{"ok":true,"data":{"ok":false,"pending":true,"message":"Windows has not answered yet."}}""")
                else -> json("""{"ok":false,"error":"Not found"}""", 404)
            }
        }
        val model = model()
        val caps = RemoteDesktopCapabilities.from(WireJson.parse(capsJson))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                RemoteDesktopReadinessGate(model = model, initialCaps = caps, onCancel = {}) { BasicText("Viewer Ready") }
            }
        }

        // Ready, but a choice waits: the checklist stays, with the row's own Continue and no generic one.
        composeRule.onNodeWithTag("remote-desktop-readiness-gate").assertIsDisplayed()
        composeRule.onNodeWithText("choose one", useUnmergedTree = true).assertExists()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("remote-desktop-readiness-continue")).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("remote-desktop-requirement-session-steps", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Bring the session back to this PC's screen.", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("remote-desktop-requirement-session-warning", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("remote-desktop-requirement-session-safety", useUnmergedTree = true).assertExists()

        // The safety net's notice, read from the host, dismissed for good on this device.
        waitForTag("remote-desktop-rescue-notice")
        composeRule.onNodeWithText(
            "PPM turned the virtual display on because nobody could see this PC for 5 minutes.",
            useUnmergedTree = true,
        ).assertExists()
        composeRule.onNodeWithTag("remote-desktop-rescue-notice-dismiss", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("remote-desktop-rescue-notice"), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals("2026-11-28T10:00:00Z", RescueNoticeSeen.read(ApplicationProvider.getApplicationContext()))

        // A host action not answered yet says so, in its neutral colour.
        composeRule.onNodeWithTag("remote-desktop-requirement-session-reattach", useUnmergedTree = true).performClick()
        waitForTag("remote-desktop-requirement-session-reattach-result-pending")
        composeRule.onNodeWithText("Windows has not answered yet.", useUnmergedTree = true).assertExists()
        assertTrue(requests.contains("POST /api/remote-desktop/requirements/session/reattach"))

        // The row's own Continue opens the viewer.
        composeRule.onNodeWithTag("remote-desktop-requirement-session-continue", useUnmergedTree = true).performClick()
        waitForText("Viewer Ready")
    }

    @Test fun `tablet - a choice row, a host action and the safety net's notice`() = checkGate(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - a choice row, a host action and the safety net's notice`() = checkGate(mobile = true)

    private fun checkBars(mobile: Boolean) {
        var blocked by mutableStateOf<InputBlocked?>(InputBlocked("Task Manager"))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column {
                    RemoteDesktopInputBlockedBar(blocked)
                    HostActionButton("Turn the display on", "act-ok") { HostActionResult(ok = true, message = "The display is on.") }
                    HostActionButton("Bring it back", "act-failed") { HostActionResult(ok = false, message = "The helper is not set up.") }
                }
            }
        }
        composeRule.onNodeWithText(
            "Windows is ignoring input: Task Manager runs as administrator. Bring another window to the front on the PC.",
            useUnmergedTree = true,
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("remote-desktop-input-blocked-dismiss", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("remote-desktop-input-blocked"), useUnmergedTree = true).fetchSemanticsNodes().size)
        // A new block of another app shows again; with no app named, the window in front is.
        blocked = InputBlocked(null)
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Windows is ignoring input: the window in front runs as administrator. Bring another window to the front on the PC.",
            useUnmergedTree = true,
        ).assertIsDisplayed()

        composeRule.onNodeWithTag("act-ok", useUnmergedTree = true).performClick()
        waitForTag("act-ok-result-ok")
        composeRule.onNodeWithTag("act-failed", useUnmergedTree = true).performClick()
        waitForTag("act-failed-result-failed")
        composeRule.onNodeWithText("The helper is not set up.", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test fun `tablet - the input-blocked bar and host action results`() = checkBars(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - the input-blocked bar and host action results`() = checkBars(mobile = true)

    private val notSetUp =
        """{"supported":true,"usable":false,"installed":false,"outdated":false,"otherUser":false,"virtualDisplay":false,"lastRun":null,"job":null}"""
    private val setUp =
        """{"supported":true,"usable":true,"installed":true,"outdated":false,"tooOld":false,"otherUser":false,"virtualDisplay":true,"lastRun":null,"job":null}"""

    private fun checkHelper(mobile: Boolean) {
        val installed = java.util.concurrent.atomic.AtomicBoolean(false)
        serve { req ->
            when ("${req.method} ${req.url.encodedPath}") {
                "GET /api/remote-desktop/headless-helper" -> json("""{"ok":true,"data":${if (installed.get()) setUp else notSetUp}}""")
                "POST /api/remote-desktop/headless-helper/install" -> {
                    installed.set(true)
                    json("""{"ok":true,"data":{"started":true}}""")
                }
                else -> json("""{"ok":false,"error":"Not found"}""", 404)
            }
        }
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column { HeadlessHelperSection(model) }
            }
        }
        waitForTag("headless-helper-section")
        composeRule.onNodeWithText(HEADLESS_HELPER_TITLE, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Not set up.", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Set up", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("headless-helper-remove")).fetchSemanticsNodes().size)

        // Nothing is installed before the confirmation says what will be.
        composeRule.onNodeWithTag("headless-helper-install").performClick()
        waitForTag("headless-helper-confirm")
        composeRule.onNodeWithText(HEADLESS_HELPER_CONFIRM_TITLE, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText(
            "Windows will show an administrator prompt on this PC. After you approve it, PPM installs:",
            useUnmergedTree = true,
        ).assertExists()
        assertTrue(requests.none { it.startsWith("POST") })
        composeRule.onNodeWithTag("headless-helper-confirm-install", useUnmergedTree = true).performClick()

        waitForText("Set up. From the Remote Desktop checklist PPM can bring your session back and turn on a virtual display.")
        assertTrue(requests.contains("POST /api/remote-desktop/headless-helper/install"))
        composeRule.onNodeWithText("Reinstall", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("headless-helper-remove").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("headless-helper-confirm"), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun `tablet - Run without a monitor is set up after its confirmation`() = checkHelper(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - Run without a monitor is set up after its confirmation`() = checkHelper(mobile = true)

    @Test fun `an older host without the helper's route shows no section`() {
        serve { json("""{"ok":false,"error":"Not found"}""", 404) }
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column {
                    HeadlessHelperSection(model)
                    BasicText("after")
                }
            }
        }
        composeRule.waitUntil(5_000) { requests.isNotEmpty() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("after").assertIsDisplayed()
        assertEquals(0, composeRule.onAllNodes(hasTestTag("headless-helper-section")).fetchSemanticsNodes().size)
    }
}
