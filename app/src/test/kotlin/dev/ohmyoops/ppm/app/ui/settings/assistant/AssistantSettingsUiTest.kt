package dev.ohmyoops.ppm.app.ui.settings.assistant

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ProjectInfo
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import dev.ohmyoops.ppm.state.assistant.MANAGER_DELEGATE_RULE_PROSE
import dev.ohmyoops.ppm.state.assistant.withManagerDelegateRule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/** Settings → PPM Assistant, on a tablet and on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
class AssistantSettingsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private val bodies = CopyOnWriteArrayList<Pair<String, String>>()
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val settings = """{"settings":{"default_provider":null,"providers":{},"instructions":"Be brief.",
        "persona":{"name":"","address_forms":[],"soul":""},
        "mcp_servers":[{"id":"s1","name":"github","enabled":true,"transport":"stdio","command":"npx","args":["-y","gh"],"env":{"TOKEN":""}}],
        "digest":{"enabled":true,"time":"08:00"},"quiet_hours":{"enabled":false,"start":"22:00","end":"07:00"},"timezone":"Asia/Ho_Chi_Minh",
        "manager_default_mode":"default","manager_template":"","restart_news":true,"auto_readonly_commands":true,"act_on_own":false},
        "providers":[{"id":"claude","name":"Claude"}],"limits":{"instructionsMaxChars":8000,"maxServers":20},"managerTemplateBuiltIn":"# Rules"}"""

    private val withRule = JsonPrimitive(withManagerDelegateRule("Keep it tidy")).toString()

    private val routes = mutableMapOf(
        "GET /api/assistant/settings" to settings,
        "PUT /api/assistant/settings" to settings,
        "GET /api/assistant/telegram/legacy-memories" to """{"memories":[{"id":7,"project":"_global","category":"fact","content":"Likes short answers","createdAt":1}]}""",
        "GET /api/settings/ai/providers/claude/models" to """[{"value":"opus","label":"Opus"}]""",
        "GET /api/assistant/notes" to """{"notes":[{"id":3,"text":"Ship on Friday","source":"assistant","unverified":true,"createdAt":1,"updatedAt":1762214400000}],"used":14,"cap":4000,"noteMax":300}""",
        "POST /api/assistant/notes" to """{"note":{}}""",
        "PATCH /api/assistant/notes/3" to """{"note":{}}""",
        "GET /api/assistant/managers/web/rules" to """{"rules":{"approved":"Keep it tidy","accepted":"Keep it tidy","proposed":"Keep it tidy\nPush to main","pendingHash":"h9","approvedAt":1,"addedSince":["Use bun"],"addedSinceUnder":["Allowed without asking"],"proposedDiff":{"added":["Push to main"],"removed":[]}}}""",
        // The rules once the default delegate rule was added to "Keep it tidy".
        "PUT /api/assistant/managers/web/rules" to """{"rules":{"approved":$withRule,"accepted":$withRule,"proposed":null,"pendingHash":null,"approvedAt":3,"addedSince":[],"proposedDiff":null}}""",
        "POST /api/assistant/managers/web/rules/decision" to """{"rules":{"approved":"Keep it tidy","accepted":"Keep it tidy","proposed":null,"pendingHash":null,"approvedAt":2,"addedSince":[],"proposedDiff":null}}""",
        "GET /api/assistant/managers" to """{"managers":[{"projectName":"web","projectPath":"/w","sessionId":"m1","providerId":"claude","title":"QL web","phase":"idle","permissionMode":"default","waiting":0,"rulesPending":true,"digest":true,"telegramDetail":"full","toolsPending":true,"approves":true}]}""",
        "PATCH /api/assistant/managers/web" to "{}",
        "GET /api/assistant/managers/web/spec-actions" to """{"approves":true,"actions":[
            {"id":5,"specSlug":"login","action":"approve","phase":"design","summary":"Approved design.md","reason":"Matches the agreed scope","at":1764300000000,"undoneAt":null},
            {"id":4,"specSlug":"login","action":"run_task","phase":null,"summary":"Ran task 2","reason":"Next in the wave","at":1764290000000,"undoneAt":null}]}""",
        "POST /api/assistant/managers/web/spec-actions/5/undo" to """{"message":"design.md waits for your review again."}""",
        "GET /api/assistant/main-session" to """{"main":{"sessionId":"a1","providerId":"claude"}}""",
        "PUT /api/assistant/main-session" to "{}",
        "GET /api/assistant/telegram" to """{"enabled":true,"running":true,"quietWhileInPpm":true,"chats":[{"chatId":"42","name":"My phone","sessionId":"a1","sessionTitle":null}]}""",
        "POST /api/assistant/telegram/bind" to "{}",
        "GET /api/project/__assistant__/chat/sessions" to """{"sessions":[{"id":"a1","providerId":"claude","title":"Morning","createdAt":"2025-11-04T00:00:00Z"},{"id":"a2","providerId":"claude","title":"Side quest","createdAt":"2025-11-05T00:00:00Z"}],"hasMore":false}""",
        "GET /api/settings/clawbot/telegram" to """{"configured":true,"enabled":true,"running":true,"botUsername":"ppm_helper_bot","sharedWithNotifications":false,"chats":[{"chatId":"42","name":"My phone"}],"connect":{"active":false,"expiresAt":null,"error":null}}""",
        "GET /api/settings/clawbot" to """{"enabled":true,"show_tool_calls":true,"debounce_ms":2000,"quiet_while_in_ppm":true}""",
        "PUT /api/settings/clawbot" to """{"enabled":true,"show_tool_calls":true,"debounce_ms":5000,"quiet_while_in_ppm":true}""",
        "GET /api/assistant/cards" to """{"cards":[]}""",
        "GET /api/assistant/cards/open" to """{"cards":[]}""",
        "GET /api/assistant/waiting" to """{"total":0,"byProject":{}}""",
    )

    private fun start(mobile: Boolean, tab: String): AppModel {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val line = request.method + " " + request.target
                asked += line
                request.body?.utf8()?.takeIf { it.isNotEmpty() }?.let { bodies += line to it }
                val key = line.substringBefore('?').takeIf { it in routes }
                return key?.let { MockResponse.Builder().addHeader("Connection", "close").body("""{"ok":true,"data":${routes[it]}}""").build() }
                    ?: MockResponse.Builder().code(404).addHeader("Connection", "close").build()
            }
        }
        server.start()
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        val api = ApiClient(server.url("/"), java.util.UUID.randomUUID().toString())
        model.api = api
        model.projects = listOf(ProjectInfo("web", "/w"), ProjectInfo("api", "/a"))
        val store = AssistantStore(api, storeScope)
        store.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (store.view.value.let { it.managers == null || it.telegram == null || !it.mainLoaded } && System.currentTimeMillis() < deadline) Thread.sleep(10)
        model.assistant.use(store, emptyList())
        AssistantSettingsTab.tab = tab
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { AssistantSettingsSection(model) }
            }
        }
        return model
    }

    @After
    fun stop() {
        storeScope.cancel()
        server.close()
        AssistantSettingsTab.tab = "general"
        AssistantSettingsTab.rulesProject = null
    }

    private fun waitAsked(line: String) = composeRule.waitUntil(5_000) { asked.any { it.startsWith(line) } }

    private fun waitText(text: String) = composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun waitTag(tag: String) = composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }

    private fun body(line: String) = Json.parseToJsonElement(bodies.last { it.first.startsWith(line) }.second).jsonObject

    private fun node(text: String): SemanticsNodeInteraction = composeRule.onNode(hasText(text), useUnmergedTree = true)

    @Test
    fun `General saves its own fields only, copies an old memory in on request, and checks an MCP server (tablet)`() {
        start(mobile = false, tab = "general")
        waitTag("asst-instructions")
        composeRule.onNodeWithTag("asst-general-save").assertIsNotEnabled()
        // The old memories arrive by their own request, after the form: wait for them, not only the form.
        waitText("Remembered by PPMBot (1)")
        node("Remembered by PPMBot (1)").performScrollTo().performClick()
        composeRule.onNodeWithTag("asst-memory-copy-7", useUnmergedTree = true).performScrollTo().performClick()
        node("Unsaved changes").assertExists()
        composeRule.onNodeWithTag("asst-add-mcp").performScrollTo().performClick()
        composeRule.onNodeWithTag("asst-mcp-name").performTextReplacement("GitHub")
        composeRule.onNodeWithTag("asst-mcp-command").performTextReplacement("npx")
        composeRule.onNodeWithTag("asst-mcp-done").performClick()
        composeRule.onNodeWithTag("asst-mcp-error", useUnmergedTree = true).assertExists()
        node("Another server is already named \"GitHub\"").assertExists()
        composeRule.onNodeWithTag("asst-mcp-name").performTextReplacement("docs")
        composeRule.onNodeWithTag("asst-mcp-transport-http").performClick()
        composeRule.onNodeWithTag("asst-mcp-url").performTextReplacement("https://mcp.example.com/mcp")
        composeRule.onNodeWithTag("asst-mcp-add-pair").performClick()
        composeRule.onNodeWithTag("asst-mcp-key-0").performTextReplacement("Authorization")
        composeRule.onNodeWithTag("asst-mcp-done").performClick()
        node("Authorization needs a value").assertExists()
        composeRule.onNodeWithTag("asst-mcp-value-0").performTextReplacement("hdr-value-9d2f")
        composeRule.onNodeWithTag("asst-mcp-done").performClick()
        waitTag("asst-mcp-docs")
        composeRule.onNodeWithTag("asst-general-save").performScrollTo().performClick()
        waitAsked("PUT /api/assistant/settings")
        val sent = body("PUT /api/assistant/settings")
        assertEquals("\"Be brief.\\nLikes short answers\"", sent["instructions"].toString())
        assertFalse("digest" in sent)
        assertFalse("act_on_own" in sent)
        assertEquals(2, (sent["mcp_servers"] as kotlinx.serialization.json.JsonArray).size)
        // The value typed for the header is a secret: it never reaches a trace.
        assertEquals("sent [REDACTED]", dev.ohmyoops.ppm.client.TraceRedactor.Global.redact("sent hdr-value-9d2f"))
    }

    @Test
    fun `acting on its own asks first, and the switch saves alone (tablet)`() {
        start(mobile = false, tab = "general")
        waitTag("asst-act-on-own-switch")
        composeRule.onNodeWithTag("asst-act-on-own-switch").performScrollTo().performClick()
        node("Let the Assistant act on its own?").assertExists()
        assertTrue(asked.none { it.startsWith("PUT /api/assistant/settings") })
        composeRule.onNodeWithTag("asst-confirm").performClick()
        waitAsked("PUT /api/assistant/settings")
        val sent = body("PUT /api/assistant/settings")
        assertEquals("true", sent["act_on_own"].toString())
        assertFalse("digest" in sent)
        assertEquals("\"Be brief.\"", sent["instructions"].toString())
    }

    @Test
    fun `the notebook shows the meter and an unverified line, and adds and verifies (phone)`() {
        start(mobile = true, tab = "notebook")
        waitText("Ship on Friday")
        node("14 / 4,000 characters").assertExists()
        composeRule.onNodeWithTag("asst-note-unverified-3", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("asst-note-verify-3", useUnmergedTree = true).performClick()
        waitAsked("PATCH /api/assistant/notes/3")
        assertEquals("""{"verified":true}""", bodies.last { it.first.startsWith("PATCH /api/assistant/notes/3") }.second)
        composeRule.onNodeWithTag("asst-note-add").performScrollTo().performClick()
        composeRule.onNodeWithTag("asst-note-new").performTextReplacement("Report in Vietnamese")
        composeRule.onNodeWithTag("asst-note-new-confirm").performClick()
        waitAsked("POST /api/assistant/notes")
        assertEquals("""{"text":"Report in Vietnamese"}""", bodies.last { it.first.startsWith("POST /api/assistant/notes") }.second)
    }

    @Test
    fun `a manager row shows its rules waiting, and the held change is approved by its hash (tablet)`() {
        start(mobile = false, tab = "managers")
        waitTag("asst-manager-row-web")
        node("QL web").assertExists()
        node("Manager tools arrive the next time this chat starts.").assertExists()
        composeRule.onNodeWithTag("asst-rules-pending-web", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("asst-manager-assign-api", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("asst-manager-rules-web", useUnmergedTree = true).performClick()
        waitTag("asst-rules-change")
        node("+ Push to main").assertExists()
        node("Use bun — under Allowed without asking").assertExists()
        composeRule.onNodeWithTag("asst-rules-approve", useUnmergedTree = true).performClick()
        waitAsked("POST /api/assistant/managers/web/rules/decision")
        assertEquals("""{"action":"approve","hash":"h9"}""", bodies.last { it.first.contains("/rules/decision") }.second)
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("asst-rules-change", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    fun `AI rule changes wait for approval by default, and the switch saves its own key (tablet)`() {
        start(mobile = false, tab = "managers")
        waitTag("assistant-rules-approval")
        node(RULES_APPROVAL_LABEL).assertExists()
        node(RULES_APPROVAL_ON).assertExists()
        node(MANAGER_TEMPLATE_NOTE).assertExists()
        composeRule.onNodeWithTag("asst-edit-template", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("assistant-rules-approval-switch", useUnmergedTree = true).performScrollTo().performClick()
        waitAsked("PUT /api/assistant/settings")
        assertEquals("false", body("PUT /api/assistant/settings")["rule_changes_need_approval"].toString())
    }

    @Test
    @Config(qualifiers = "w400dp-h840dp-xhdpi")
    fun `a rules card's Open in Settings opens that project's rules dialog in Manager chats (phone)`() {
        AssistantSettingsTab.rulesProject = "web"
        start(mobile = true, tab = "managers")
        waitTag("asst-rules-change")
        node("+ Push to main").assertExists()
        assertEquals(null, AssistantSettingsTab.rulesProject)
    }

    @Test
    fun `older rules are offered the new default rule as one paragraph, and Add saves it into the file (tablet)`() {
        start(mobile = false, tab = "managers")
        waitTag("asst-manager-row-web")
        composeRule.onNodeWithTag("asst-manager-rules-web", useUnmergedTree = true).performClick()
        waitTag("asst-new-default-rule")
        node("PPM has a new default rule").assertExists()
        composeRule.onNodeWithTag("asst-new-default-rule-text", useUnmergedTree = true).assertExists()
        node(MANAGER_DELEGATE_RULE_PROSE).assertExists()
        composeRule.onNodeWithTag("asst-new-default-rule-add").assertIsEnabled().performClick()
        waitAsked("PUT /api/assistant/managers/web/rules")
        assertEquals(withManagerDelegateRule("Keep it tidy"), body("PUT /api/assistant/managers/web/rules")["text"]!!.let { (it as JsonPrimitive).content })
        // The rules now hold it: no more offer.
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("asst-new-default-rule", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
    }

    @Test
    @Config(qualifiers = "w400dp-h840dp-xhdpi")
    fun `the default rule's Add waits while the rules have unsaved edits (phone)`() {
        start(mobile = true, tab = "managers")
        waitTag("asst-manager-row-web")
        composeRule.onNodeWithTag("asst-manager-rules-web", useUnmergedTree = true).performClick()
        waitTag("asst-new-default-rule")
        node(MANAGER_DELEGATE_RULE_PROSE).assertExists()
        composeRule.onNodeWithTag("asst-new-default-rule-add").assertIsEnabled()
        composeRule.onNodeWithTag("asst-rules-text").performTextReplacement("Keep it tidy\nUse bun")
        composeRule.onNodeWithTag("asst-new-default-rule-add").assertIsNotEnabled()
        node("Save or undo your edits first.").assertExists()
        assertFalse(asked.any { it.startsWith("PUT /api/assistant/managers/web/rules") })
    }

    /** A manager that manages its project's specs (web fce1bed5e): the row says so, and its history undoes and revokes. */
    private fun specHistory(mobile: Boolean) {
        start(mobile = mobile, tab = "managers")
        waitTag("asst-manager-specs-web:on")
        node("Manages specs for you").assertExists()
        composeRule.onNodeWithTag("asst-manager-spec-history-web", useUnmergedTree = true).performScrollTo().performClick()
        waitTag("manager-spec-action:5")
        node("Spec history — web").assertExists()
        node("“Matches the agreed scope”").assertExists()
        // Only an approval can be taken back.
        assertTrue(composeRule.onAllNodesWithTag("manager-spec-undo:4", useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithTag("manager-spec-undo:5", useUnmergedTree = true).performClick()
        waitAsked("POST /api/assistant/managers/web/spec-actions/5/undo")
        composeRule.onNodeWithTag("manager-spec-revoke", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) { bodies.any { it.first.startsWith("PATCH /api/assistant/managers/web") && it.second == """{"approves":false}""" } }
    }

    @Test
    fun `a manager that manages specs shows it, and its history undoes and revokes (tablet)`() = specHistory(mobile = false)

    @Test
    @Config(qualifiers = "w400dp-h840dp-xhdpi")
    fun `a manager that manages specs shows it, and its history undoes and revokes (phone)`() = specHistory(mobile = true)

    @Test
    fun `a manager's digest switch saves for that project (phone)`() {
        start(mobile = true, tab = "managers")
        waitTag("asst-manager-digest-web")
        composeRule.onNodeWithTag("asst-manager-digest-web").performScrollTo().performClick()
        waitAsked("PATCH /api/assistant/managers/web")
        assertEquals("""{"digest":false}""", bodies.last { it.first.startsWith("PATCH /api/assistant/managers/web") }.second)
    }

    @Test
    fun `sessions show the main one and what Telegram talks to, and the menu sets another as main (phone)`() {
        start(mobile = true, tab = "sessions")
        waitTag("assistant-session-a2")
        composeRule.onNodeWithTag("assistant-session-main", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("assistant-session-telegram", useUnmergedTree = true).assertExists()
        waitText("Talks to “Morning”")
        composeRule.onNodeWithTag("assistant-session-menu-a2").performScrollTo().performClick()
        composeRule.onNodeWithTag("asst-session-set-main", useUnmergedTree = true).performClick()
        waitAsked("PUT /api/assistant/main-session")
        assertEquals("""{"sessionId":"a2"}""", bodies.last { it.first.startsWith("PUT /api/assistant/main-session") }.second)
    }

    @Test
    fun `message grouping is checked before it is saved (tablet)`() {
        start(mobile = false, tab = "sessions")
        waitTag("assistant-telegram-debounce")
        composeRule.onNodeWithTag("assistant-telegram-debounce").performScrollTo().performTextReplacement("99000")
        node("A whole number from 0 to 30,000.").assertExists()
        composeRule.onNodeWithTag("assistant-telegram-debounce-save").assertIsNotEnabled()
        composeRule.onNodeWithTag("assistant-telegram-debounce").performTextReplacement("5000")
        composeRule.onNodeWithTag("assistant-telegram-debounce-save").performClick()
        waitAsked("PUT /api/settings/clawbot")
        assertEquals("""{"debounce_ms":5000}""", bodies.last { it.first.startsWith("PUT /api/settings/clawbot") }.second)
    }

    @Test
    fun `restart news saves without a zone, a time saves with this device's (phone)`() {
        start(mobile = true, tab = "digest")
        waitTag("asst-restart-news-switch")
        composeRule.onNodeWithTag("asst-restart-news-switch").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { bodies.any { it.first.startsWith("PUT /api/assistant/settings") } }
        val news = body("PUT /api/assistant/settings")
        assertEquals("false", news["restart_news"].toString())
        assertFalse("timezone" in news)
        assertFalse("digest" in news)
        // The General fields go back as stored, so this save cannot undo another pane's.
        assertEquals("\"Be brief.\"", news["instructions"].toString())
        bodies.clear()
        Thread.sleep(500)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("asst-digest-switch").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { bodies.any { it.first.startsWith("PUT /api/assistant/settings") } }
        val digest = body("PUT /api/assistant/settings")
        assertEquals("""{"enabled":false,"time":"08:00"}""", digest["digest"].toString())
        assertEquals("\"" + java.time.ZoneId.systemDefault().id + "\"", digest["timezone"].toString())
        assertFalse("restart_news" in digest)
    }

    /** The settings answer with more fields; a save answers the same unless [saved] says otherwise. */
    @Test
    fun `watched machines save alone on Done, and a bad list puts the saved one back (tablet)`() {
        answer("\"watched_machines\":[\"mac\"]", saved = "\"watched_machines\":[\"mac\",\"nas\"]")
        start(mobile = false, tab = "digest")
        waitTag("asst-watched-machines")
        val field = composeRule.onNodeWithTag("asst-watched-machines")
        field.performScrollTo().performTextReplacement("a".repeat(65))
        field.performImeAction()
        field.assertTextEquals("mac")
        assertFalse(bodies.any { it.first.startsWith("PUT /api/assistant/settings") })
        field.performTextReplacement("mac, nas, MAC")
        field.performImeAction()
        composeRule.waitUntil(5_000) { bodies.any { it.first.startsWith("PUT /api/assistant/settings") } }
        val sent = body("PUT /api/assistant/settings")
        assertEquals("""["mac","nas"]""", sent["watched_machines"].toString())
        assertFalse("digest" in sent)
        assertFalse("timezone" in sent)
    }

    @Test
    fun `a refused watched machines save puts the saved list back (phone)`() {
        answer("\"watched_machines\":[\"mac\"]")
        routes.remove("PUT /api/assistant/settings")
        val model = start(mobile = true, tab = "digest")
        waitTag("asst-watched-machines")
        val field = composeRule.onNodeWithTag("asst-watched-machines")
        field.performScrollTo().performTextReplacement("mac, nas")
        field.performImeAction()
        composeRule.waitUntil(5_000) { model.toasts.any { it.message.title == "Could not save" } }
        composeRule.waitForIdle()
        field.assertTextEquals("mac")
    }

    private fun answer(extra: String, saved: String = extra) {
        val field = "\"act_on_own\":false"
        routes["GET /api/assistant/settings"] = settings.replace(field, "$field,$extra")
        routes["PUT /api/assistant/settings"] = settings.replace(field, "$field,$saved")
    }

    /** A save carries the General fields as stored, plus the one switch: never the other two. */
    private fun assertOnlyLooser(key: String, value: String) {
        val sent = body("PUT /api/assistant/settings")
        assertEquals(value, sent[key].toString())
        assertEquals(setOf(key), sent.keys.intersect(setOf("full_mode_uncapped", "full_mode_escalation", "telegram_script_approval")))
    }

    private val looserOff = "\"full_mode_uncapped\":false,\"full_mode_escalation\":false,\"telegram_script_approval\":false"

    private fun count(text: String) = composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun `an older server shows none of the ask less switches (tablet)`() {
        answer("\"permission_mode\":\"full\"")
        start(mobile = false, tab = "general")
        waitTag("asst-act-on-own-switch")
        LOOSER_SWITCHES.forEach { assertEquals(0, count(it.label)) }
    }

    @Test
    fun `in Full mode all three show, and one asks before it is saved alone (tablet)`() {
        answer("\"permission_mode\":\"full\",$looserOff", saved = "\"permission_mode\":\"full\",$looserOff".replace("uncapped\":false", "uncapped\":true"))
        start(mobile = false, tab = "general")
        waitTag("asst-full_mode_uncapped-switch")
        composeRule.onNodeWithTag("asst-full_mode_escalation-switch").assertExists()
        composeRule.onNodeWithTag("asst-telegram_script_approval-switch").assertExists()
        composeRule.onNodeWithTag("asst-full_mode_uncapped-switch").performScrollTo().performClick()
        node("No limit on actions without a card?").assertExists()
        node("In turns you start, the Assistant will keep acting without a card however many actions it takes. A loop or a misread instruction can do many changes before you notice. Pushing, publishing, sending to people, database writes, the vault and your private folders still ask.").assertExists()
        assertTrue(asked.none { it.startsWith("PUT /api/assistant/settings") })
        composeRule.onNodeWithTag("asst-confirm").performClick()
        waitAsked("PUT /api/assistant/settings")
        assertOnlyLooser("full_mode_uncapped", "true")
    }

    @Test
    fun `in Ask mode a Full only switch stays only while on, and off saves at once (phone)`() {
        answer("\"permission_mode\":\"ask\",\"full_mode_uncapped\":false,\"full_mode_escalation\":true,\"telegram_script_approval\":false", saved = "\"permission_mode\":\"ask\",$looserOff")
        start(mobile = true, tab = "general")
        waitTag("asst-full_mode_escalation-switch")
        assertEquals(0, count("No limit on actions without a card"))
        assertEquals(1, count("Allow script schedules from Telegram"))
        node("In turns you start, the Assistant hands work to a chat that may do more than it may (a Bypass chat, for one) without asking you first. Still on: it applies again as soon as you switch to Full mode.").assertExists()
        composeRule.onNodeWithTag("asst-full_mode_escalation-switch").performScrollTo().performClick()
        waitAsked("PUT /api/assistant/settings")
        assertOnlyLooser("full_mode_escalation", "false")
        composeRule.waitUntil(5_000) { count("Message chats with more permissions without a card") == 0 }
    }

    @Test
    fun `a refused save leaves the switch off and says so (phone)`() {
        answer(looserOff)
        routes.remove("PUT /api/assistant/settings")
        val model = start(mobile = true, tab = "general")
        waitTag("asst-telegram_script_approval-switch")
        composeRule.onNodeWithTag("asst-telegram_script_approval-switch").performScrollTo().performClick()
        node("Allow script schedules from Telegram?").assertExists()
        composeRule.onNodeWithTag("asst-confirm").performClick()
        composeRule.waitUntil(5_000) { model.toasts.any { it.message.title == "Could not save" } }
        // Still off: another press asks again instead of saving "off".
        composeRule.onNodeWithTag("asst-telegram_script_approval-switch").performClick()
        node("Allow script schedules from Telegram?").assertExists()
    }
}
