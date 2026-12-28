package dev.ohmyoops.ppm.app.ui.orgrules

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import okhttp3.HttpUrl.Companion.toHttpUrl
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.org
import dev.ohmyoops.ppm.app.orgRules
import dev.ohmyoops.ppm.app.ui.LocalReducedMotion
import dev.ohmyoops.ppm.app.ui.assistant.RulesNoteCard
import dev.ohmyoops.ppm.app.ui.org.OrgChartApp
import dev.ohmyoops.ppm.app.ui.settings.assistant.ManagerRulesDialog
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.ORG_RULES_UNSUPPORTED
import dev.ohmyoops.ppm.client.OrgRuleScope
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.ProjectInfo
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.org.OrgRulesRequest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

private const val TABLET = "w1280dp-h900dp-xhdpi"
private const val PHONE = "w400dp-h840dp-xhdpi"

private val GLOBAL = """{"scope":{"kind":"global","id":"*"},"label":"Global","who":"Every agent, every project","edit":"Only you",
    "approved":"- g1","added":[],"accepted":"- g1","lines":1,"bytes":4,"held":null,"lastChange":{"at":1000,"actor":"user","change":"user_edit"}}"""
private val PROJECT = """{"scope":{"kind":"project","id":"/p"},"label":"Project ppm","who":"Everyone working in ppm","edit":"You; the project's manager may add cautious lines",
    "approved":"# Project\n- p1\n- p2","added":["- p3"],"accepted":"# Project\n- p1\n- p2\n- p3","lines":3,"bytes":30,
    "held":{"hash":"h1","proposed":"# Project\n- p1\n- p3","added":[],"removed":["- p2"]},"lastChange":{"at":2000,"actor":"manager","change":"ai_proposed"}}"""
private val SELF = """{"scope":{"kind":"self","id":"s1"},"label":"Own","who":"Only Reviewer","edit":"You; the chat itself may add cautious lines",
    "approved":"- s1","added":[],"accepted":"- s1","lines":1,"bytes":4,"held":null,"lastChange":null}"""

private fun merged(kind: String = "agent", name: String = "Reviewer", layers: String = "$GLOBAL,$PROJECT,$SELF", lines: Int = 5) =
    """{"view":{"subject":{"kind":"$kind","sessionId":"s1","name":"$name","projectName":"ppm"},"layers":[$layers],"text":"PPM rules for this chat","lines":$lines,"bytes":90}}"""

private fun detail(layer: String, history: String) =
    """{"detail":{"layer":$layer,"history":[$history],"receivers":{"agents":2,"childChats":1,"names":["Reviewer","Tester"]}}}"""

private val PROJECT_HISTORY = """{"id":2,"scope":{"kind":"project","id":"/p"},"text":"- p1\n- p2","change":"approved","actor":"user","at":1500},
    {"id":1,"scope":{"kind":"project","id":"/p"},"text":"- p1","change":"imported","actor":"ppm","at":1000}"""

/** The project layer's history with its text in force as the newest entry (web 4723ff6d5: Restore this version). */
private val PROJECT_HISTORY_WITH_CURRENT = """{"id":3,"scope":{"kind":"project","id":"/p"},"text":"# Project\n- p1\n- p2\n- p3","change":"ai_added","actor":"manager","at":1800},""" +
    PROJECT_HISTORY

private const val RESTORED_BODY = """{"kind":"project","id":"/p","text":"- p1\n- p2"}"""

private val ORG_VIEW = """{"enabled":true,"assistant":{"sessionId":"a1"},"projects":[{"name":"ppm","path":"/p",
    "manager":{"sessionId":"m1","providerId":"claude","chatTitle":"Lead","state":"idle","schedules":0,"currentTask":null},"departments":[],
    "members":[{"sessionId":"s1","providerId":"claude","projectName":"ppm","title":"Reviewer","icon":"bug","superiorSessionId":null,"departmentId":null,
      "createdByKind":"user","createdBySession":null,"createdAt":1,"updatedAt":1,"archivedAt":null,"chatTitle":null,"state":"idle","schedules":0,
      "currentTask":null,"reportsTo":{"kind":"manager","sessionId":"m1"}}],"children":[],"childCounts":{}}]}"""

