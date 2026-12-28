package dev.ohmyoops.ppm.app.ui.org

import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.state.org.OrgLayoutPref
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.org
import dev.ohmyoops.ppm.app.ui.LocalReducedMotion
import dev.ohmyoops.ppm.app.ui.ChatMoreExtras
import dev.ohmyoops.ppm.app.ui.ChatMoreMenu
import dev.ohmyoops.ppm.state.ChatViewMode
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneChatExtraRows
import androidx.compose.ui.platform.testTag
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.orgView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ProjectInfo
import dev.ohmyoops.ppm.state.org.buildOrgTree
import kotlinx.coroutines.runBlocking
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
import org.robolectric.annotation.Config
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CopyOnWriteArrayList

private const val TABLET = "w1280dp-h900dp-xhdpi"
private const val PHONE = "w400dp-h840dp-xhdpi"

private fun member(id: String, title: String, to: String, toId: String?, dept: String? = null, state: String = "idle") =
    """{"sessionId":"$id","providerId":"claude","projectName":"ppm","title":"$title","icon":"bug","superiorSessionId":null,"departmentId":${dept?.let { "\"$it\"" } ?: "null"},
    "createdByKind":"assistant","createdBySession":null,"createdAt":1,"updatedAt":1,"archivedAt":null,"chatTitle":null,"state":"$state","schedules":1,
    "currentTask":null,"reportsTo":{"kind":"$to","sessionId":${toId?.let { "\"$it\"" } ?: "null"}}}"""

private val VIEW = """{"enabled":true,"assistant":{"sessionId":"a1"},"projects":[{"name":"ppm","path":"/p",
    "manager":{"sessionId":"m1","providerId":"claude","chatTitle":"Lead","state":"idle","schedules":0,"currentTask":{"id":"t1","ref":"PPM-3","title":"Ship it"}},
    "departments":[{"id":"d1","projectName":"ppm","name":"QA","headSessionId":null,"createdAt":1}],
    "members":[${member("s1", "Reviewer", "manager", "m1")},${member("s2", "Tester", "member", "s1", dept = "d1", state = "needs")},${member("s3", "Docs", "manager", "m1")}],
    "children":[{"sessionId":"c1","providerId":"claude","chatTitle":"Side quest","state":"idle","schedules":0,"currentTask":null,"parentSessionId":"s1"}],
    "childCounts":{"s1":1}}]}"""

/** A scripted `/api/org`, recording every request with its body. */
private class OrgServer : Dispatcher() {
    val seen = CopyOnWriteArrayList<Pair<String, String>>()
    @Volatile var view: String? = VIEW

    /** How long the chart's read takes to answer. */
    @Volatile var readDelayMs = 0L

    fun body(line: String): String? = seen.lastOrNull { it.first == line }?.second

    private fun ok(data: String, code: Int = 200) = MockResponse.Builder().code(code).body("""{"ok":true,"data":$data}""").build()

    override fun dispatch(request: RecordedRequest): MockResponse {
        val path = request.url.encodedPath
        val line = "${request.method} $path"
        seen += line to (request.body?.utf8() ?: "")
        return when {
            line == "GET /api/org" -> view?.let { Thread.sleep(readDelayMs); ok(it) } ?: MockResponse.Builder().code(404).body("""{"ok":false,"error":"Not found"}""").build()
            line == "PUT /api/org/settings" -> ok("""{"enabled":true}""")
            line == "POST /api/org/members" -> ok("""{"member":null}""", 201)
            line == "POST /api/org/agents" -> ok("""{"sessionId":"n1","firstMessage":{"sent":false,"error":"busy"}}""", 201)
            line == "POST /api/org/departments" -> ok("""{"department":{"id":"d9","projectName":"ppm","name":"Ops","headSessionId":null,"createdAt":1}}""", 201)
            line.startsWith("PATCH /api/org/members/") -> ok("""{"member":null}""")
            line.startsWith("POST /api/org/members/") -> ok("""{"member":null}""")
            path.endsWith("/chat/providers") -> ok("""[{"id":"claude","name":"Claude"},{"id":"codex","name":"Codex"}]""")
            path.endsWith("/chat/sessions") -> ok("""{"sessions":[{"id":"x1","providerId":"claude","title":"Fix the login"},{"id":"s1","providerId":"claude","title":"Reviewer chat"},{"id":"dz","providerId":"claude","title":"Logo","designSlug":"logo"}],"hasMore":false}""")
            else -> ok("{}")
        }
    }
}

