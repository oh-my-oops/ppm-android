package dev.ohmyoops.ppm.app.ui.phone.settings

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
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
 * Settings → Tools keeps its scroll position and reads updated values in place when the server
 * announces `settings:changed` for `ai` (ppm/134, same root cause as ppm/132): the phone Tools
 * page sits under `key(phoneSettingsRemountKey(...))` keyed on `ai`, so every save used to rebuild
 * the page and jump the scroll back to the top.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h420dp-xxhdpi")
class PhoneToolsLiveRefreshTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val puts = AtomicInteger()
    private val reads = AtomicInteger()
    @Volatile private var scheduleCreate = false
    @Volatile private var hideBuiltinCron = true
    @Volatile private var maxDepth = 3
    @Volatile private var maxRunningSpawned = 5
    private lateinit var model: AppModel

    private fun settingsJson() =
        """{"ok":true,"data":{"default_provider":"claude","providers":{"claude":{"type":"agent-sdk"}},
            "ppm_tools":{"session_schedule_create":$scheduleCreate},
            "hide_builtin_cron":$hideBuiltinCron,
            "session_collab":{"askBeforeCreate":true,"maxDepth":$maxDepth,"maxAutoMessagesPerPair":20,"maxRunningSpawned":$maxRunningSpawned,"waitTimeoutMinutes":10}}}"""

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val body = when {
                    path == "/api/settings/ai" && request.method == "PUT" -> {
                        val sent = request.body?.utf8().orEmpty()
                        Regex(""""session_schedule_create":(true|false)""").find(sent)?.let {
                            scheduleCreate = it.groupValues[1].toBoolean()
                        }
                        Regex(""""hide_builtin_cron":(true|false)""").find(sent)?.let {
                            hideBuiltinCron = it.groupValues[1].toBoolean()
                        }
                        Regex(""""maxDepth":(\d+)""").find(sent)?.let {
                            maxDepth = it.groupValues[1].toInt()
                        }
                        Regex(""""maxRunningSpawned":(\d+)""").find(sent)?.let {
                            maxRunningSpawned = it.groupValues[1].toInt()
                        }
                        puts.incrementAndGet()
                        settingsJson()
                    }
                    path == "/api/settings/ai" -> {
                        reads.incrementAndGet()
                        settingsJson()
                    }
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

    private fun toolsScrollMatcher(): SemanticsMatcher =
        SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and
            hasAnyAncestor(hasTestTag("phone-settings-tools-page"))

    private fun scrolled(): Float =
        composeRule.onAllNodes(toolsScrollMatcher())
            .fetchSemanticsNodes().first().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun shownText(text: String) =
        composeRule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun fieldText(tag: String): String? =
        composeRule.onNodeWithTag(tag).fetchSemanticsNode()
            .config.getOrElseNullable(SemanticsProperties.EditableText) { null }?.text

    private fun openTools() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneSettingsScreen(model = model, initialRoute = PhoneSettingsRoute.FullPage(PhoneSettingsSection.Tools))
            }
        }
        composeRule.waitUntil(5_000) { reads.get() >= 1 && !shownText("Loading tools") }
        composeRule.waitForIdle()
    }

    /** Announces `settings:changed` for `ai` as another device (or ppm-rs echoing this device's save). */
    private fun announceAsAnotherDevice() {
        val before = reads.get()
        composeRule.runOnIdle { model.liveSync.bump("ai") }
        composeRule.waitForIdle()
        for (i in 1..50) { if (reads.get() > before) break; Thread.sleep(100) }
        assertTrue("the page read the settings again", reads.get() > before)
        Thread.sleep(300)
        composeRule.waitForIdle()
    }

    @Test
    fun `a tool toggle save and the announcement of it keep the scroll and show the new value`() {
        openTools()
        composeRule.onNodeWithTag("ppm-tool-toggle-session_schedule_create").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { puts.get() == 1 }
        composeRule.waitUntil(5_000) { shownText("Claude chats start without CronCreate") }
        composeRule.waitForIdle()
        val at = scrolled()
        assertTrue("the page scrolled down before the announcement", at > 0f)

        announceAsAnotherDevice()

        assertTrue("scroll jumped back to the top after save announcement", scrolled() > 0f)
        assertEquals("scroll position moved after save announcement", at, scrolled(), 0.5f)
        assertTrue("the updated tool state stayed visible", shownText("Claude chats start without CronCreate"))
        assertTrue(scheduleCreate)
    }

    @Test
    fun `a session collaboration number save and the announcement of it keep the scroll and show the new value`() {
        openTools()
        composeRule.onNodeWithTag("session-collab-maxDepth").performScrollTo().performTextReplacement("5")
        composeRule.onNodeWithTag("session-collab-maxDepth").performImeAction()
        composeRule.waitUntil(5_000) { puts.get() == 1 }
        composeRule.waitForIdle()
        val at = scrolled()
        assertTrue("the page scrolled down before the announcement", at > 0f)

        announceAsAnotherDevice()

        assertTrue("scroll jumped back to the top after save announcement", scrolled() > 0f)
        assertEquals("scroll position moved after save announcement", at, scrolled(), 0.5f)
        assertEquals("5", fieldText("session-collab-maxDepth"))
        assertEquals(5, maxDepth)
    }

    @Test
    fun `a change made elsewhere is read into the open Tools page without losing the scroll`() {
        openTools()
        composeRule.onAllNodes(toolsScrollMatcher())[0].performTouchInput { swipeUp() }
        composeRule.onNodeWithTag("session-collab-maxDepth").performScrollTo()
        composeRule.waitForIdle()
        val at = scrolled()
        assertTrue("the page scrolled down before the remote change", at > 0f)

        maxDepth = 4
        scheduleCreate = true
        hideBuiltinCron = false
        announceAsAnotherDevice()

        assertTrue("scroll jumped back to the top after remote change", scrolled() > 0f)
        assertEquals("scroll position moved after remote change", at, scrolled(), 0.5f)
        composeRule.waitUntil(5_000) { fieldText("session-collab-maxDepth") == "4" }
        composeRule.waitUntil(5_000) { shownText("Claude chats start without CronCreate") }
        // Clicking the cron switch sends `!hideBuiltinCron`: `true` proves the remote `false` was read.
        composeRule.onNodeWithTag("ppm-hide-builtin-cron").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { puts.get() == 1 }
        assertTrue("remote hide_builtin_cron=false was read before toggling", hideBuiltinCron)
    }
}
