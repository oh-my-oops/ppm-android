package dev.ohmyoops.ppm.app.ui.remotedesktop

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.robolectric.Shadows.shadowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.CopyOnWriteArrayList

/** Settings → Remote Desktop → "Admin screens": passkey, or the owner's own Tailscale devices. */
@RunWith(RobolectricTestRunner::class)
class AdminUnlockRowUiTest {
    private val composeRule = createAndroidComposeRule<androidx.activity.ComponentActivity>()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val requests = CopyOnWriteArrayList<Pair<String, String>>()

    @After fun tearDown() = server.close()

    private fun json(body: String, status: Int = 200) =
        MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()

    private fun status(service: String = "on", ceiling: String = "tailscale-device", preference: String = "passkey", effective: String = "passkey", unlock: Boolean = true) =
        """{"supported":true,"service":"$service"""" +
            (if (unlock) ""","adminUnlock":{"ceiling":"$ceiling","preference":"$preference","effective":"$effective"}""" else "") + "}"

    private fun show(status: String, mobile: Boolean, putStatus: Int = 200): AppModel {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                requests += "${request.method} $path" to (request.body?.utf8() ?: "")
                return when (path) {
                    "/api/console-host/status" -> json("""{"ok":true,"data":$status}""")
                    "/api/console-host/admin-unlock" ->
                        if (putStatus == 200) json("""{"ok":true,"data":{}}""") else json("""{"ok":false,"error":"The service refused"}""", putStatus)
                    else -> json("""{"ok":false,"error":"Not found"}""", 404)
                }
            }
        }
        server.start()
        val app = ApplicationProvider.getApplicationContext<Application>()
        // The merged manifest declares it; this module's unit tests have none.
        shadowOf(app).grantPermissions(app.packageName + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val model = AppModel(app).also { it.api = ApiClient(server.url("/"), "t") }
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { ConsoleHostSettingsSection(model) }
            }
        }
        waitFor { tags("console-host-service-state") > 0 }
        return model
    }

    private fun waitFor(condition: () -> Boolean) = composeRule.waitUntil(5_000) { condition() }
    private fun tags(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size
    private fun texts(text: String) = composeRule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().size
    private fun node(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true)
    private fun tap(tag: String) {
        node(tag).performScrollTo().performClick()
        composeRule.waitForIdle()
    }
    private fun puts() = requests.filter { it.first == "PUT /api/console-host/admin-unlock" }.map { it.second }
    private fun reads() = requests.count { it.first == "GET /api/console-host/status" }

    private fun noRow(status: String) {
        show(status, mobile = true)
        composeRule.waitForIdle()
        assertEquals(0, tags("admin-unlock-row"))
    }

    @Test fun `a service that is off offers no Admin screens row`() = noRow(status(service = "off"))

    @Test fun `a service older than the setting offers no Admin screens row`() = noRow(status(unlock = false))

    private fun notAllowedByTheAdministrator(mobile: Boolean) {
        show(status(ceiling = "passkey", preference = "passkey"), mobile)
        node("admin-unlock-row").assertExists()
        node("admin-unlock-passkey").assertIsSelected()
        node("admin-unlock-tailscale-device").assertIsNotEnabled()
        assertEquals(1, texts("A passkey scan opens admin screens."))
        assertEquals(1, texts("update.ps1 -AdminUnlock tailscale-device"))
        tap("admin-unlock-tailscale-device")
        assertEquals(0, tags("admin-unlock-confirm"))
        tap("admin-unlock-passkey")
        assertEquals(emptyList<String>(), puts())
    }

    @Test fun `phone - Tailscale devices stay disabled until an administrator allows them`() = notAllowedByTheAdministrator(true)

    @Test fun `tablet - Tailscale devices stay disabled until an administrator allows them`() = notAllowedByTheAdministrator(false)

    private fun letsTailscaleInOnlyAfterTheWarning(mobile: Boolean) {
        val model = show(status(), mobile)
        assertEquals(1, texts("A passkey scan opens admin screens. An administrator allowed Tailscale devices; this is off."))
        assertEquals(0, tags("admin-unlock-needs-admin"))

        tap("admin-unlock-tailscale-device")
        assertEquals(1, tags("admin-unlock-confirm"))
        assertEquals(
            1,
            texts(
                "Any device on your own Tailscale account could then open the sign-in, lock and administrator screens of this machine " +
                    "without a passkey. A stolen unlocked phone or a taken-over Tailscale login would be enough. Keep Tailscale device " +
                    "approval and key expiry on.",
            ),
        )
        tap("admin-unlock-confirm-no")
        assertEquals(0, tags("admin-unlock-confirm"))
        assertEquals(emptyList<String>(), puts())

        tap("admin-unlock-tailscale-device")
        tap("admin-unlock-confirm-yes")
        waitFor { puts().size == 1 && reads() == 2 }
        assertEquals("""{"mode":"tailscale-device"}""", puts().single())
        waitFor { model.toasts.any { it.message.title == "Your own Tailscale devices open admin screens without a passkey" } }
    }

    @Test fun `phone - Tailscale devices are let in only after the warning`() = letsTailscaleInOnlyAfterTheWarning(true)

    @Test fun `tablet - Tailscale devices are let in only after the warning`() = letsTailscaleInOnlyAfterTheWarning(false)

    @Test fun `going back to the passkey saves at once and re-reads the status`() {
        val model = show(status(preference = "tailscale-device", effective = "tailscale-device"), mobile = true)
        node("admin-unlock-tailscale-device").assertIsSelected()
        assertEquals(1, texts("Your own Tailscale devices open admin screens without a passkey."))
        tap("admin-unlock-passkey")
        assertEquals(0, tags("admin-unlock-confirm"))
        waitFor { puts().size == 1 && reads() == 2 }
        assertEquals("""{"mode":"passkey"}""", puts().single())
        waitFor { model.toasts.any { it.message.title == "Admin screens need a passkey again" } }
    }

    @Test fun `a save that fails says why and still re-reads the status`() {
        val model = show(status(preference = "tailscale-device", effective = "tailscale-device"), mobile = false, putStatus = 500)
        tap("admin-unlock-passkey")
        waitFor { model.toasts.any { it.message.title == "Could not change it" } }
        assertEquals("The service refused", model.toasts.first { it.message.title == "Could not change it" }.message.description)
        waitFor { reads() == 2 }
    }
}
