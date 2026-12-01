package dev.ohmyoops.ppm.app.ui.settings

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.SettingsCategory
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneHostedSettingsPage
import dev.ohmyoops.ppm.app.ui.settings.approvals.RememberedApprovalsSection
import dev.ohmyoops.ppm.app.ui.settings.approvals.ruleUseLine
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.RememberedApprovalRule
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/**
 * Settings → Approvals (`remembered-approvals-section.tsx`): the remembered rules by project, the
 * feature's switch, removing a rule; and a server without the route shows an error, never a crash.
 * On a tablet pane and a phone page.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h900dp-xhdpi")
class RememberedApprovalsSectionTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private class Server(var enabled: Boolean = true, val missing: Boolean = false, var hardLimits: Boolean? = false) {
        val requests = mutableListOf<String>()
        val rules = mutableListOf(
            """{"id":"r1","projectName":"web","kind":"bash","pattern":"git status","label":"Run `git status`","createdAt":1763200000000,"createdVia":"chat","lastUsedAt":1763300000000,"useCount":4}""",
            """{"id":"r2","projectName":"api","kind":"edit","pattern":"src/**","label":"Edit files in src/","createdAt":1763200000000,"createdVia":"telegram","lastUsedAt":null,"useCount":0}""",
        )
        val web = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.url.encodedPath
                    requests += request.method + " " + path + (request.body?.utf8()?.let { " $it" } ?: "")
                    if (missing) return MockResponse.Builder().code(404).body("""{"ok":false,"error":"Not found"}""").build()
                    when {
                        request.method == "PUT" && path == "/api/approval-rules/enabled" -> enabled = request.body?.utf8()?.contains("true") == true
                        request.method == "PUT" && path == "/api/approval-rules/hard-limits-in-bypass" -> hardLimits = request.body?.utf8()?.contains("true") == true
                        request.method == "DELETE" -> rules.removeAll { it.contains("\"id\":\"" + path.substringAfterLast('/') + "\"") }
                    }
                    val limits = hardLimits?.let { ",\"hardLimitsInBypass\":$it" } ?: ""
                    val body = """{"enabled":$enabled$limits,"rules":[${rules.joinToString(",")}]}"""
                    return MockResponse.Builder().body("""{"ok":true,"data":$body}""").build()
                }
            }
            start()
        }
    }

    private fun show(mobile: Boolean, server: Server) {
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.web.url("/"), "tok")
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                if (mobile) PhoneHostedSettingsPage("Approvals", "phone-settings-approvals-page", {}) { RememberedApprovalsSection(model) }
                else RememberedApprovalsSection(model)
            }
        }
    }

    private fun listsSwitchesAndRemoves(mobile: Boolean) {
        val server = Server()
        try {
            show(mobile, server)
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("approval-rule-r1").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithText("WEB").assertExists()
            composeRule.onNodeWithText("API").assertExists()
            composeRule.onNodeWithText("Run `git status`").assertExists()
            composeRule.onNodeWithText("Not used yet", substring = true).assertExists()
            composeRule.onNodeWithText("Remembered on Telegram", substring = true).assertExists()
            composeRule.onNodeWithText("On: cards offer it, and the rules below approve requests by themselves.").assertExists()
            composeRule.onNodeWithTag("remembered-approvals-switch").performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("Off: every request asks, and no card offers to remember. The rules below are kept.").fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(server.requests.any { it.startsWith("PUT /api/approval-rules/enabled") && it.contains("false") })
            // The rules stay, struck through, while the feature is off.
            composeRule.onNodeWithText("Run `git status`").assertExists()
            composeRule.onNodeWithContentDescription("Remove “Run `git status`”").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("approval-rule-r1").fetchSemanticsNodes().isEmpty() }
            assertTrue("DELETE /api/approval-rules/r1" in server.requests.map { it.trim() })
            composeRule.onNodeWithContentDescription("Remove “Edit files in src/”").performClick()
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("remembered-approvals-empty").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithText("No rules yet. They appear here when you press “Allow & remember” on a card.").assertExists()
        } finally {
            server.web.close()
        }
    }

    @Test
    fun `the tablet pane lists, switches off and removes rules`() = listsSwitchesAndRemoves(mobile = false)

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test
    fun `the phone page does the same under its header`() {
        listsSwitchesAndRemoves(mobile = true)
        composeRule.onNodeWithTag("phone-settings-approvals-page").assertExists()
    }

    private fun hardLimitsSwitch(mobile: Boolean) {
        val server = Server()
        try {
            show(mobile, server)
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("hard-limits-in-bypass").fetchSemanticsNodes().isNotEmpty() }
            composeRule.onNodeWithText("Always-ask limits also in Bypass").assertExists()
            composeRule.onNodeWithText("Off: Bypass runs every tool with no card. The limits still ask in Smart and Ask.").assertExists()
            composeRule.onNodeWithTag("hard-limits-in-bypass-switch").performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("Applies to a chat from its next start.", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue(server.requests.any { it.startsWith("PUT /api/approval-rules/hard-limits-in-bypass") && it.contains("true") })
            assertEquals(true, server.hardLimits)
        } finally {
            server.web.close()
        }
    }

    @Test
    fun `tablet - the always-ask limits switch turns them on in Bypass`() = hardLimitsSwitch(mobile = false)

    @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    @Test
    fun `phone - the always-ask limits switch turns them on in Bypass`() = hardLimitsSwitch(mobile = true)

    @Test
    fun `a server without hard limits shows no such switch`() {
        val server = Server(hardLimits = null)
        try {
            show(mobile = false, server)
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("approval-rule-r1").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(0, composeRule.onAllNodesWithTag("hard-limits-in-bypass").fetchSemanticsNodes().size)
        } finally {
            server.web.close()
        }
    }

    @Test
    fun `a server without the route shows the error in the pane`() {
        val server = Server(missing = true)
        try {
            show(mobile = false, server)
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("remembered-approvals-error").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(0, composeRule.onAllNodesWithTag("remembered-approvals-empty").fetchSemanticsNodes().size)
        } finally {
            server.web.close()
        }
    }

    @Test
    fun `Approvals sits in the AI group after the Vault`() {
        val all = SettingsCategory.entries
        assertEquals(all.indexOf(SettingsCategory.Vault) + 1, all.indexOf(SettingsCategory.Approvals))
        assertEquals("Kinds of request approved without a card", SettingsCategory.Approvals.subtitle)
    }

    @Test
    fun `the use line counts and dates the last use`() {
        val rule = RememberedApprovalRule("r", "p", "bash", "x", 0, "chat", 1763300000000, 1)
        assertEquals("Used 1 time, last 16 Nov, 13:33", ruleUseLine(rule, ZoneOffset.UTC))
        assertEquals("Used 4 times, last 16 Nov, 13:33", ruleUseLine(rule.copy(useCount = 4), ZoneOffset.UTC))
        assertEquals("Not used yet", ruleUseLine(rule.copy(useCount = 0), ZoneOffset.UTC))
    }
}