/** A scripted `/api/org/rules` (and the chart and manager rules beside it), recording every request with its body. */
private class RulesServer : Dispatcher() {
    val seen = CopyOnWriteArrayList<Triple<String, String, String>>()
    @Volatile var merged: Pair<Int, String> = 200 to merged()
    @Volatile var decision: Pair<Int, String> = 200 to """{"layer":$PROJECT}"""
    @Volatile var save: Pair<Int, String> = 200 to """{"layer":$PROJECT}"""
    @Volatile var orgEnabled = true
    @Volatile var layers: Map<String, String> = mapOf(
        "global" to detail(GLOBAL, ""),
        "project" to detail(PROJECT, PROJECT_HISTORY),
        "self" to detail(SELF, ""),
    )

    fun count(line: String) = seen.count { it.first == line }
    fun body(line: String): String? = seen.lastOrNull { it.first == line }?.third
    fun target(line: String): String? = seen.lastOrNull { it.first == line }?.second
    fun param(line: String, name: String): String? = target(line)?.let { "http://h$it".toHttpUrl().queryParameter(name) }

    private fun answer(code: Int, data: String) =
        if (code in 200..299) MockResponse.Builder().code(code).body("""{"ok":true,"data":$data}""").build()
        else MockResponse.Builder().code(code).body("""{"ok":false,"error":"$data"}""").build()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        val line = "${request.method} $path"
        seen += Triple(line, request.target, request.body?.utf8() ?: "")
        return when (line) {
            "GET /api/org/rules/merged" -> answer(merged.first, merged.second)
            "GET /api/org/rules/layer" -> answer(200, layers[request.url.queryParameter("kind")] ?: detail(GLOBAL, ""))
            "PUT /api/org/rules/layer" -> answer(save.first, save.second)
            "POST /api/org/rules/layer/decision" -> answer(decision.first, decision.second)
            "GET /api/org" -> answer(200, if (orgEnabled) ORG_VIEW else ORG_VIEW.replace("\"enabled\":true", "\"enabled\":false"))
            "GET /api/assistant/managers/ppm/rules" -> answer(200, """{"rules":{"approved":"- p1","accepted":"- p1","proposed":null,"pendingHash":null,"addedSince":[]}}""")
            else -> when {
                path.endsWith("/chat/providers") -> answer(200, """[{"id":"claude","name":"Claude"}]""")
                path.endsWith("/chat/sessions") -> answer(200, """{"sessions":[],"hasMore":false}""")
                else -> answer(200, "{}")
            }
        }
    }
}

