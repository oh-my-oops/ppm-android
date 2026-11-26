package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.settings.assistant.AssistantSettingsSection
import dev.ohmyoops.ppm.app.ui.settings.assistant.AssistantSettingsTab
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PHONE = "w400dp-h860dp-xxhdpi"
private const val TABLET = "w1280dp-h900dp-xhdpi"

/** Full/Ask: the head's chip and Settings → PPM Assistant → Permissions, on a phone and a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class AssistantFullModeUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() {
        server.stop()
        AssistantSettingsTab.tab = "general"
    }

    private var saved = """{"default_provider":"claude","permission_mode":"ask","auto_readonly_commands":true,"act_on_own":false,"db_write_connections":[]}"""

    private fun routes() {
        for ((k, v) in ScriptedAssistantServer.base()) server.route(k, v)
        server.route("GET /api/assistant/settings") { """{"settings":$saved}""" }
        server.route("PUT /api/assistant/settings") { body ->
            saved = body
            """{"settings":$body}"""
        }
        server.route(
            "GET /api/db/connections",
            """[{"id":1,"type":"postgres","name":"prod","readonly":0,"ai_access":1},{"id":2,"type":"mysql","name":"reports","readonly":1,"ai_access":1},{"id":3,"type":"sqlite","name":"hidden","readonly":0,"ai_access":0}]""",
        )
    }

    private fun node(text: String) = composeRule.onNode(hasText(text), useUnmergedTree = true)

    private fun headChip(mobile: Boolean) {
        routes()
        val (model, store) = server.model()
        val tab = WorkspaceTab("assistant", "assistant", "PPM Assistant", null, buildJsonObject { put("projectName", "__assistant__") })
        composeRule.setContent { PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { AssistantTabBody(model, tab) } }
        composeRule.waitUntil(10_000) { store.view.value.permissionMode == "ask" }
        composeRule.onNodeWithTag("assistant-mode-chip").assertIsDisplayed().assertHeightIsEqualTo(if (mobile) 26.dp else 28.dp)
        node("Ask").assertIsDisplayed()

        // Going to Full asks first.
        composeRule.onNodeWithTag("assistant-mode-chip").performClick()
        node(FULL_MODE_CONFIRM_TITLE).assertIsDisplayed()
        composeRule.onNodeWithTag("asst-confirm").performClick()
        composeRule.waitUntil(5_000) { store.view.value.permissionMode == "full" }
        assertTrue(server.bodyOf("PUT /api/assistant/settings")!!.contains("\"permission_mode\":\"full\""))
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText("Full"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

        // Back to Ask is one press.
        composeRule.onNodeWithTag("assistant-mode-chip").performClick()
        composeRule.waitUntil(5_000) { store.view.value.permissionMode == "ask" }

        // Another device switching it: the chip follows.
        store.handleEvent("assistant:permission-mode", dev.ohmyoops.ppm.protocol.WireJson.parse("""{"mode":"full"}"""))
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText("Full"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `the head's chip switches Full and Ask on a tablet`() = headChip(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `the head's chip switches Full and Ask on a phone`() = headChip(mobile = true)

    private fun permissions(mobile: Boolean) {
        routes()
        val (model, store) = server.model()
        AssistantSettingsTab.tab = "general"
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { AssistantSettingsSection(model) }
            }
        }
        composeRule.waitUntil(10_000) { composeRule.onAllNodes(hasTestTag("assistant-mode")).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("assistant-mode").performScrollTo()
        node(dev.ohmyoops.ppm.app.ui.settings.assistant.MODE_HINTS.getValue("ask")).assertIsDisplayed()
        composeRule.onNodeWithTag("asst-mode-full").performClick()
        node(FULL_MODE_CONFIRM_TITLE).assertIsDisplayed()
        composeRule.onNodeWithTag("asst-confirm").performClick()
        try {
            composeRule.waitUntil(5_000) { store.view.value.permissionMode == "full" }
        } catch (e: Throwable) {
            throw AssertionError("asked: " + server.asked.joinToString("; ") + " mode=" + store.view.value.permissionMode, e)
        }

        // Full: the database list shows, acting on its own is included and cannot be switched.
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag("db-write-1")).fetchSemanticsNodes().isNotEmpty() }
        node("Included in Full mode.").performScrollTo().assertIsDisplayed()
        assertTrue(composeRule.onAllNodes(hasTestTag("db-write-3")).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("db-write-2").assertIsNotEnabled()
        composeRule.onNodeWithTag("db-write-1").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { server.bodyOf("PUT /api/assistant/settings")?.contains("\"db_write_connections\":[1]") == true }

        // Back to Ask needs no confirmation and hides the list.
        composeRule.onNodeWithTag("asst-mode-ask").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { store.view.value.permissionMode == "ask" }
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag("assistant-db-write")).fetchSemanticsNodes().isEmpty() }
        assertEquals("ask", store.view.value.permissionMode)
    }

    @Test
    fun `Permissions chooses Full or Ask and the connections Full may write on a tablet`() = permissions(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `Permissions chooses Full or Ask and the connections Full may write on a phone`() = permissions(mobile = true)
}
