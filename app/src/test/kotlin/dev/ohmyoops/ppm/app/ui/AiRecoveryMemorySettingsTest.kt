package dev.ohmyoops.ppm.app.ui

import android.app.Application
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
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

/** "Recover lost Claude chats" and the memory guard's numbers in Settings → AI Provider, phone and tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h2400dp-xxhdpi")
class AiRecoveryMemorySettingsTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val puts = mutableListOf<String>()
    @Volatile private var extra = ""
    private lateinit var model: AppModel

    private fun settingsJson() =
        """{"ok":true,"data":{"default_provider":"claude","providers":{"claude":{"type":"agent-sdk"}}$extra}}"""

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val body = when {
                    path == "/api/settings/ai" && request.method == "PUT" -> {
                        synchronized(puts) { puts += request.body?.utf8().orEmpty() }
                        settingsJson()
                    }
                    path == "/api/settings/ai" -> settingsJson()
                    path.endsWith("/models") || path.endsWith("/providers/status") -> """{"ok":true,"data":[]}"""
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

    private fun shown(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun sent() = synchronized(puts) { puts.toList() }
    private fun text(tag: String) = composeRule.onNodeWithTag(tag).fetchSemanticsNode().config.getOrElseNullable(SemanticsProperties.EditableText) { null }?.text
    private fun tabletField(tag: String) = composeRule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(tag)))

    @Test
    fun `phone - recovery switches off and on, memory numbers save rounded`() {
        extra = ""","memory_warn_free_gb":7.5"""
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { PhoneAiProviderPage(model = model, onBack = {}) }
        }
        composeRule.waitUntil(5_000) { shown("phone-ai-resume-recovery") }
        composeRule.onNodeWithText("Recover lost Claude chats").assertExists()
        assertEquals("7.5", text("phone-ai-memory-warn"))
        assertEquals("unset reads as the default", "10", text("phone-ai-memory-block"))
        assertEquals("10", text("phone-ai-idle-cli-release"))

        composeRule.onNodeWithTag("phone-ai-resume-recovery").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { sent().size == 1 }
        assertEquals("""{"resume_recovery":false}""", sent()[0])

        composeRule.onNodeWithTag("phone-ai-memory-block").performScrollTo().performTextReplacement("12.3")
        composeRule.onNodeWithTag("phone-ai-memory-block").performImeAction()
        composeRule.waitUntil(5_000) { sent().size == 2 }
        assertEquals("""{"memory_block_free_gb":12.5}""", sent()[1])

        composeRule.onNodeWithTag("phone-ai-idle-cli-release").performScrollTo().performTextReplacement("99999")
        composeRule.onNodeWithTag("phone-ai-idle-cli-release").performImeAction()
        composeRule.waitUntil(5_000) { sent().size == 3 }
        assertEquals("""{"idle_cli_release_minutes":10080}""", sent()[2])
    }

    @Test
    fun `phone - the heavy jobs switch hides the job limit, which saves whole and in range`() {
        extra = ""","heavy_jobs_max":3"""
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { PhoneAiProviderPage(model = model, onBack = {}) }
        }
        composeRule.waitUntil(5_000) { shown("phone-ai-heavy-gate") }
        assertEquals("an older server's limit", "3", text("phone-ai-heavy-jobs-max"))
        composeRule.onNodeWithTag("phone-ai-heavy-jobs-max").performScrollTo().performTextReplacement("99")
        composeRule.onNodeWithTag("phone-ai-heavy-jobs-max").performImeAction()
        composeRule.waitUntil(5_000) { sent().size == 1 }
        assertEquals("""{"heavy_max_parallel":8}""", sent()[0])

        // The answer to the save replaces the page's settings, so the server has to say "off" too.
        extra = ""","heavy_jobs_max":8,"heavy_gate_enabled":false"""
        composeRule.onNodeWithTag("phone-ai-heavy-gate").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { sent().size == 2 }
        assertEquals("""{"heavy_gate_enabled":false}""", sent()[1])
        composeRule.waitUntil(5_000) { !shown("phone-ai-heavy-jobs-max") }

        assertEquals("the default cap", "16", text("phone-ai-chat-memory-max"))
        composeRule.onNodeWithTag("phone-ai-chat-memory-max").performScrollTo().performTextReplacement("2000")
        composeRule.onNodeWithTag("phone-ai-chat-memory-max").performImeAction()
        composeRule.waitUntil(5_000) { sent().size == 3 }
        assertEquals("""{"chat_memory_max_gb":1024}""", sent()[2])

        // The two quiet-chat wakes: web's defaults, and its 0..1440 whole minutes.
        assertEquals("10", text("phone-ai-stall-wake"))
        assertEquals("15", text("phone-ai-wait-chain-wake"))
        composeRule.onNodeWithTag("phone-ai-stall-wake").performScrollTo().performTextReplacement("5000")
        composeRule.onNodeWithTag("phone-ai-stall-wake").performImeAction()
        composeRule.waitUntil(5_000) { sent().size == 4 }
        assertEquals("""{"stall_wake_minutes":1440}""", sent()[3])
        composeRule.onNodeWithTag("phone-ai-wait-chain-wake").performScrollTo().performTextReplacement("0")
        composeRule.onNodeWithTag("phone-ai-wait-chain-wake").performImeAction()
        composeRule.waitUntil(5_000) { sent().size == 5 }
        assertEquals("""{"wait_chain_wake_minutes":0}""", sent()[4])
    }

    @Test
    fun `tablet - the heavy jobs switch off shows no job limit, and turns back on`() {
        extra = ""","heavy_gate_enabled":false"""
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { AiSettingsSection(model) }
        }
        composeRule.waitUntil(5_000) { shown("ai-heavy-gate") }
        composeRule.onNodeWithText("Queue heavy jobs (tests, builds)").assertExists()
        assertTrue(!shown("ai-heavy-jobs-max"))
        composeRule.onNodeWithTag("ai-heavy-gate", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) { sent().size == 1 }
        assertEquals("""{"heavy_gate_enabled":true}""", sent()[0])
    }

    @Test
    fun `tablet - the switch and the three numbers sit in the AI Provider pane`() {
        extra = ""","resume_recovery":false"""
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { AiSettingsSection(model) }
        }
        composeRule.waitUntil(5_000) { shown("ai-resume-recovery") }
        composeRule.onNodeWithText("Hold heavy commands under (GB, 0 = off)").assertExists()
        composeRule.onNodeWithText("Release a quiet chat's subprocess after (minutes, 0 = never)").assertExists()

        composeRule.onNodeWithTag("ai-resume-recovery", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) { sent().size == 1 }
        assertEquals("switched off, a tap turns it on", """{"resume_recovery":true}""", sent()[0])

        tabletField("ai-memory-warn").performClick()
        tabletField("ai-memory-warn").performTextReplacement("20")
        // Leaving the field saves it.
        tabletField("ai-memory-block").performClick()
        composeRule.waitUntil(5_000) { sent().size == 2 }
        assertEquals("""{"memory_warn_free_gb":20.0}""", sent()[1])
        assertTrue(sent().none { it.contains("memory_block_free_gb") })
    }

    @Test
    fun `tablet - an unset 1M context window reads as on, so a tap turns it off`() {
        extra = ""
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                androidx.compose.foundation.layout.Column(
                    androidx.compose.ui.Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState()),
                ) { AiSettingsSection(model) }
            }
        }
        composeRule.waitUntil(5_000) { shown("ai-resume-recovery") }
        composeRule.onNodeWithText("1M Context Window").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { sent().size == 1 }
        assertTrue("sent ${sent()[0]}", sent()[0].contains(""""context_1m":false"""))
        composeRule.onNodeWithText("On by default: Opus and Sonnet chats get a 1M-token window; off holds them to 200K. Needs an account with 1M access.").assertExists()
    }
}
