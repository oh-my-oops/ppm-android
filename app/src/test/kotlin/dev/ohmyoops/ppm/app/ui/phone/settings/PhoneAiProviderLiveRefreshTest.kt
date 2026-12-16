package dev.ohmyoops.ppm.app.ui.phone.settings

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTextReplacement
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Settings → AI Provider keeps the provider tab and the scroll position when the server announces
 * `settings:changed` for `ai`. ppm-rs announces a save without naming the app that made it, so the
 * app cannot tell its own echo from another device's change: the page used to be built again and
 * showed Claude at the top after every Model, Effort or leftover-minutes change on the Codex tab.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h420dp-xxhdpi")
class PhoneAiProviderLiveRefreshTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val puts = AtomicInteger()
    private val reads = AtomicInteger()
    @Volatile private var codexModel = "gpt-6.3"
    @Volatile private var codexEffort = "high"
    @Volatile private var leftover = 60
    /** While set, the server holds the answer to `GET /api/settings/ai` until it is counted down: a first read that lands late. */
    @Volatile private var settingsReadGate: CountDownLatch? = null
    private lateinit var model: AppModel

    private fun settingsJson() =
        """{"ok":true,"data":{"default_provider":"claude","leftover_processes_idle_minutes":$leftover,"providers":{
            "claude":{"type":"agent-sdk"},
            "codex":{"type":"codex-cli","model":"$codexModel","effort":"$codexEffort"},
            "antigravity":{"type":"antigravity"}}}}"""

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
                        Regex(""""leftover_processes_idle_minutes":(\d+)""").find(sent)?.let { leftover = it.groupValues[1].toInt() }
                        puts.incrementAndGet()
                        settingsJson()
                    }
                    path == "/api/settings/ai" -> {
                        reads.incrementAndGet()
                        settingsReadGate?.await(30, TimeUnit.SECONDS)
                        settingsJson()
                    }
                    // Real answers: a page built on `{}` drops these two blocks once their reads fail, and a test that
                    // had already measured the scroll then saw the page get shorter under it.
                    path == "/api/settings/next-message-suggestions" -> """{"ok":true,"data":{"settings":{"enabled":false},"spentTodayUsd":0}}"""
                    path == "/api/settings/next-step" -> """{"ok":true,"data":{"tool":false,"fallback":false,"daily_budget_usd":0.5,"spentTodayUsd":0}}"""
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
    fun stop() {
        settingsReadGate?.countDown()
        server.close()
    }

    private fun shown(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun scrolled(): Float =
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNodes().first().config[SemanticsProperties.VerticalScrollAxisRange].value()

    /** Scrolls the page to where it ends, as a finger would, and says how far it is: a scroll that stayed at the top proves nothing. */
    private fun scrolledDown(): Float {
        composeRule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))[0]
            .performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        val at = scrolled()
        assertTrue("the page scrolled, so keeping the scroll means something", at > 0f)
        return at
    }

    private fun onCodexTab() =
        composeRule.onAllNodesWithText("Default model for new Codex chats.", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** What ppm-rs sends after every save of `ai`: `settings:changed`, with no `clientId`, so the app reads it as someone else's. */
    private fun announceAsAnotherDevice() {
        val before = reads.get()
        composeRule.runOnIdle { model.liveSync.bump("ai") }
        composeRule.waitForIdle()
        for (i in 1..50) { if (reads.get() > before) break; Thread.sleep(100) }
        assertTrue("the page read the settings again", reads.get() > before)
        // Let the page take what it read (or be built again) before it is looked at.
        Thread.sleep(300)
        composeRule.waitForIdle()
    }

    private fun openCodex() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneSettingsScreen(model = model, initialRoute = PhoneSettingsRoute.FullPage(PhoneSettingsSection.AiProvider))
            }
        }
        composeRule.waitUntil(5_000) { shown("phone-ai-provider-tab-codex") }
        composeRule.onNodeWithTag("phone-ai-provider-tab-codex").performClick()
        // Everything below the fold has answered too, so the page is as long as it will be before it is scrolled.
        composeRule.waitUntil(5_000) {
            onCodexTab() && shown("phone-ai-leftover-idle") && shown("settings-next-message-suggestions") && shown("settings-next-step")
        }
    }

    private fun assertStillOnCodexAt(scroll: Float, what: String) {
        assertTrue("$what: the Codex tab was left", onCodexTab())
        assertEquals("$what: the scroll position moved", scroll, scrolled(), 0.5f)
    }

    @Test
    fun `a Model change and the announcement of it leave the Codex tab and the scroll alone`() {
        openCodex()
        composeRule.onNodeWithTag("phone-ai-model-row").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { shown("phone-ai-model-option-gpt-6.3-astra") }
        composeRule.onNodeWithTag("phone-ai-model-option-gpt-6.3-astra", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) { puts.get() == 1 }
        composeRule.waitForIdle()
        val at = scrolledDown()
        announceAsAnotherDevice()
        assertStillOnCodexAt(at, "model")
        assertEquals("gpt-6.3-astra", codexModel)
    }

    @Test
    fun `an Effort change and the announcement of it leave the Codex tab and the scroll alone`() {
        openCodex()
        composeRule.onNodeWithTag("phone-ai-effort-low").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { puts.get() == 1 }
        composeRule.waitForIdle()
        val at = scrolledDown()
        announceAsAnotherDevice()
        assertStillOnCodexAt(at, "effort")
        assertEquals("low", codexEffort)
    }

    @Test
    fun `a leftover-minutes change and the announcement of it leave the Codex tab and the scroll alone`() {
        openCodex()
        composeRule.onNodeWithTag("phone-ai-leftover-idle").performScrollTo().performTextReplacement("45")
        composeRule.onNodeWithTag("phone-ai-leftover-idle").performImeAction()
        composeRule.waitUntil(5_000) { puts.get() == 1 }
        composeRule.waitForIdle()
        val at = scrolledDown()
        announceAsAnotherDevice()
        assertStillOnCodexAt(at, "leftover minutes")
        assertEquals(45, leftover)
    }

    @Test
    fun `a change made elsewhere is read into the open tab without leaving it`() {
        openCodex()
        val at = scrolledDown()
        leftover = 120
        announceAsAnotherDevice()
        assertStillOnCodexAt(at, "another device")
        composeRule.waitUntil(5_000) {
            composeRule.onNodeWithTag("phone-ai-leftover-idle").fetchSemanticsNode()
                .config.getOrElseNullable(SemanticsProperties.EditableText) { null }?.text == "120"
        }
    }

    @Test
    fun `a provider tab tapped before the first read lands is not taken back by the saved default`() {
        val gate = CountDownLatch(1)
        settingsReadGate = gate
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneSettingsScreen(model = model, initialRoute = PhoneSettingsRoute.FullPage(PhoneSettingsSection.AiProvider))
            }
        }
        composeRule.waitUntil(5_000) { shown("phone-ai-provider-tab-codex") }
        composeRule.onNodeWithTag("phone-ai-provider-tab-codex").performClick()
        composeRule.waitForIdle()
        // Only now does the read answer, naming Claude the default: always after the tap.
        gate.countDown()
        // The page shows the settings once it has taken the read, and the Codex subtitle once Codex's models are in.
        composeRule.waitUntil(10_000) { shown("phone-ai-leftover-idle") }
        try {
            composeRule.waitUntil(5_000) { onCodexTab() }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            throw AssertionError("the Codex tab was taken back by the saved default", e)
        }
    }
}
