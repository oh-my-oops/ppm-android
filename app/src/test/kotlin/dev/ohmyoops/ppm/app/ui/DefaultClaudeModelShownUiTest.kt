package dev.ohmyoops.ppm.app.ui

import android.app.Application
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Settings → AI Provider with no model saved shows the model such a chat runs on, not the first row
 * of the list, which the server orders by family (ppm/248).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h2400dp-xxhdpi")
class DefaultClaudeModelShownUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private lateinit var model: AppModel

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val body = when {
                    path == "/api/settings/ai" ->
                        """{"ok":true,"data":{"default_provider":"claude","providers":{"claude":{"type":"agent-sdk"}}}}"""
                    path.endsWith("/models") ->
                        """{"ok":true,"data":[{"value":"claude-fable-5-2","label":"Claude Fable 5.2"},
                            {"value":"claude-opus-5-5","label":"Claude Opus 5.5"}]}"""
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

    private fun count(text: String) =
        composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun showsOnlyTheDefault() {
        composeRule.waitUntil(5_000) { count("Opus 5.5") > 0 || count("Fable 5.2") > 0 }
        composeRule.waitForIdle()
        assertEquals("the list's first row is not shown", 0, count("Fable 5.2"))
        assertTrue("the model such a chat runs on is", count("Opus 5.5") > 0)
    }

    @Test
    fun `tablet - no saved model shows the server's default`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { AiSettingsSection(model) }
        }
        showsOnlyTheDefault()
    }

    @Test
    @Config(qualifiers = "w400dp-h2400dp-xxhdpi")
    fun `phone - no saved model shows the server's default`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { PhoneAiProviderPage(model = model, onBack = {}) }
        }
        showsOnlyTheDefault()
    }
}
