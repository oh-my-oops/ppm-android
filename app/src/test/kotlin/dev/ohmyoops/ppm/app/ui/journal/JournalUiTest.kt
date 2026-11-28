package dev.ohmyoops.ppm.app.ui.journal

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.journal
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.ProjectInfo
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

private const val TABLET = "w1280dp-h900dp-xhdpi"
private const val PHONE = "w400dp-h840dp-xhdpi"

/**
 * The Journal (web e96243364): the sidebar section's recent days, the journal tab with its days
 * beside a page on a tablet and a page full screen on a phone, editing with the stale banner, the
 * page's history with Undo, Settings → Journal, and an older server with no journal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class JournalUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()

    /** "METHOD /path?query" and the body, as the server saw them. */
    private val seen = CopyOnWriteArrayList<Pair<String, String>>()

    /** No journal routes at all, as on a server older than the journal. */
    @Volatile private var old = false

    /** The next save answers 409 stale at revision 9. */
    @Volatile private var staleOnce = false

    private val page27 = """{"project":"ppm","day":"2026-11-27","body":"## Log\n- 14:05 · Fixed [the login](/project/ppm/chat/claude/s-1)","revision":3,
        "updatedAt":1764252300000,"updatedBy":{"kind":"chat","label":"Fix login","sessionId":"s-1"}}"""

    private fun ok(data: String) = MockResponse.Builder().addHeader("Connection", "close").body("""{"ok":true,"data":$data}""").build()

    private fun start(): AppModel {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                seen += (request.method + " " + request.target) to request.body?.utf8().orEmpty()
                if (old && path.startsWith("/api/journal")) {
                    return MockResponse.Builder().code(404).addHeader("Connection", "close").body("""{"ok":false,"error":"Not found"}""").build()
                }
                val project = request.url.queryParameter("project")
                return when {
                    path == "/api/journal/today" -> ok("""{"day":"2026-11-28"}""")
                    path == "/api/journal/days" && project == "all" ->
                        ok("""{"days":[{"day":"2026-11-27","summary":true,"projects":["ppm","web"]}],"nextBefore":null}""")
                    path == "/api/journal/days" ->
                        ok("""{"days":[{"day":"2026-11-27","projects":["ppm"]},{"day":"2026-10-30","projects":["ppm"]}],"nextBefore":null}""")
                    path == "/api/journal/day/2026-11-27/history" -> ok(
                        """{"items":[{"id":12,"at":1764252300000,"kind":"append","actor":{"kind":"chat","label":"Fix login","sessionId":"s-1"},"revision":3,"undoOf":null,"undoneBy":null},
                        {"id":11,"at":1764250000000,"kind":"edit","actor":{"kind":"user","label":"You"},"revision":2,"undoOf":null,"undoneBy":13}]}""",
                    )
                    path == "/api/journal/history/12/undo" -> ok(page27)
                    path == "/api/journal/day/2026-11-27" && request.method == "PUT" -> if (staleOnce) {
                        staleOnce = false
                        MockResponse.Builder().code(409).addHeader("Connection", "close")
                            .body("""{"ok":false,"error":"The page changed","code":"stale","revision":9}""").build()
                    } else {
                        ok(page27)
                    }
                    path == "/api/journal/day/2026-11-27" && project == "all" -> ok(
                        """{"day":"2026-11-27","summary":{"project":"all","day":"2026-11-27","body":"Both projects shipped.","revision":1,"updatedAt":null,"updatedBy":null},
                        "pages":[{"project":"web","day":"2026-11-27","body":"Web page text","revision":1,"updatedAt":1,"updatedBy":null}]}""",
                    )
                    path == "/api/journal/day/2026-11-27" -> ok("""{"day":"2026-11-27","page":$page27}""")
                    path.startsWith("/api/journal/day/") -> ok("""{"day":"${path.substringAfterLast('/')}","page":null}""")
                    path == "/api/journal/settings" && request.method == "PUT" ->
                        ok("""{"dailySummary":false,"summaryTime":"23:00","lastRun":null}""")
                    path == "/api/journal/settings" ->
                        ok("""{"dailySummary":true,"summaryTime":"23:00","lastRun":{"day":"2026-11-27","at":1764252300000,"projects":2,"error":null}}""")
                    path == "/api/journal/summary" -> ok("""{"day":"2026-11-28","written":["ppm","web"],"failed":[]}""")
                    else -> MockResponse.Builder().code(404).addHeader("Connection", "close").build()
                }
            }
        }
        server.start()
        return AppModel(ApplicationProvider.getApplicationContext<Application>()).apply {
            api = ApiClient(server.url("/"), "secret")
            selectedProject = "ppm"
            projects = listOf(ProjectInfo("ppm", "/p"), ProjectInfo("web", "/w"))
        }
    }

    @After
    fun stop() {
        server.close()
    }

    private fun show(mobile: Boolean, content: @Composable () -> Unit) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Box(Modifier.size(if (mobile) 400.dp else 1200.dp, 800.dp)) { content() }
            }
        }
    }

    /** Waits for [condition], running the main looper the model's own scope resumes on. */
    private fun waitFor(condition: () -> Boolean) = composeRule.waitUntil(5_000L) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        condition()
    }

    private fun count(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun shows(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitTag(tag: String) = waitFor { count(tag) > 0 }

    private fun waitText(text: String) = waitFor { shows(text) }

    private fun waitSeen(line: String) = waitFor { seen.any { it.first.startsWith(line) } }

    private fun tab(journal: String) = WorkspaceTab(id = "journal:$journal", type = "journal", title = "Journal", metadata = buildJsonObject { put("journalProject", journal) })

    @Test
    fun `the sidebar lists today first, then the days with pages by month, and a day opens the journal on it (tablet)`() {
        val model = start()
        show(mobile = false) { JournalSidebarPanel(model) }
        waitTag("journal-sidebar-day:2026-11-28")
        waitTag("journal-sidebar-day:2026-11-27")
        assertTrue(shows("Today"))
        assertTrue(shows("Yesterday"))
        assertTrue(shows("OCTOBER 2026"))
        composeRule.onNodeWithTag("journal-sidebar-day:2026-11-27", useUnmergedTree = true).performClick()
        assertEquals("2026-11-27", model.journal.requested["ppm"])
        // The scope switches to every project's journal, and stays on this device.
        composeRule.onNodeWithTag("journal-scope:all", useUnmergedTree = true).performClick()
        waitSeen("GET /api/journal/days?project=all")
        assertEquals("all", model.journal.scope)
        waitText("ppm, web")
    }

    @Test
    fun `the phone's section is the same list, at the phone's sizes`() {
        val model = start()
        show(mobile = true) { JournalSidebarPanel(model) }
        waitTag("journal-sidebar-day:2026-11-27")
        assertTrue(shows("Journal"))
        composeRule.onNodeWithTag("journal-sidebar-open", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a tablet's tab shows the days beside today's page, and a picked day's page with its chat link`() {
        val model = start()
        show(mobile = false) { JournalTabBody(model, tab("ppm")) }
        waitTag("journal-day-view:2026-11-28")
        waitTag("journal-day-empty")
        composeRule.onNodeWithTag("journal-next", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("journal-day:2026-11-27", useUnmergedTree = true).performClick()
        waitTag("journal-day-view:2026-11-27")
        waitText("Fixed the login")
        waitText("Updated")
        assertTrue(shows("by Fix login"))
        // More than one month: the jump is offered.
        assertEquals(1, count("journal-jump"))
    }

    @Test
    fun `editing saves at the revision it read, and a page that moved meanwhile keeps the text and asks (tablet)`() {
        val model = start()
        model.journal.requested["ppm"] = "2026-11-27"
        show(mobile = false) { JournalTabBody(model, tab("ppm")) }
        waitText("Fixed the login")
        composeRule.onNodeWithTag("journal-edit", useUnmergedTree = true).performClick()
        waitTag("journal-editor")
        assertTrue(shows("Markdown. The Summary and Log sections are rewritten by PPM; anything else is yours."))
        composeRule.onNodeWithTag("journal-editor").performTextReplacement("My own notes")
        staleOnce = true
        composeRule.onNodeWithTag("journal-save", useUnmergedTree = true).performClick()
        waitTag("journal-stale")
        assertEquals("""{"body":"My own notes","revision":3}""", seen.last { it.first.startsWith("PUT /api/journal/day/2026-11-27") }.second)
        // Switching days is refused while the edit is open.
        composeRule.onNodeWithTag("journal-day:2026-11-28", useUnmergedTree = true).performClick()
        assertEquals(1, count("journal-day-view:2026-11-27"))
        composeRule.onNodeWithTag("journal-stale-overwrite", useUnmergedTree = true).performClick()
        waitFor { seen.count { it.first.startsWith("PUT /api/journal/day/2026-11-27") } == 2 }
        assertEquals("""{"body":"My own notes","revision":9}""", seen.last { it.first.startsWith("PUT /api/journal/day/2026-11-27") }.second)
        waitFor { count("journal-editor") == 0 }
    }

    @Test
    fun `the history lists who changed the page and undoes a change (tablet)`() {
        val model = start()
        model.journal.requested["ppm"] = "2026-11-27"
        show(mobile = false) { JournalTabBody(model, tab("ppm")) }
        waitText("Fixed the login")
        composeRule.onNodeWithTag("journal-history-toggle", useUnmergedTree = true).performClick()
        waitTag("journal-change:12")
        assertTrue(shows("Added a line"))
        assertTrue(shows(" · undone"))
        // An undone change offers no Undo.
        assertEquals(0, count("journal-undo:11"))
        composeRule.onNodeWithTag("journal-undo:12", useUnmergedTree = true).performClick()
        waitSeen("POST /api/journal/history/12/undo")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `a phone's tab opens on the list, a day full screen, and Back returns to the list`() {
        val model = start()
        show(mobile = true) { JournalTabBody(model, tab("ppm")) }
        waitTag("journal-day:2026-11-27")
        assertEquals(0, count("journal-day-view:2026-11-28"))
        composeRule.onNodeWithTag("journal-day:2026-11-27", useUnmergedTree = true).performClick()
        waitText("Fixed the login")
        // The phone has Back instead of the previous and next days.
        assertEquals(0, count("journal-prev"))
        composeRule.onNodeWithTag("journal-back", useUnmergedTree = true).performClick()
        waitTag("journal-day:2026-11-27")
        assertEquals(0, count("journal-day-view:2026-11-27"))
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `all projects' day shows the summary, then each project's page with Open (phone)`() {
        val model = start()
        model.journal.requested["all"] = "2026-11-27"
        show(mobile = true) { JournalTabBody(model, tab("all")) }
        waitText("Both projects shipped.")
        waitText("Web page text")
        composeRule.onNodeWithTag("journal-open-project:web", useUnmergedTree = true).performClick()
        assertEquals("2026-11-27", model.journal.requested["web"])
    }

    @Test
    fun `an older server with no journal shows its error in place, and nothing breaks (tablet)`() {
        val model = start()
        old = true
        show(mobile = false) { JournalTabBody(model, tab("ppm")) }
        waitTag("journal-tab-error")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `an older server's sidebar section says so in place (phone)`() {
        val model = start()
        old = true
        show(mobile = true) { JournalSidebarPanel(model) }
        waitTag("journal-sidebar-error")
    }

    @Test
    fun `Settings - Journal switches the summary off and writes today's now (tablet)`() {
        val model = start()
        show(mobile = false) { JournalSettingsSection(model) }
        waitTag("journal-settings")
        assertTrue(shows("2026-11-27 · 2 projects · "))
        composeRule.onNodeWithTag("journal-settings-daily", useUnmergedTree = true).performClick()
        waitSeen("PUT /api/journal/settings")
        assertEquals("""{"dailySummary":false}""", seen.last { it.first.startsWith("PUT /api/journal/settings") }.second)
        waitText("Off: no summary is written. Pages and chats' lines are kept as they are.")
        composeRule.onNodeWithTag("journal-settings-run", useUnmergedTree = true).performClick()
        waitSeen("POST /api/journal/summary")
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `Settings - Journal saves a new time once it is a valid time (phone)`() {
        val model = start()
        show(mobile = true) { JournalSettingsSection(model) }
        waitTag("journal-settings-time")
        composeRule.onNodeWithTag("journal-settings-time").performTextReplacement("21:3")
        composeRule.onNodeWithTag("journal-settings-time").performTextReplacement("21:30")
        waitSeen("PUT /api/journal/settings")
        assertEquals("""{"summaryTime":"21:30"}""", seen.last { it.first.startsWith("PUT /api/journal/settings") }.second)
        assertEquals(1, seen.count { it.first.startsWith("PUT /api/journal/settings") })
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `Settings - Journal on an older server says it could not load, in place (phone)`() {
        val model = start()
        old = true
        show(mobile = true) { JournalSettingsSection(model) }
        waitTag("journal-settings-error")
        assertTrue(shows("Could not load the journal settings: "))
    }
}