/** The agent team chart, its forms and its ways in, against a scripted server, on a tablet and on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class OrgChartUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val org = OrgServer()

    @After
    fun stop() {
        server.close()
    }

    private fun model(): AppModel {
        server.dispatcher = org
        server.start()
        return AppModel(ApplicationProvider.getApplicationContext<Application>()).apply {
            api = ApiClient(server.url("/"), "secret")
            selectedProject = "ppm"
            projects = listOf(ProjectInfo(name = "ppm", path = "/p"))
        }
    }

    private fun pickLevels() {
        waitForTag("org-layout-horizontal")
        composeRule.onNodeWithTag("org-layout-horizontal").performClick()
    }

    private fun show(mobile: Boolean, content: @Composable () -> Unit) = composeRule.setContent {
        PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
            CompositionLocalProvider(LocalReducedMotion provides true) { Box(Modifier.fillMaxSize()) { content() } }
        }
    }

    private fun waitForTag(tag: String) = composeRule.waitUntil(5_000L) {
        composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitForText(text: String) = composeRule.waitUntil(5_000L) {
        composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    /** Waits on the org feed itself (not a node), running the main looper; a timeout says where the read got to. */
    private fun waitOrg(m: AppModel, what: String, done: () -> Boolean) {
        try {
            composeRule.waitUntil(5_000L) {
                shadowOf(Looper.getMainLooper()).idle()
                done()
            }
        } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
            val http = dev.ohmyoops.ppm.client.PpmHttp.client.dispatcher
            throw AssertionError(
                "$what: loaded=${m.org.loaded} unsupported=${m.org.unsupported} error=${m.org.error} view=${m.org.view != null} " +
                    "api=${m.api != null} server saw=${org.seen.map { it.first }} " +
                    "http running=${http.runningCalls().map { it.request().url }} queued=${http.queuedCalls().map { it.request().url }}",
                e,
            )
        }
    }

    private fun waitForRequest(line: String) = composeRule.waitUntil(5_000L) { org.body(line) != null }

    /** Clicks [tag] once it can be pressed (a form's submit waits on what it loads). */
    private fun clickWhenEnabled(tag: String) {
        composeRule.waitUntil(5_000L) { composeRule.onAllNodes(hasTestTag(tag) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag(tag).performClick()
    }

    private fun noTag(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isEmpty()

    private fun loadedTree(m: AppModel) = buildOrgTree(runBlocking { m.api!!.orgView() })

    @Test
    fun `the tablet draws the tree, its counts and the selected node's detail`() {
        val m = model()
        show(false) { Column { OrgRailButton(m); OrgChartApp(m) } }
        waitForTag("org-node-s2")
        composeRule.onNodeWithTag("org-summary", useUnmergedTree = true).assertIsDisplayed()
        waitForText("waiting on you")
        // Every agent, the manager and the Assistant; the department zone.
        for (id in listOf("assistant", "m1", "s1", "s2", "s3")) composeRule.onNodeWithTag("org-node-$id", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("org-dept-d1", useUnmergedTree = true).assertExists()
        // The chat s1 started is folded into its pill, and there is no global Chats toggle.
        assertTrue(noTag("org-node-c1"))
        assertTrue(noTag("org-toggle-chats"))
        composeRule.onNode(hasText("1 chat") and hasAnyAncestor(hasTestTag("org-chats-pill-s1")), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("org-chats-pill-s1").performClick()
        waitForTag("org-node-c1")
        composeRule.onNode(hasText("Hide chats") and hasAnyAncestor(hasTestTag("org-chats-pill-s1")), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("org-chats-pill-s1").performClick()
        composeRule.waitUntil(5_000L) { noTag("org-node-c1") }
        // The tablet keeps its Add agent in the toolbar; only the phone floats one.
        assertTrue(noTag("org-add-agent-floating"))
        // The rail's red count: one chat waits on the user.
        composeRule.onNodeWithTag("rail-org-chart-count", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("org-node-s2").performClick()
        waitForTag("org-detail-s2")
        composeRule.onNode(hasText("Reports to") and hasAnyAncestor(hasTestTag("org-detail-s2")), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("Reviewer") and hasAnyAncestor(hasTestTag("org-detail-s2")), useUnmergedTree = true).assertExists()
        // The rules screen provides the opener, so the button is on with no note; without one it is off and says why.
        assertTrue(noTag("org-merged-rules-note"))
        composeRule.runOnIdle { m.org.openMergedRules = null }
        waitForTag("org-merged-rules-note")
        var opened: String? = "none"
        composeRule.runOnIdle { m.org.openMergedRules = { opened = it } }
        composeRule.waitUntil(5_000L) { noTag("org-merged-rules-note") }
        composeRule.onNodeWithTag("org-action-merged-rules").performClick()
        composeRule.runOnIdle { assertEquals("s2", opened) }
        composeRule.onNodeWithTag("org-action-archive").performClick()
        waitForRequest("POST /api/org/members/s2/archive")
    }

    @Test
    fun `dragging an agent onto another sends its new superior`() {
        val m = model()
        show(false) { OrgChartApp(m) }
        waitForTag("org-node-s3")
        composeRule.waitForIdle()
        val from = composeRule.onNodeWithTag("org-node-s3").fetchSemanticsNode().boundsInRoot
        val to = composeRule.onNodeWithTag("org-node-s1").fetchSemanticsNode().boundsInRoot
        composeRule.onNodeWithTag("org-node-s3").performTouchInput {
            down(center)
            advanceEventTime(1_000)
            moveBy(Offset(4f, 4f))
            val delta = to.center - from.center
            for (i in 1..10) moveBy(Offset((delta.x - 4f) / 10, (delta.y - 4f) / 10))
        }
        waitForTag("org-drag-ghost")
        composeRule.onNodeWithTag("org-node-s3").performTouchInput { up() }
        waitForRequest("PATCH /api/org/members/s3")
        assertEquals("""{"superiorSessionId":"s1"}""", org.body("PATCH /api/org/members/s3"))
    }

    @Test
    fun `a chart that is off offers Turn on, and a server without one shows nothing`() {
        val m = model()
        org.view = """{"enabled":false,"assistant":{"sessionId":null},"projects":[]}"""
        show(false) { Column { OrgRailButton(m); OrgAgentBadge(m, "s1"); OrgChartApp(m) } }
        waitForText("The agent team is turned off.")
        assertTrue(noTag("rail-org-chart"))
        composeRule.onNodeWithTag("org-turn-on").performClick()
        waitForRequest("PUT /api/org/settings")
        assertEquals("""{"enabled":true}""", org.body("PUT /api/org/settings"))
    }

    @Test
    fun `an older server without the chart hides every way in, without failing`() {
        val m = model()
        org.view = null
        show(false) { Column { OrgRailButton(m); OrgAgentBadge(m, "s1") } }
        waitOrg(m, "unsupported") { m.org.unsupported }
        assertTrue(noTag("rail-org-chart"))
        assertTrue(noTag("org-agent-badge-s1"))
        assertTrue(!m.org.enabled)
    }

    @Test
    fun `an agent's chat tab carries the agent's icon, any other chat its usual one`() {
        val m = model()
        show(false) {
            Column {
                val agent = orgAgentTabIcon(m, "s1")
                if (agent != null && agent == orgIconVector("bug")) Box(Modifier.testTag("icon-s1"))
                if (orgAgentTabIcon(m, "x1") != null) Box(Modifier.testTag("icon-x1"))
                OrgAgentBadge(m, "s1")
            }
        }
        waitForTag("org-agent-badge-s1")
        waitForTag("icon-s1")
        assertTrue(noTag("icon-x1"))
    }

    @Test
    fun `the agent mark shows for an agent, not for a chat outside the team`() {
        val m = model()
        show(false) { Column { OrgAgentBadge(m, "s1"); OrgAgentBadge(m, "x1") } }
        waitForTag("org-agent-badge-s1")
        assertTrue(noTag("org-agent-badge-x1"))
    }

    @Test
    fun `the chat's more menu shows an agent's row and offers Turn into agent to any other chat`() {
        val m = model()
        show(false) {
            Column {
                val agent = rememberOrgChatMenu(m, "ppm", "s1", "claude", "Reviewer chat", design = false, assistant = false, manager = false)
                val plain = rememberOrgChatMenu(m, "ppm", "x1", "codex", "Fix the login", design = false, assistant = false, manager = false)
                val design = rememberOrgChatMenu(m, "ppm", "dz", "claude", "Logo", design = true, assistant = false, manager = false)
                if (design != null) androidx.compose.foundation.text.BasicText("design-offered", Modifier.testTag("design-offered"))
                ChatMoreMenu(onOpenAISettings = {}, extras = ChatMoreExtras(viewMode = ChatViewMode.NORMAL, onCycleView = {}, org = agent))
                ChatMoreMenu(onOpenAISettings = {}, extras = ChatMoreExtras(viewMode = ChatViewMode.NORMAL, onCycleView = {}, org = plain))
            }
        }
        waitForTag("more-org-agent")
        waitForTag("more-org-turn-into-agent")
        assertTrue(noTag("design-offered"))
        composeRule.onNodeWithTag("more-org-turn-into-agent").performClick()
        composeRule.runOnIdle {
            val seed = m.org.pending?.addAgent
            assertNotNull(seed)
            assertEquals("x1", seed!!.sessionId)
            assertEquals("ppm", seed.project)
            assertEquals("codex", seed.providerId)
        }
        composeRule.onNodeWithTag("more-org-agent").performClick()
        composeRule.runOnIdle { assertEquals("s1", m.org.pending?.select) }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the phone's chat menu carries the same agent rows`() {
        val m = model()
        var dismissed = 0
        show(true) {
            Column {
                val agent = rememberOrgChatMenu(m, "ppm", "s1", "claude", "Reviewer chat", design = false, assistant = false, manager = false)
                val plain = rememberOrgChatMenu(m, "ppm", "x1", "codex", "Fix the login", design = false, assistant = false, manager = false)
                PhoneChatExtraRows(ChatMoreExtras(viewMode = ChatViewMode.NORMAL, onCycleView = {}, org = agent), {}, { dismissed++ })
                PhoneChatExtraRows(ChatMoreExtras(viewMode = ChatViewMode.NORMAL, onCycleView = {}, org = plain), {}, { dismissed++ })
            }
        }
        waitForTag("phone-more-org-agent")
        composeRule.onNodeWithTag("phone-more-org-turn-into-agent").performClick()
        composeRule.runOnIdle {
            assertEquals(1, dismissed)
            assertEquals("x1", m.org.pending?.addAgent?.sessionId)
        }
    }

    @Test
    fun `Add agent turns an existing chat into an agent`() {
        val m = model()
        val tree = loadedTree(m)
        var closed = false
        show(false) {
            OrgAddAgentPanel(m, tree, setOf("s1", "s2", "s3"), OrgDialog.Add(project = "ppm", sessionId = "x1", superiorSessionId = "s1", title = "Fix the login", providerId = "claude")) { closed = true }
        }
        waitForTag("org-field-chat")
        clickWhenEnabled("org-submit-add-agent")
        waitForRequest("POST /api/org/members")
        val sent = org.body("POST /api/org/members")!!
        for (part in listOf(""""project":"ppm"""", """"sessionId":"x1"""", """"title":"Fix the login"""", """"superiorSessionId":"s1"""")) assertTrue(sent, sent.contains(part))
        composeRule.waitUntil(5_000L) { closed }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `Add agent on a phone starts a new chat with its first message`() {
        val m = model()
        val tree = loadedTree(m)
        var closed = false
        show(true) { OrgAddAgentPanel(m, tree, emptySet(), OrgDialog.Add(project = "ppm")) { closed = true } }
        waitForTag("org-provider-codex")
        composeRule.onNodeWithTag("org-provider-codex").performClick()
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("org-field-title"))).performTextReplacement("Review PR agent")
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("org-field-first-message"))).performTextReplacement("Review PR 4")
        composeRule.onNodeWithTag("org-icon-git-pull-request").performClick()
        clickWhenEnabled("org-submit-add-agent")
        waitForRequest("POST /api/org/agents")
        val sent = org.body("POST /api/org/agents")!!
        for (part in listOf(""""providerId":"codex"""", """"title":"Review PR agent"""", """"icon":"git-pull-request"""", """"firstMessage":"Review PR 4"""")) assertTrue(sent, sent.contains(part))
        composeRule.waitUntil(5_000L) { closed }
    }

    @Test
    fun `the member forms change a superior and remove a role`() {
        val m = model()
        val tree = loadedTree(m)
        var closed = 0
        show(false) {
            Column {
                OrgMemberPanel(m, OrgDialog.Superior("s2"), tree) { closed++ }
                OrgMemberPanel(m, OrgDialog.Remove("s3"), tree) { closed++ }
            }
        }
        waitForTag("org-field-superior")
        composeRule.onNodeWithText("Docs stops being an agent", substring = true, useUnmergedTree = true).assertExists()
        clickWhenEnabled("org-submit-Change superior")
        waitForRequest("PATCH /api/org/members/s2")
        // No stored superior: the form starts on Default, sent as null.
        assertEquals("""{"superiorSessionId":null}""", org.body("PATCH /api/org/members/s2"))
        clickWhenEnabled("org-submit-Remove role")
        waitForRequest("DELETE /api/org/members/s3")
        composeRule.waitUntil(5_000L) { closed == 2 }
        assertEquals("Change superior · Tester", orgMemberDialogTitle(OrgDialog.Superior("s2"), tree))
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `departments are added from their form on a phone`() {
        val m = model()
        val tree = loadedTree(m)
        show(true) { OrgDepartmentsPanel(m, tree, "ppm") {} }
        waitForTag("org-department-row-d1")
        composeRule.onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag("org-new-department"))).performTextReplacement("Ops")
        clickWhenEnabled("org-submit-add-department")
        waitForRequest("POST /api/org/departments")
        assertEquals("""{"project":"ppm","name":"Ops","headSessionId":null}""", org.body("POST /api/org/departments"))
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the phone opens on the vertical tree, which folds and still shows who is waiting`() {
        val m = model()
        show(true) { OrgChartApp(m, phone = true) }
        waitForTag("org-outline")
        // Everyone with reports starts open.
        for (id in listOf("assistant", "m1", "s1", "s2", "s3")) composeRule.onNodeWithTag("org-line-$id").assertExists()
        // s1's only chat is quiet, so it waits behind Show all.
        assertTrue(noTag("org-line-c1"))
        composeRule.onNodeWithTag("org-older-s1").performClick()
        waitForTag("org-line-c1")
        composeRule.onNodeWithContentDescription("Fold Reviewer").performClick()
        composeRule.waitUntil(5_000L) { noTag("org-line-s2") }
        composeRule.onNodeWithTag("org-needs-s1", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithContentDescription("Unfold Reviewer").performClick()
        waitForTag("org-line-s2")
        composeRule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("org-line-s3"))).onLast().performClick()
        waitForTag("org-detail-s3")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the chosen layout is kept for the next start`() {
        val m = model()
        show(true) { OrgChartApp(m, phone = true) }
        pickLevels()
        waitForTag("org-focus-assistant")
        assertTrue(noTag("org-outline"))
        val again = AppModel(ApplicationProvider.getApplicationContext<Application>())
        again.org.attachPrefs(PrefsStore(ApplicationProvider.getApplicationContext<Application>()))
        assertEquals(OrgLayoutPref.HORIZONTAL, again.org.layoutPref)
    }

    @Test
    fun `a tablet switches between the canvas and the vertical tree`() {
        val m = model()
        show(false) { OrgChartApp(m) }
        waitForTag("org-layout-vertical")
        assertTrue(noTag("org-outline"))
        composeRule.onNodeWithTag("org-layout-vertical").performClick()
        waitForTag("org-outline")
        composeRule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("org-line-s3"))).onLast().performClick()
        waitForTag("org-panel")
        waitForTag("org-detail-s3")
        composeRule.onNodeWithTag("org-layout-horizontal").performClick()
        composeRule.waitUntil(5_000L) { noTag("org-outline") }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the phone reads one level at a time, with details in a sheet`() {
        val m = model()
        show(true) { OrgChartApp(m, phone = true) }
        pickLevels()
        waitForTag("org-focus-assistant")
        composeRule.onNodeWithTag("org-row-m1").assertExists()
        // The manager has reports below it: a tap goes down a level.
        composeRule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("org-row-m1"))).onFirst().performClick()
        waitForTag("org-focus-m1")
        composeRule.onNodeWithTag("org-crumb-assistant", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("org-row-s1").assertExists()
        composeRule.onNodeWithTag("org-row-details-s3").performClick()
        waitForTag("org-detail-s3")
        composeRule.onNode(hasText("Created by") and hasAnyAncestor(hasTestTag("org-detail-s3")), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("org-up").performClick()
        waitForTag("org-focus-assistant")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the phone folds a level's chats into one button and floats Add agent in the thumb zone`() {
        val m = model()
        show(true) { OrgChartApp(m, phone = true) }
        pickLevels()
        waitForTag("org-focus-assistant")
        composeRule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("org-row-m1"))).onFirst().performClick()
        waitForTag("org-focus-m1")
        // s1 has a report and a chat below it: a tap goes down a level.
        composeRule.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("org-row-s1"))).onFirst().performClick()
        waitForTag("org-focus-s1")
        assertTrue(noTag("org-chats-with"))
        assertTrue(noTag("org-row-c1"))
        composeRule.onNode(hasText("1 chat") and hasAnyAncestor(hasTestTag("org-chats-pill-s1")), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("org-chats-pill-s1").performClick()
        waitForTag("org-row-c1")
        composeRule.onNode(hasText("Hide chats") and hasAnyAncestor(hasTestTag("org-chats-pill-s1")), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("org-chats-pill-s1").performClick()
        composeRule.waitUntil(5_000L) { noTag("org-row-c1") }
        composeRule.onNodeWithTag("org-add-agent-floating").assertIsDisplayed().performClick()
        waitForTag("org-add-agent")
    }

    @Test
    fun `the manager's Turn into agent gives it only a title and an icon, in its place`() {
        val m = model()
        val tree = loadedTree(m)
        var closed = false
        show(false) {
            OrgAddAgentPanel(m, tree, setOf("s1", "s2", "s3"), OrgDialog.Add(project = "ppm", sessionId = "m1", title = "Lead", providerId = "claude", manager = true)) { closed = true }
        }
        waitForTag("org-manager-note")
        composeRule.onNodeWithText("The manager chat keeps its role and its place under the Assistant", substring = true, useUnmergedTree = true).assertExists()
        for (tag in listOf("org-field-chat", "org-field-superior", "org-field-department", "org-field-first-message")) assertTrue(tag, noTag(tag))
        composeRule.onNode(hasText("Save") and hasAnyAncestor(hasTestTag("org-submit-add-agent")), useUnmergedTree = true).assertExists()
        clickWhenEnabled("org-submit-add-agent")
        waitForRequest("POST /api/org/members")
        val sent = org.body("POST /api/org/members")!!
        for (part in listOf(""""sessionId":"m1"""", """"title":"Lead"""", """"superiorSessionId":null""")) assertTrue(sent, sent.contains(part))
        assertTrue(sent, !sent.contains(""""departmentId":"d"""))
        composeRule.waitUntil(5_000L) { closed }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the phone's manager chat menu offers Turn into agent, seeded as the manager`() {
        val m = model()
        show(true) {
            val manager = rememberOrgChatMenu(m, "ppm", "m1", "claude", "Lead", design = false, assistant = false, manager = true)
            PhoneChatExtraRows(ChatMoreExtras(viewMode = ChatViewMode.NORMAL, onCycleView = {}, org = manager), {}, {})
        }
        waitForTag("phone-more-org-turn-into-agent")
        composeRule.onNodeWithTag("phone-more-org-turn-into-agent").performClick()
        composeRule.runOnIdle {
            val seed = m.org.pending?.addAgent
            assertEquals("m1", seed?.sessionId)
            assertEquals(true, seed?.manager)
        }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the phone drawer's Team tile is offered while the chart is on`() {
        // A read that answers after the first frame: the tile still comes (it once waited on a looper
        // nothing ran, and failed whenever a busy run made the read slow).
        org.readDelayMs = 300
        val m = model()
        var tile: Any? = null
        // The tile is a value, not a node: it marks itself with one, so the wait goes through
        // composition as every other wait here does (a wait on the bare value never saw the recomposition).
        show(true) {
            tile = orgDrawerTile(m) {}
            if (tile != null) Box(Modifier.testTag("org-drawer-tile-offered"))
        }
        waitForTag("org-drawer-tile-offered")
        composeRule.runOnIdle {
            val t = tile as dev.ohmyoops.ppm.design.kit.DrawerToolTileItem
            assertEquals("Team", t.title)
            assertEquals("1 waiting", t.subtitle)
        }
    }

}
