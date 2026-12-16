package dev.ohmyoops.ppm.app.ui.settings

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.openSettingsLink
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneHostedSettingsPage
import dev.ohmyoops.ppm.app.ui.settings.assistant.AssistantSettingsSection
import dev.ohmyoops.ppm.app.ui.settings.assistant.AssistantSettingsTab
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.SettingsDeepLink
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Settings → PPM Assistant → Changes (`assistant-settings-changes-section.tsx`) on a tablet pane and
 * a phone page, and `/?openSettings=assistant:changes` landing on it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h900dp-xhdpi")
class AssistantChangesPaneTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @After
    fun resetTab() {
        AssistantSettingsTab.tab = "general"
    }

    private class Server(val missing: Boolean = false) {
        // Written by MockWebServer's thread while the test reads it.
        val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
        @Volatile var enabled = false
        @Volatile var undone = false
        val web = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.url.encodedPath
                    val body = request.body?.utf8().orEmpty()
                    requests += "${request.method} $path $body".trim()
                    if (missing && path.startsWith("/api/assistant/settings-changes")) {
                        return MockResponse.Builder().code(404).body("""{"ok":false,"error":"Not found"}""").build()
                    }
                    val data = when {
                        path == "/api/assistant/settings" && request.method == "GET" -> """{"settings":{"settings_tools":$enabled,"instructions":"x"}}"""
                        path == "/api/assistant/settings" && request.method == "PUT" -> {
                            enabled = body.contains("\"settings_tools\":true")
                            """{"settings":{"settings_tools":$enabled}}"""
                        }
                        path == "/api/assistant/settings-changes/1/undo" -> {
                            undone = true
                            "{}"
                        }
                        path == "/api/assistant/settings-changes" -> changes()
                        else -> "{}"
                    }
                    return MockResponse.Builder().body("""{"ok":true,"data":$data}""").build()
                }
            }
            start()
        }

        private fun changes(): String {
            val first = """{"id":1,"at":1763700000000,"sessionId":"s","origin":"ppm","approval":"full","kind":"setting","key":"theme",""" +
                """"label":"Theme","beforeText":"Dark","afterText":"Light","note":null,"undoes":null,"undoneAt":${if (undone) "1763800000000" else "null"},""" +
                """"undoneBy":null,"undo":${if (undone) """{"reason":"undone"}""" else "null"}}"""
            val install = """{"id":2,"at":1763600000000,"sessionId":null,"origin":"telegram","approval":"card","kind":"install","key":"install:whisper",""" +
                """"label":"Whisper","beforeText":null,"afterText":"Installed base","note":null,"undoes":null,"undoneAt":null,"undoneBy":null,""" +
                """"undo":{"reason":"not_undoable","detail":"x"}}"""
            return """{"enabled":$enabled,"changes":[$first,$install]}"""
        }
    }

    private fun show(mobile: Boolean, server: Server): AppModel {
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.web.url("/"), "tok")
        AssistantSettingsTab.tab = "changes"
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                if (mobile) PhoneHostedSettingsPage("PPM Assistant", "phone-settings-assistant-page", {}) { AssistantSettingsSection(model) }
                else AssistantSettingsSection(model)
            }
        }
        return model
    }

    private fun listsFiltersAndUndoes(mobile: Boolean) {
        val server = Server()
        try {
            show(mobile, server)
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("setting-change-row-1").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("assistant-settings-tab-changes").assertExists()
            composeRule.onNodeWithText("Dark  →  Light").assertExists()
            composeRule.onNodeWithText("Full · no card").assertExists()
            composeRule.onNodeWithText("Installed base").assertExists()
            composeRule.onNodeWithText("Telegram").assertExists()
            composeRule.onNodeWithText("Kept 90 days").assertExists()
            // An install has no Undo here.
            assertEquals(0, composeRule.onAllNodesWithTag("undo-setting-change-2").fetchSemanticsNodes().size)
            composeRule.onNodeWithTag("changes-filter-installs").performClick()
            assertEquals(0, composeRule.onAllNodesWithTag("setting-change-row-1").fetchSemanticsNodes().size)
            composeRule.onNodeWithTag("changes-filter-undone").performClick()
            composeRule.onNodeWithText("Nothing here.").assertExists()
            composeRule.onNodeWithTag("changes-filter-all").performClick()
            composeRule.onNodeWithTag("undo-setting-change-1").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("setting-change-undo-note-1").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithTag("setting-change-undo-note-1").assertExists()
            assertEquals(0, composeRule.onAllNodesWithTag("undo-setting-change-1").fetchSemanticsNodes().size)
            assertTrue(server.requests.any { it.startsWith("POST /api/assistant/settings-changes/1/undo") })
            // The switch lets the Assistant change settings: a PUT of the whole row with settings_tools.
            composeRule.onNodeWithText(dev.ohmyoops.ppm.app.ui.settings.assistant.SETTINGS_TOOLS_LABEL).assertExists()
        } finally {
            server.web.close()
        }
    }

    @Test
    fun `the tablet pane lists, filters and undoes`() = listsFiltersAndUndoes(mobile = false)

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test
    fun `the phone page lists, filters and undoes`() = listsFiltersAndUndoes(mobile = true)

    @Test
    fun `the switch saves settings_tools`() {
        val server = Server()
        try {
            show(mobile = false, server)
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("settings-tools-line").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNode(
                androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.hasTestTag("settings-tools-line")) and androidx.compose.ui.test.hasClickAction(),
            ).performClick()
            composeRule.waitUntil(5_000) { server.requests.any { it.startsWith("PUT /api/assistant/settings") } }
            val put = server.requests.first { it.startsWith("PUT /api/assistant/settings") }
            assertTrue(put, put.contains("\"settings_tools\":true"))
        } finally {
            server.web.close()
        }
    }

    @Test
    fun `a server without the route shows its error in the pane`() {
        val server = Server(missing = true)
        try {
            show(mobile = false, server)
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("asst-load-error").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(0, composeRule.onAllNodesWithText("Kept 90 days").fetchSemanticsNodes().size)
        } finally {
            server.web.close()
        }
    }

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test
    fun `a settings link opens the pane on its sub-tab, and an unknown one opens nothing`() {
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.openSettingsLink(SettingsDeepLink("nosuch", null))
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(model.requestedSettingsCategory)
        model.openSettingsLink(SettingsDeepLink("assistant", "changes"))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("changes", AssistantSettingsTab.tab)
        assertEquals("assistant", model.requestedSettingsCategory)
        model.openSettingsLink(SettingsDeepLink("ppmbot", null))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("sessions", AssistantSettingsTab.tab)
    }
}
