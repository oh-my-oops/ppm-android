package dev.ohmyoops.ppm.app.ui.remotedesktop

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.ohmyoops.ppm.state.remotedesktop.InputBlocked
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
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
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.state.remotedesktop.AppPathChoice
import dev.ohmyoops.ppm.state.remotedesktop.CONSOLE_HOST_BROWSER_TEXT
import dev.ohmyoops.ppm.state.remotedesktop.consoleHostBlockedText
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
 * The Console Host's side of Remote Desktop (`f991e43c7`, `a17e2e3db`, `81e11040b`, `fa8832ca7`,
 * `ed73ff38c`): the box picks its way in before the old viewer, and Settings shows the service and
 * its emergency off. Phone and tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h900dp-xhdpi")
class ConsoleHostUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<Pair<String, String>>()

    @After fun tearDown() = server.close()

    private fun json(body: String, status: Int = 200) =
        MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()

    private fun serve(answer: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += "${request.method} ${request.url.encodedPath}" to (request.body?.utf8() ?: "")
                return answer(request)
            }
        }
        server.start()
    }

    private fun serveStatus(status: String?, code: Int = 200) = serve { req ->
        when (req.url.encodedPath) {
            "/api/console-host/status" ->
                if (status == null) json("""{"ok":false,"error":"Not found"}""", code) else json("""{"ok":true,"data":$status}""")
            "/api/console-host/path-used" -> json("""{"ok":true,"data":{}}""")
            "/api/console-host/off" -> json("""{"ok":true,"data":{"off":true}}""")
            else -> json("""{"ok":false,"error":"Not found"}""", 404)
        }
    }

    private fun model() = AppModel(ApplicationProvider.getApplicationContext<Application>()).also {
        it.api = ApiClient(server.url("/"), "t")
    }

    private fun count(path: String) = requests.count { it.first == path }

    private fun waitForTag(tag: String) = composeRule.waitUntil(5_000) {
        composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForText(text: String) = composeRule.waitUntil(5_000) {
        composeRule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun tagCount(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun pathUsed(): Triple<String?, String?, Boolean?> {
        composeRule.waitUntil(5_000) { count("POST /api/console-host/path-used") == 1 }
        val body = WireJson.parse(requests.first { it.first == "POST /api/console-host/path-used" }.second)
        return Triple(body["path"].string, body["reason"].string, body["fallback"].bool)
    }

    @Composable
    private fun OldViewer() {
        val doors = LocalRemoteDesktopDoors.current
        Column {
            BasicText("old viewer")
            doors.unlockAdmin?.let { BasicText("unlock", Modifier.clickable(onClick = it).testTag("test-unlock")) }
            doors.viewerCannotWork?.let { BasicText("cannot", Modifier.clickable(onClick = it).testTag("test-cannot-work")) }
        }
    }

    private fun click(tag: String) {
        waitForTag(tag)
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).performClick()
    }

    private fun reports(n: Int): List<Triple<String?, String?, Boolean?>> {
        composeRule.waitUntil(5_000) { count("POST /api/console-host/path-used") >= n }
        composeRule.waitForIdle()
        return requests.filter { it.first == "POST /api/console-host/path-used" }.map {
            val body = WireJson.parse(it.second)
            Triple(body["path"].string, body["reason"].string, body["fallback"].bool)
        }
    }

    private val ordinary = Triple<String?, String?, Boolean?>("legacy", "ordinary", false)

    private val on = """{"supported":true,"service":"on","relayEnabled":true,"directOrigin":"https://hien-pc.t.ts.net:8444",
        "directListening":true,"paths":{"counts":{},"fallbacks":0}}"""

    // ── The box ────────────────────────────────────────────────────────

    private fun olderPpmKeepsTheOldViewer(mobile: Boolean) {
        serveStatus(null, 404)
        val model = model()
        model.setRemoteDesktopWarningDismissedPref(false)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                RemoteDesktopAppBody(model = model)
            }
        }
        waitForTag("remote-desktop-warning-gate")
        assertEquals(0, tagCount("console-host-shell"))
        composeRule.waitForIdle()
        assertEquals(1, count("GET /api/console-host/status"))
        assertEquals(0, count("POST /api/console-host/path-used"))
    }

    @Test fun `phone - a PPM without the service keeps the old Remote Desktop and reports nothing`() = olderPpmKeepsTheOldViewer(true)

    @Test fun `tablet - a PPM without the service keeps the old Remote Desktop and reports nothing`() = olderPpmKeepsTheOldViewer(false)

    @Test
    fun `a host whose service is not installed takes the old path and counts it`() {
        serveStatus("""{"supported":true,"service":"absent","paths":{"counts":{},"fallbacks":0}}""")
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                ConsoleHostGate(model = model, onClose = {}, probe = { error("no page to try") }) { BasicText("old viewer") }
            }
        }
        waitForText("old viewer")
        assertEquals(Triple("legacy", "not-installed", true), pathUsed())
    }

    @Test
    fun `an unreadable status keeps the person in through the old path`() {
        serveStatus(null, 500)
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                ConsoleHostGate(model = model, onClose = {}, probe = { false }) { BasicText("old viewer") }
            }
        }
        waitForText("old viewer")
        assertEquals(Triple("legacy", "status-unknown", true), pathUsed())
    }

    private fun serviceOnOpensInTheBrowser(mobile: Boolean) {
        serveStatus(on)
        val model = model()
        val opened = mutableListOf<String>()
        val tried = mutableListOf<String>()
        var closed = 0
        composeRule.setContent {
            CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                override fun openUri(uri: String) { opened += uri }
            }) {
                PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                    ConsoleHostGate(model = model, onClose = { closed++ }, probe = { tried += it; true }) { OldViewer() }
                }
            }
        }
        waitForText("old viewer")
        assertEquals(listOf(ordinary), reports(1))
        assertEquals("PPM's own viewer opens with no probe", emptyList<String>(), tried)
        click("test-unlock")
        waitForTag("console-host-open-window")
        assertEquals(listOf("https://hien-pc.t.ts.net:8444"), tried)
        composeRule.onNodeWithText(CONSOLE_HOST_BROWSER_TEXT, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Remote Desktop", useUnmergedTree = true).assertExists()
        assertEquals(0, composeRule.onAllNodes(hasText("old viewer")).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("console-host-open-window", useUnmergedTree = true).performClick()
        assertEquals(listOf("https://hien-pc.t.ts.net:8444"), opened)
        assertEquals(listOf(ordinary, Triple("direct-window", "tailscale-browser", false)), reports(2))

        // The phone's strip holds the only way to close the box; a tablet's tab or window has its own.
        if (mobile) {
            val height = composeRule.onNodeWithTag("console-host-close", useUnmergedTree = true).fetchSemanticsNode().size.height
            val density = composeRule.density.density
            assertTrue("close is a 44 dp target", height >= (44 * density).toInt() - 1)
            composeRule.onNodeWithTag("console-host-close", useUnmergedTree = true).performClick()
            assertEquals(1, closed)
        } else {
            assertEquals(0, tagCount("console-host-close"))
        }
    }

    @Test fun `phone - with the service on and its page reachable, Remote Desktop opens in the browser`() = serviceOnOpensInTheBrowser(true)

    @Test fun `tablet - with the service on and its page reachable, Remote Desktop opens in the browser`() = serviceOnOpensInTheBrowser(false)

    private fun serviceOnNoWayIn(mobile: Boolean) {
        serveStatus(on.replace("\"relayEnabled\":true", "\"relayEnabled\":false"))
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                ConsoleHostGate(model = model, onClose = {}, probe = { false }) { OldViewer() }
            }
        }
        click("test-unlock")
        waitForTag("console-host-blocked")
        composeRule.onNodeWithText(consoleHostBlockedText("relay-off"), useUnmergedTree = true).assertExists()
        // The admin door never quietly falls back to the old path.
        assertEquals(0, composeRule.onAllNodes(hasText("old viewer")).fetchSemanticsNodes().size)
        assertEquals(Triple("blocked", "relay-off", false), reports(2).last())
        assertEquals(0, tagCount("console-host-open-ppm"))
        click("console-host-retry")
        composeRule.waitUntil(5_000) { count("GET /api/console-host/status") == 3 }
        assertEquals(3, reports(3).size)
        waitForTag("console-host-blocked")
        // And there is a way back to PPM's own viewer.
        click("console-host-back")
        waitForText("old viewer")
        assertEquals(ordinary, reports(4).last())
    }

    @Test fun `phone - with the service on and no way in, the box says why and tries again`() = serviceOnNoWayIn(true)

    @Test fun `tablet - with the service on and no way in, the box says why and tries again`() = serviceOnNoWayIn(false)

    @Test
    fun `with the service off PPM's viewer offers no unlock`() {
        serveStatus("""{"supported":true,"service":"off","paths":{"counts":{},"fallbacks":0}}""")
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                ConsoleHostGate(model = model, onClose = {}, probe = { error("no page to try") }) { OldViewer() }
            }
        }
        waitForText("old viewer")
        assertEquals(listOf(Triple("legacy", "switched-off", true)), reports(1))
        assertEquals(0, tagCount("test-unlock"))
        assertEquals(0, tagCount("test-cannot-work"))
    }

    @Test
    fun `a viewer that cannot work hands over to the service's paths, with no way back to it`() {
        serveStatus(on)
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                ConsoleHostGate(model = model, onClose = {}, probe = { true }) { OldViewer() }
            }
        }
        click("test-cannot-work")
        waitForTag("console-host-open-window")
        assertEquals(Triple("direct-window", "ordinary-unavailable", false), reports(2).last())
        assertEquals(0, tagCount("console-host-back"))
    }

    @Test
    fun `Try again after a failed viewer goes back to PPM's own viewer`() {
        serveStatus(on.replace("\"relayEnabled\":true", "\"relayEnabled\":false"))
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                ConsoleHostGate(model = model, onClose = {}, probe = { false }) { OldViewer() }
            }
        }
        click("test-cannot-work")
        waitForTag("console-host-blocked")
        click("console-host-retry")
        waitForText("old viewer")
    }

    @Test
    fun `through PPM with user rights only, the admin door asks for Tailscale`() {
        serveStatus(on.replace("\"relayEnabled\":true", "\"relayEnabled\":true,\"relayRights\":\"user\""))
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                ConsoleHostGate(model = model, onClose = {}, probe = { false }) { OldViewer() }
            }
        }
        click("test-unlock")
        waitForTag("console-host-blocked")
        composeRule.onNodeWithText(consoleHostBlockedText("tailscale-only"), useUnmergedTree = true).assertExists()
        assertEquals(Triple("blocked", "tailscale-only", false), reports(2).last())
    }

    @Test
    fun `the real screen hands over when the host cannot show its screen`() {
        serveStatus(on)
        val model = model()
        model.setRemoteDesktopWarningDismissedPref(true)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                RemoteDesktopAppBody(model = model)
            }
        }
        // The capabilities read fails here, which is one of the two ways the viewer cannot work.
        waitForTag("console-host-shell")
    }

    @Test
    fun `the input-blocked bar offers Unlock only where the box does`() {
        var unlocked = 0
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                Column {
                    CompositionLocalProvider(LocalRemoteDesktopDoors provides RemoteDesktopDoors(unlockAdmin = { unlocked++ })) {
                        RemoteDesktopInputBlockedBar(InputBlocked(app = "regedit.exe"))
                    }
                }
            }
        }
        click("remote-desktop-input-blocked-unlock")
        assertEquals(1, unlocked)
    }

    @Test
    fun `a relay that would work in a browser offers PPM's address there`() {
        val opened = mutableListOf<String>()
        composeRule.setContent {
            CompositionLocalProvider(LocalUriHandler provides object : UriHandler {
                override fun openUri(uri: String) { opened += uri }
            }) {
                PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                    ConsoleHostShell(
                        choice = AppPathChoice("blocked", "relay-needs-browser", false),
                        origin = null,
                        serverUrl = "https://ppm.example.com/",
                        onClose = {},
                        onRetry = {},
                    )
                }
            }
        }
        composeRule.onNodeWithText(consoleHostBlockedText("relay-needs-browser"), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("console-host-open-ppm", useUnmergedTree = true).performClick()
        assertEquals(listOf("https://ppm.example.com/"), opened)
    }

    @Test
    fun `while it decides, the box says Connecting with a way to close it`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                ConsoleHostShell(choice = null, origin = null, serverUrl = null, onClose = {}, onRetry = {})
            }
        }
        assertEquals(2, composeRule.onAllNodes(hasText("Connecting…"), useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("console-host-close", useUnmergedTree = true).assertExists()
    }

    // ── Settings → Remote Desktop ─────────────────────────────────────

    private val full = """{"supported":true,"service":"on","coreVersion":"0.4.1","uiVersion":"0.4.0","relayEnabled":true,
        "directOrigin":"https://hien-pc.t.ts.net:8444","directListening":true,"mode":"real",
        "tunnel":{"hostname":"rd.example.com","rights":"full"},"lockout":{"direct":false,"relay":true,"tunnel":false},
        "paths":{"counts":{"direct":1,"direct-window":0,"relay":2,"legacy":5,"blocked":0},"fallbacks":3,
        "last":{"path":"legacy","at":"2026-12-01T10:00:00.000Z"}}}"""

    private fun settingsShowTheService(mobile: Boolean) {
        serveStatus(full)
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column { ConsoleHostSettingsSection(model) }
            }
        }
        waitForTag("console-host-facts")
        composeRule.onNodeWithText("Sign-in and lock screen service", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Running", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("core 0.4.1 · viewer 0.4.0", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("https://rd.example.com · full rights", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("through PPM after too many failed attempts", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Tailscale 1 · through PPM 2 · old path 5", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("3 times", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("console-host-admin-commands", useUnmergedTree = true).assertExists()
        // Restarting the machine is offered only on PPM's own page.
        assertEquals(0, composeRule.onAllNodes(hasText("Restart machine", substring = true), useUnmergedTree = true).fetchSemanticsNodes().size)

        // Switch off asks first; Cancel leaves it on.
        composeRule.onNodeWithTag("console-host-switch-off", useUnmergedTree = true).performClick()
        composeRule.onNodeWithText("Switch it off now?", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("console-host-switch-off-cancel", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(0, count("POST /api/console-host/off"))

        composeRule.onNodeWithTag("console-host-switch-off", useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag("console-host-switch-off-confirm", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) { count("POST /api/console-host/off") == 1 && count("GET /api/console-host/status") == 2 }
        composeRule.waitUntil(5_000) { model.toasts.any { it.message.title == "The service is off" } }
        if (mobile) {
            // The bordered button reports its inner box; the row it sits in is its full 44 dp height.
            val h = composeRule.onNodeWithTag("console-host-actions", useUnmergedTree = true).fetchSemanticsNode().size.height
            assertTrue("a 44 dp button on a phone", h >= (44 * composeRule.density.density).toInt() - 1)
        }
    }

    @Test fun `phone - Settings shows the service, its address and lockout, and switches it off after asking`() = settingsShowTheService(true)

    @Test fun `tablet - Settings shows the service, its address and lockout, and switches it off after asking`() = settingsShowTheService(false)

    @Test
    fun `Settings shows nothing from a PPM without the service, and says so when the state cannot be read`() {
        serveStatus(null, 404)
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                Column { ConsoleHostSettingsSection(model) }
            }
        }
        composeRule.waitUntil(5_000) { count("GET /api/console-host/status") == 1 }
        // The answer reaches the app a moment after the server counts the request.
        composeRule.waitUntil(5_000) { tagCount("console-host-settings") == 0 }
        composeRule.waitForIdle()
        assertEquals(0, tagCount("console-host-settings"))
        assertEquals(1, count("GET /api/console-host/status"))
    }

    @Test
    fun `an unreadable state says so, and a host without the service shows no commands`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column {
                    ConsoleHostSettingsContent(ConsoleHostSettingsLoad.Failed, confirming = false, busy = false, onAskSwitchOff = {}, onCancel = {}, onSwitchOff = {})
                    ConsoleHostSettingsContent(
                        ConsoleHostSettingsLoad.Read(
                            dev.ohmyoops.ppm.state.remotedesktop.ConsoleHostOverview(supported = false, service = "absent"),
                        ),
                        confirming = false, busy = false, onAskSwitchOff = {}, onCancel = {}, onSwitchOff = {},
                    )
                }
            }
        }
        composeRule.onNodeWithText("Could not read the service's state.", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Not available on this platform yet", useUnmergedTree = true).assertExists()
        assertEquals(0, tagCount("console-host-admin-commands"))
        assertEquals(0, tagCount("console-host-switch-off"))
    }
}
