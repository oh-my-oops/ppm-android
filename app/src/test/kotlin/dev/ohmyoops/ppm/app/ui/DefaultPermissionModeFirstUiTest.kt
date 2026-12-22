package dev.ohmyoops.ppm.app.ui

import android.app.Application
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneAiProviderPage
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Settings → AI Provider puts Default Permission Mode first on every provider tab (a39082849): above
 * the model, and above Claude's own long list of fields, on a tablet and on a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h2400dp-xxhdpi")
class DefaultPermissionModeFirstUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private lateinit var model: AppModel

    private val settings = """{"ok":true,"data":{"default_provider":"claude","providers":{
        "claude":{"type":"agent-sdk","permission_mode":"plan"},"codex":{"type":"codex"},"antigravity":{"type":"antigravity"}}}}"""

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val body = when {
                    path == "/api/settings/ai" -> settings
                    path.endsWith("/models") -> """{"ok":true,"data":[{"value":"m1","label":"Model One","isDefault":true}]}"""
                    path.endsWith("/providers/status") -> """{"ok":true,"data":[]}"""
                    else -> """{"ok":true,"data":{}}"""
                }
                return MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "t")
    }

    @After
    fun stop() = server.close()

    private fun top(node: SemanticsNodeInteraction) = node.fetchSemanticsNode().boundsInRoot.top

    private fun above(first: SemanticsNodeInteraction, then: SemanticsNodeInteraction, what: String) {
        val a = top(first)
        val b = top(then)
        assertTrue("$what: permission mode at $a, the other field at $b", a < b)
    }

    @Test
    fun `tablet - Default Permission Mode comes before the model on Claude, Codex and Antigravity`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { AiSettingsSection(model) }
        }
        for ((tab, name) in listOf("claude" to "Claude", "codex" to "Codex", "antigravity" to "Antigravity")) {
            if (tab != "claude") composeRule.onNodeWithText(name, useUnmergedTree = true).performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("Default Permission Mode", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("Model", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            val permission = composeRule.onNodeWithText("Default Permission Mode", useUnmergedTree = true)
            above(permission, composeRule.onNodeWithText("Model", useUnmergedTree = true), "$tab model")
            above(permission, composeRule.onNodeWithText("Additional Instructions", useUnmergedTree = true), "$tab instructions")
            if (tab == "claude") {
                above(permission, composeRule.onNodeWithText("Base URL", useUnmergedTree = true), "claude base URL")
                above(permission, composeRule.onNodeWithText("Max Turns (up to 1000, 0 = no limit)", useUnmergedTree = true), "claude max turns")
            }
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h2400dp-xxhdpi")
    fun `phone - Default Permission Mode comes before the model and the effort on every provider`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { PhoneAiProviderPage(model = model, onBack = {}) }
        }
        for (tab in listOf("claude", "codex", "antigravity")) {
            if (tab != "claude") {
                composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("phone-ai-provider-tab-$tab").fetchSemanticsNodes().isNotEmpty() }
                composeRule.onNodeWithTag("phone-ai-provider-tab-$tab").performClick()
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("phone-ai-permission-row").fetchSemanticsNodes().isNotEmpty() }
            composeRule.waitForIdle()
            val permission = composeRule.onNodeWithTag("phone-ai-permission-row")
            above(permission, composeRule.onNodeWithTag("phone-ai-model-row"), "$tab model")
            above(permission, composeRule.onNodeWithText("Effort", useUnmergedTree = true), "$tab effort")
        }
        // The saved mode still reads on the row.
        composeRule.onNodeWithTag("phone-ai-provider-tab-claude").performClick()
        // The row shows the default mode until the settings are read, which may still be on their way.
        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Plan", substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
