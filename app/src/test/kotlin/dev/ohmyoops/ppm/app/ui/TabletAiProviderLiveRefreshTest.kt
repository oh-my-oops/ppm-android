package dev.ohmyoops.ppm.app.ui

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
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
import java.util.concurrent.atomic.AtomicInteger

/**
 * The tablet's Settings → AI Provider keeps the provider tab and the scroll position when the server
 * announces `settings:changed` for `ai` (see [dev.ohmyoops.ppm.app.ui.phone.settings.PhoneAiProviderLiveRefreshTest]:
 * ppm-rs does not name the app that saved, so every save reads as another device's change). The Model and Effort
 * pickers are popups, which Robolectric cannot open (a resource lookup in the popup window throws), so the tablet
 * saves driven here are the pane's switch and its number field: the same `save` and the same announcement.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h420dp-xhdpi")
class TabletAiProviderLiveRefreshTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val puts = AtomicInteger()
    private val reads = AtomicInteger()
    @Volatile private var codexModel = "gpt-6.3"
    @Volatile private var codexEffort = "high"
    @Volatile private var memoryWarn = 15
    private lateinit var model: AppModel

    private fun settingsJson() =
        """{"ok":true,"data":{"default_provider":"claude","memory_warn_free_gb":$memoryWarn,"providers":{
            "claude":{"type":"agent-sdk"},
            "codex":{"type":"codex-cli","model":"$codexModel","effort":"$codexEffort"}}}}"""

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val body = when {
                    path == "/api/settings/ai" && request.method == "PUT" -> {
                        val sent = request.body?.utf8().orEmpty()
                        Regex(""""model":"([^"]+)"""").find(sent)?.let { codexModel = it.groupValues[1] }
                        Regex(""""effort":"([^"]+)"""").find(sent)?.let { codexEffort = it.groupValues[1] }
                        Regex(""""memory_warn_free_gb":(\d+)""").find(sent)?.let { memoryWarn = it.groupValues[1].toInt() }
                        puts.incrementAndGet()
                        settingsJson()
                    }
                    path == "/api/settings/ai" -> {
                        reads.incrementAndGet()
                        settingsJson()
                    }
                    path.endsWith("/codex/models") ->
                        """{"ok":true,"data":[{"value":"gpt-6.3","label":"GPT-6.3"},{"value":"gpt-6.3-astra","label":"GPT-6.3-Astra"}]}"""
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

    private fun shown(text: String) = composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun scrolled(): Float =
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNodes().first().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun scrolledDown(): Float {
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))[0]
            .performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        val at = scrolled()
        assertTrue("the pane scrolled, so keeping the scroll means something", at > 0f)
        return at
    }

    private fun announceAsAnotherDevice() {
        val before = reads.get()
        composeRule.runOnIdle { model.liveSync.bump("ai") }
        composeRule.waitForIdle()
        for (i in 1..50) { if (reads.get() > before) break; Thread.sleep(100) }
        assertTrue("the pane read the settings again", reads.get() > before)
        Thread.sleep(300)
        composeRule.waitForIdle()
    }

    private fun openCodex() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                SettingsBody(model = model, initialCategory = SettingsCategory.Ai)
            }
        }
        composeRule.waitUntil(5_000) { shown("Codex") && shown("New chat provider") }
        composeRule.onNodeWithText("Codex", useUnmergedTree = true).performScrollTo().performClick()
        composeRule.waitUntil(5_000) { shown("Codex accounts & login") && shown("GPT-6.3") }
    }

    private fun assertStillOnCodexAt(scroll: Float, what: String) {
        assertTrue("$what: the Codex tab was left", shown("Codex accounts & login"))
        assertEquals("$what: the scroll position moved", scroll, scrolled(), 0.5f)
    }

    @Test
    fun `a switch saved and the announcement of it leave the Codex tab and the scroll alone`() {
        openCodex()
        composeRule.onNode(hasTestTag("ai-resume-recovery"), useUnmergedTree = true).performScrollTo().performClick()
        composeRule.waitUntil(5_000) { puts.get() == 1 }
        composeRule.waitForIdle()
        val at = scrolledDown()
        announceAsAnotherDevice()
        assertStillOnCodexAt(at, "switch")
    }

    @Test
    fun `a number field saved and the announcement of it leave the Codex tab and the scroll alone`() {
        openCodex()
        val field = composeRule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("ai-memory-warn")))
        field.performScrollTo().performClick()
        field.performTextReplacement("20")
        // Leaving the field saves it.
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("ai-memory-block"))).performClick()
        composeRule.waitUntil(5_000) { puts.get() == 1 }
        composeRule.waitForIdle()
        val at = scrolledDown()
        announceAsAnotherDevice()
        assertStillOnCodexAt(at, "number field")
        assertEquals(20, memoryWarn)
    }
}