/** The Rules screen against a scripted server, on a tablet and on a phone, and its ways in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class OrgRulesUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val rulesServer = RulesServer()

    @After
    fun stop() {
        server.close()
    }

    private fun model(): AppModel {
        server.dispatcher = rulesServer
        server.start()
        return AppModel(ApplicationProvider.getApplicationContext<Application>()).apply {
            api = ApiClient(server.url("/"), "secret")
            selectedProject = "ppm"
            projects = listOf(ProjectInfo(name = "ppm", path = "/p"))
        }
    }

    private fun show(mobile: Boolean, content: @Composable () -> Unit) = composeRule.setContent {
        PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
            CompositionLocalProvider(LocalReducedMotion provides true) { Box(Modifier.fillMaxSize()) { content() } }
        }
    }

    private fun screen(m: AppModel, mobile: Boolean, request: OrgRulesRequest = OrgRulesRequest(sessionId = "s1")) =
        show(mobile) { OrgRulesScreen(m, request, phone = mobile) }

    private fun has(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitForTag(tag: String) = composeRule.waitUntil(5_000L) { has(tag) }
    private fun waitGone(tag: String) = composeRule.waitUntil(5_000L) { !has(tag) }
    private fun hasTextNode(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitForText(text: String) = composeRule.waitUntil(5_000L) { hasTextNode(text) }
    private fun waitFor(what: () -> Boolean) = composeRule.waitUntil(5_000L, what)

    private fun textsOf(tag: String): List<String> = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes()
        .map { it.config.getOrNull(SemanticsProperties.Text)?.joinToString("").orEmpty() }

    private fun click(tag: String) = composeRule.onNodeWithTag(tag).performClick()

    // ---- The merged view ----

    @Test
    fun `the tablet shows the chat's layers in order with one running line number and a layer rail`() {
        val m = model()
        screen(m, mobile = false)
        waitForTag("org-rules-rail")
        assertEquals("/api/org/rules/merged?session=s1", rulesServer.target("GET /api/org/rules/merged"))
        composeRule.onNode(hasText("Rules for Reviewer"), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("5 lines · exactly what this chat reads"), useUnmergedTree = true).assertExists()
        for (kind in listOf("global", "project", "self")) assertTrue(has("org-rules-layer-card-$kind"))
        // Numbering runs across layers and skips the layer's own heading.
        assertEquals(listOf("1", "2", "3", "4", "5"), textsOf("org-rules-line-no"))
        // Only the line an AI added carries the badge.
        assertEquals(1, textsOf("org-rules-ai-added").size)
        composeRule.onNode(hasText("- p3") and hasAnyAncestor(hasTestTag("org-rules-line-added")), useUnmergedTree = true).assertExists()
        // The rail is the tablet's way to pick a layer; the chips are the phone's.
        assertTrue(!has("org-rules-chips"))
        click("org-rules-layer-card-self")
        composeRule.onNode(hasText("1 change waits"), useUnmergedTree = true).assertExists()
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the phone filters the merged view with chips instead of a rail`() {
        val m = model()
        screen(m, mobile = true)
        waitForTag("org-rules-chips")
        assertTrue(!has("org-rules-rail"))
        assertTrue(has("org-rules-section-project"))
        click("org-rules-chip-self")
        waitGone("org-rules-section-project")
        assertTrue(has("org-rules-section-self"))
        // The numbering stays that of the whole merged text.
        assertEquals(listOf("5"), textsOf("org-rules-line-no"))
        click("org-rules-chip-all")
        waitForTag("org-rules-section-project")
    }

    @Test
    fun `a project is asked for by name and titled as the project`() {
        val m = model()
        rulesServer.merged = 200 to merged(kind = "project", name = "ppm", layers = "$GLOBAL,$PROJECT", lines = 4)
        screen(m, mobile = false, request = OrgRulesRequest(project = "ppm"))
        waitForText("Rules of ppm")
        assertEquals("/api/org/rules/merged?project=ppm", rulesServer.target("GET /api/org/rules/merged"))
        composeRule.onNode(hasText("exactly what this project's agents read", substring = true), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `says so when no layer holds a rule`() {
        val m = model()
        val empty = SELF.replace("\"approved\":\"- s1\"", "\"approved\":\"\"").replace("\"accepted\":\"- s1\"", "\"accepted\":\"\"").replace("\"lines\":1", "\"lines\":0")
        rulesServer.merged = 200 to merged(layers = empty, lines = 0)
        screen(m, mobile = false)
        waitForTag("org-rules-none")
        assertTrue(hasTextNode("No rules in this layer."))
    }

    @Test
    fun `a chart that is off and a server without the rules both say why instead of an empty page`() {
        val m = model()
        rulesServer.merged = 409 to "The agent org chart is turned off"
        var request by mutableStateOf(OrgRulesRequest(sessionId = "s1"))
        show(false) { OrgRulesScreen(m, request, phone = false) }
        waitForText("The agent org chart is turned off")
        assertTrue(has("org-rules-state"))
        rulesServer.merged = 404 to "Not found"
        composeRule.runOnIdle { request = OrgRulesRequest(sessionId = "s2") }
        waitForText(ORG_RULES_UNSUPPORTED)
    }

    // ---- Held changes ----

    @Test
    fun `a held change shows the lines it removes, and Approve posts the layer's address and hash`() {
        val m = model()
        screen(m, mobile = false)
        waitForTag("org-rules-held-project")
        composeRule.onNode(hasText("A change to “Project ppm” is waiting on you: it removes lines"), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("− - p2") and hasAnyAncestor(hasTestTag("org-rules-held-lines")), useUnmergedTree = true).assertExists()
        val before = rulesServer.count("GET /api/org/rules/merged")
        click("org-rules-approve")
        waitFor { rulesServer.body("POST /api/org/rules/layer/decision") != null }
        assertEquals("""{"kind":"project","id":"/p","action":"approve","hash":"h1"}""", rulesServer.body("POST /api/org/rules/layer/decision"))
        // Its own write is followed by a fresh read: rule writes announce nothing.
        waitFor { rulesServer.count("GET /api/org/rules/merged") > before }
    }

    @Test
    fun `the server's refusal shows on the held change`() {
        val m = model()
        rulesServer.decision = 409 to "That rules change is no longer waiting"
        screen(m, mobile = false)
        waitForTag("org-rules-held-project")
        click("org-rules-keep")
        waitForText("That rules change is no longer waiting")
        assertTrue(rulesServer.body("POST /api/org/rules/layer/decision")!!.contains("\"revert\""))
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `on a phone a held change opens from a strip into a sheet, and Keep rules reverts it`() {
        val m = model()
        screen(m, mobile = true)
        waitForTag("org-rules-held-strip-project")
        assertTrue(!has("org-rules-held-project"))
        click("org-rules-held-strip-project")
        waitForTag("org-rules-held-sheet")
        click("org-rules-keep")
        waitFor { rulesServer.body("POST /api/org/rules/layer/decision") != null }
        assertEquals("""{"kind":"project","id":"/p","action":"revert","hash":"h1"}""", rulesServer.body("POST /api/org/rules/layer/decision"))
        waitGone("org-rules-held-sheet")
    }

    // ---- The editor ----

    @Test
    fun `Edit opens a layer from the rules in force, shows what a save changes, and saves with PUT`() {
        val m = model()
        screen(m, mobile = false)
        waitForTag("org-rules-edit-project")
        click("org-rules-edit-project")
        waitForTag("org-rules-textarea")
        assertEquals("project", rulesServer.param("GET /api/org/rules/layer", "kind"))
        assertEquals("/p", rulesServer.param("GET /api/org/rules/layer", "id"))
        composeRule.onNode(hasText("# Project\n- p1\n- p2\n- p3"), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("2 agents and 1 child chat receive this layer.", substring = true), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("org-rules-save").assertIsNotEnabled()
        composeRule.onNodeWithTag("org-rules-textarea").performTextReplacement("# Project\n- p1\n- p3\n- p4")
        waitForTag("org-rules-diff")
        composeRule.onNode(hasText("+ - p4"), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("− - p2") and hasAnyAncestor(hasTestTag("org-rules-diff")), useUnmergedTree = true).assertExists()
        // The project layer is also .ppm/manager.md: 16 KB (web 71c9c5b19), every other layer 4 KB.
        assertTrue(textsOf("org-rules-size").single().endsWith("of 16.0 KB"))
        composeRule.onNodeWithTag("org-rules-save").assertIsEnabled().performClick()
        waitFor { rulesServer.body("PUT /api/org/rules/layer") != null }
        assertEquals("""{"kind":"project","id":"/p","text":"# Project\n- p1\n- p3\n- p4"}""", rulesServer.body("PUT /api/org/rules/layer"))
        waitGone("org-rules-editor")
    }

    @Test
    fun `a refused save keeps the editor open with the server's reason`() {
        val m = model()
        rulesServer.save = 400 to "A layer of rules holds at most 4.0 KB"
        screen(m, mobile = false, request = OrgRulesRequest(sessionId = "s1", layer = OrgRuleScope("self", "s1")))
        waitForTag("org-rules-textarea")
        composeRule.onNodeWithTag("org-rules-textarea").performTextReplacement("- s1\n- s2")
        composeRule.waitUntil(5_000L) { composeRule.onAllNodes(hasTestTag("org-rules-save") and androidx.compose.ui.test.isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        click("org-rules-save")
        waitForTag("org-rules-error")
        assertTrue(hasTextNode("A layer of rules holds at most 4.0 KB"))
        assertTrue(has("org-rules-editor"))
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `on a phone the editor is a sheet that will not save past 4 KB`() {
        val m = model()
        screen(m, mobile = true)
        waitForTag("org-rules-edit-self")
        click("org-rules-edit-self")
        waitForTag("org-rules-edit-sheet")
        waitForTag("org-rules-textarea")
        composeRule.onNodeWithTag("org-rules-textarea").performTextReplacement("- " + "x".repeat(4200))
        waitForText("too long, shorten it to save")
        composeRule.onNodeWithTag("org-rules-save").assertIsNotEnabled()
        click("org-rules-cancel")
        waitGone("org-rules-edit-sheet")
    }

    @Test
    fun `asked again for the same chat, an open editor closes and the view is read again`() {
        val m = model()
        var request by mutableStateOf(OrgRulesRequest(sessionId = "s1", layer = OrgRuleScope("self", "s1"), requestedAt = 1))
        show(false) { OrgRulesScreen(m, request, phone = false) }
        waitForTag("org-rules-editor")
        val before = rulesServer.count("GET /api/org/rules/merged")
        composeRule.runOnIdle { request = OrgRulesRequest(sessionId = "s1", requestedAt = 2) }
        waitGone("org-rules-editor")
        waitFor { rulesServer.count("GET /api/org/rules/merged") > before }
    }

    // ---- History ----

    @Test
    fun `History lists the project layer's changes with who made them, then another layer's under its chip`() {
        val m = model()
        screen(m, mobile = false)
        waitForTag("org-rules-page-history")
        click("org-rules-page-history")
        waitForTag("org-rules-history-2")
        assertTrue(hasTextNode("Change approved"))
        assertTrue(hasTextNode("by PPM"))
        // One layer at a time: no All chip.
        assertTrue(!has("org-rules-chip-all"))
        click("org-rules-history-toggle-2")
        waitForText("- p1\n- p2")
        click("org-rules-chip-self")
        waitForTag("org-rules-history-empty")
        // Never the previous layer's entries under the next chip.
        assertTrue(!has("org-rules-history-2"))
    }

    @Test
    fun `History restores an earlier version of the layer, and offers nothing for the text in force`() {
        val m = model()
        rulesServer.layers = rulesServer.layers + ("project" to detail(PROJECT, PROJECT_HISTORY_WITH_CURRENT))
        screen(m, mobile = false)
        waitForTag("org-rules-page-history")
        click("org-rules-page-history")
        waitForTag("org-rules-history-2")
        // Entry 3 is the text in force: nothing to restore; entry 2 was in force before.
        assertTrue(!has("org-rules-history-restore-3"))
        click("org-rules-history-restore-2")
        waitFor { rulesServer.body("PUT /api/org/rules/layer") != null }
        assertEquals(RESTORED_BODY, rulesServer.body("PUT /api/org/rules/layer"))
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the phone's History restores too, and shows a refusal inline`() {
        val m = model()
        rulesServer.save = 409 to "The layer changed"
        screen(m, mobile = true)
        waitForTag("org-rules-page-history")
        click("org-rules-page-history")
        waitForTag("org-rules-history-restore-1")
        click("org-rules-history-restore-1")
        waitForTag("org-rules-history-error")
        assertTrue(hasTextNode("The layer changed"))
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the phone's History reads the same layer history`() {
        val m = model()
        screen(m, mobile = true)
        waitForTag("org-rules-page-history")
        click("org-rules-page-history")
        waitForTag("org-rules-history-1")
        assertTrue(hasTextNode("Imported"))
    }

    // ---- Ways in ----

    @Test
    fun `the Assistant root opens on the global layer inside the selected project's view`() {
        val m = model()
        composeRule.runOnIdle { m.orgRules.openFor(null) }
        val request = m.orgRules.requested!!
        assertEquals(OrgRuleScope.GLOBAL, request.layer)
        screen(m, mobile = false, request = request)
        waitForTag("org-rules-textarea")
        assertEquals("/api/org/rules/merged?project=ppm", rulesServer.target("GET /api/org/rules/merged"))
        assertEquals("global", rulesServer.param("GET /api/org/rules/layer", "kind"))
        assertEquals("*", rulesServer.param("GET /api/org/rules/layer", "id"))
    }

    @Test
    fun `the chart's View merged rules opens the node's rules`() {
        val m = model()
        show(false) { OrgChartApp(m) }
        waitForTag("org-node-s1")
        click("org-node-s1")
        waitForTag("org-detail-s1")
        assertTrue(!has("org-merged-rules-note"))
        click("org-action-merged-rules")
        composeRule.runOnIdle {
            assertEquals("s1", m.orgRules.requested?.sessionId)
            assertNotNull(m.orgRules.requested?.requestedAt)
        }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `on a phone the node's sheet opens its rules too, and the shell follows once`() {
        val m = model()
        show(true) { OrgChartApp(m, phone = true) }
        // A phone opens on the vertical tree; this test walks the levels.
        waitForTag("org-layout-horizontal")
        click("org-layout-horizontal")
        waitForTag("org-row-m1")
        // The agent reports to the manager: one level down.
        composeRule.onAllNodes(androidx.compose.ui.test.hasClickAction() and hasAnyAncestor(hasTestTag("org-row-m1"))).onFirst().performClick()
        waitForTag("org-row-details-s1")
        click("org-row-details-s1")
        waitForTag("org-detail-s1")
        click("org-action-merged-rules")
        composeRule.runOnIdle {
            assertEquals("s1", m.orgRules.requested?.sessionId)
            assertTrue(m.orgRules.takePhoneVisit())
            assertTrue(!m.orgRules.takePhoneVisit())
        }
    }

    @Test
    fun `the manager rules dialog offers every layer and holds the text to a layer's limit while the chart is on`() {
        val m = model()
        var closed = false
        show(false) { ManagerRulesDialog(m, m.api!!, "ppm") { closed = true } }
        waitForTag("manager-rules-view-layers")
        // The project layer is also .ppm/manager.md: it keeps the file's 16 KB (web 71c9c5b19).
        waitFor { textsOf("asst-size-counter").singleOrNull()?.contains("/ 16 KB") == true }
        click("manager-rules-view-layers")
        composeRule.runOnIdle {
            assertEquals("ppm", m.orgRules.requested?.project)
            assertTrue(closed)
        }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `with the chart off the manager rules dialog keeps the file's 16 KB and no link`() {
        val m = model()
        rulesServer.orgEnabled = false
        show(true) { ManagerRulesDialog(m, m.api!!, "ppm") {} }
        waitFor { textsOf("asst-size-counter").singleOrNull()?.contains("/ 16 KB") == true }
        waitFor { rulesServer.count("GET /api/org") > 0 }
        composeRule.waitForIdle()
        assertTrue(!has("manager-rules-view-layers"))
    }

    @Test
    fun `a rules note that points at the Rules screen opens it, any other has no button`() {
        model()
        fun note(payload: String) = AssistantCard.from(
            WireJson.parse("""{"id":"n1","kind":"rules_note","projectName":"ppm","sessionId":null,"title":"Project rules now apply","body":"","payload":$payload,"status":"open","okOffered":false,"createdAt":1,"updatedAt":1}"""),
        )!!
        var opened: String? = null
        show(false) {
            androidx.compose.foundation.layout.Column {
                RulesNoteCard(note("""{"openRules":{"project":"ppm"}}"""), onOpenRules = { opened = it })
                Box(Modifier.testTag("other")) { RulesNoteCard(note("{}"), onOpenRules = { opened = "wrong" }) }
            }
        }
        waitForTag("rules-note-open-rules")
        assertEquals(1, composeRule.onAllNodes(hasTestTag("rules-note-open-rules"), useUnmergedTree = true).fetchSemanticsNodes().size)
        click("rules-note-open-rules")
        composeRule.runOnIdle { assertEquals("ppm", opened) }
    }
}
