package dev.ohmyoops.ppm.app.ui.assistant

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.ui.phone.PhoneNav
import dev.ohmyoops.ppm.app.ui.phone.PhoneShell
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.protocol.ProjectInfo
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.state.workspace.LayoutStorage
import dev.ohmyoops.ppm.state.workspace.NewTab
import dev.ohmyoops.ppm.state.workspace.PanelLayout
import dev.ohmyoops.ppm.state.workspace.SavedLayout
import dev.ohmyoops.ppm.state.workspace.WorkspaceCache
import dev.ohmyoops.ppm.state.workspace.WorkspaceRemote
import dev.ohmyoops.ppm.state.workspace.WorkspaceState
import dev.ohmyoops.ppm.state.workspace.WorkspaceStore
import java.time.Duration
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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

/** ppm/328: "Open chat" on an Assistant card, on a phone, standing on the Assistant tab. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h900dp-xxhdpi")
class CardOpenChatPhoneTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private class Values : KeyValueStore {
        private val values = mutableMapOf<String, String>()
        override fun get(key: String) = values[key]
        override fun put(key: String, value: String?) {
            if (value == null) values.remove(key) else values[key] = value
        }
    }

    /** The layout read of a project this phone has not opened yet; it answers when the test says so. */
    private class Layouts : WorkspaceRemote {
        val answer = CompletableDeferred<SavedLayout?>()
        override suspend fun get(project: String): SavedLayout? = if (project == "web") null else answer.await()
        override suspend fun put(project: String, layout: JsonObject): String? = null
    }

    private class Phone(val model: AppModel, val workspace: WorkspaceStore, val nav: PhoneNav, val layouts: Layouts) {
        var mobile = true

        fun tabs() = model.openTabs.map { it.first }

        fun chatTab(sessionId: String) = tabs().firstOrNull {
            it.type == "chat" && (it.metadata["sessionId"] as? JsonPrimitive)?.content == sessionId
        }
    }

    private fun phone(project: String = "web", payload: String = "{}", windowPanels: String? = null, arrange: (WorkspaceStore) -> Unit = {}): Phone {
        val working = ""","openChat":{"sessionId":"w1","providerId":"claude","title":"Builder","via":"chat"}"""
        val card = ScriptedAssistantServer.card("d1", "needs_decision", extra = working, payload = payload, project = project)
        for ((key, value) in ScriptedAssistantServer.base(listOf(card))) server.route(key, value)
        val (model, _) = server.model()
        val saved = mutableMapOf<String, PanelLayout>()
        var mobile = false
        val workspace = WorkspaceStore(
            storage = object : LayoutStorage {
                override fun loadWindowPanels(): String? = windowPanels
                override fun load(project: String): PanelLayout? = saved[project]
                override fun save(project: String, layout: PanelLayout) {
                    saved[project] = layout
                }
            },
            isMobile = { mobile },
        )
        workspace.switchProject("web")
        model.selectedProject = "web"
        model.projects = listOf(ProjectInfo(name = "web", path = "/w"), ProjectInfo(name = "other", path = "/o"))
        model.waitingPrefs.chooseClassic(true)
        set(model, "workspace", workspace)
        val layouts = Layouts()
        set(model, "workspaceCache", WorkspaceCache(Values(), "t:", layouts, CoroutineScope(Dispatchers.Main)))
        @Suppress("UNCHECKED_CAST")
        val layout = AppModel::class.java.getDeclaredField("layout\$delegate").apply { isAccessible = true }
            .get(model) as MutableState<WorkspaceState?>
        CoroutineScope(Dispatchers.Main).launch { workspace.state.collect { layout.value = it } }
        arrange(workspace)
        val assistantTab = workspace.openTab(NewTab(type = "assistant", title = "PPM Assistant", projectId = "web"))
        workspace.setActiveTab(assistantTab)
        mobile = true
        model.setWindowWide(false)
        shadowOf(Looper.getMainLooper()).idle()
        val nav = PhoneNav(initialTabId = assistantTab)
        val prefs = PrefsStore(ApplicationProvider.getApplicationContext<Application>()).apply { put("onboarding.dismissed", "1") }
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { PhoneShell(model = model, nav = nav, prefs = prefs) }
        }
        return Phone(model, workspace, nav, layouts)
    }

    private fun set(model: AppModel, field: String, value: Any) {
        AppModel::class.java.getDeclaredField(field).apply { isAccessible = true }.set(model, value)
    }

    private fun waitFor(what: () -> Boolean) = composeRule.waitUntil(5_000) {
        composeRule.waitForIdle()
        what()
    }

    private fun tapWorkingLine() {
        waitFor { composeRule.onAllNodesWithTag("assistant-card-open-working-chat").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onAllNodesWithTag("assistant-card-open-working-chat").onFirst().performScrollTo().performClick()
    }

    private fun tapCardButton() {
        waitFor { composeRule.onAllNodes(hasText("Open chat", ignoreCase = true)).fetchSemanticsNodes().isNotEmpty() }
        val buttons = composeRule.onAllNodes(hasText("Open chat", ignoreCase = true))
        buttons[buttons.fetchSemanticsNodes().lastIndex].performScrollTo().performClick()
    }

    private fun assertShows(phone: Phone, sessionId: String) {
        composeRule.waitForIdle()
        val tab = phone.chatTab(sessionId)
        assertTrue("a tab for $sessionId is open: ${phone.tabs().map { it.id }}", tab != null)
        assertEquals("the phone shows it", tab!!.id, phone.nav.currentTabId)
    }

    private fun notices(phone: Phone) = phone.model.toasts.filter { !it.dismissed }.map { it.message }

    private fun passTime(seconds: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
        composeRule.waitForIdle()
    }

    @Test
    fun `the card button moves the phone to the chat`() {
        val phone = phone()
        tapCardButton()
        assertShows(phone, "m1")
        assertEquals(emptyList<String>(), notices(phone).map { it.title })
    }

    @Test
    fun `the Working on button moves the phone to the chat`() {
        val phone = phone()
        tapWorkingLine()
        assertShows(phone, "w1")
    }

    @Test
    fun `a chat already open in a second panel is moved to`() {
        val phone = phone { workspace ->
            val meta = kotlinx.serialization.json.buildJsonObject {
                put("sessionId", JsonPrimitive("m1"))
                put("projectName", JsonPrimitive("web"))
                put("providerId", JsonPrimitive("claude"))
            }
            workspace.openTab(NewTab(type = "terminal", title = "Terminal", projectId = "web"))
            val chat = workspace.openTab(NewTab(type = "chat", title = "Main", projectId = "web", metadata = meta))
            val source = workspace.state.value.focusedPanelId
            workspace.splitPanel(dev.ohmyoops.ppm.state.workspace.SplitDirection.Right, chat, source)
            assertEquals(2, workspace.state.value.gridPanelIds.size)
        }
        tapCardButton()
        assertShows(phone, "m1")
        assertEquals("no second copy", 1, phone.tabs().count { it.type == "chat" })
    }

    @Test
    fun `a chat left in the dock of a computer's layout is shown`() {
        val phone = phone { workspace -> dockTheChat(workspace) }
        tapCardButton()
        assertShows(phone, "m1")
    }

    @Test
    fun `a chat in a dock that is open is shown`() {
        val phone = phone { workspace ->
            dockTheChat(workspace)
            workspace.setDockVisible(true)
        }
        tapCardButton()
        assertShows(phone, "m1")
    }

    @Test
    fun `a chat left in a floating window of a computer's layout is shown`() {
        val window = """{"window:x":{"id":"window:x","activeTabId":"chat:claude/m1","tabHistory":[],"tabs":[
            {"id":"chat:claude/m1","type":"chat","title":"Main","projectId":"web","closable":true,
             "metadata":{"sessionId":"m1","projectName":"web","providerId":"claude"}}]}}"""
        val phone = phone(windowPanels = window)
        tapCardButton()
        assertShows(phone, "m1")
    }

    private fun dockTheChat(workspace: WorkspaceStore) {
        val meta = kotlinx.serialization.json.buildJsonObject {
            put("sessionId", JsonPrimitive("m1"))
            put("projectName", JsonPrimitive("web"))
            put("providerId", JsonPrimitive("claude"))
        }
        workspace.openTab(NewTab(type = "terminal", title = "Terminal", projectId = "web"))
        val chat = workspace.openTab(NewTab(type = "chat", title = "Main", projectId = "web", metadata = meta))
        workspace.moveTab(chat, workspace.state.value.focusedPanelId, dev.ohmyoops.ppm.state.workspace.DOCK_PANEL_ID)
    }

    @Test
    fun `another project whose tabs are slow to load says so, then shows the chat`() {
        val phone = phone(project = "other")
        tapCardButton()
        composeRule.waitForIdle()
        assertTrue("says it is opening: ${notices(phone).map { it.title }}", notices(phone).any { it.title.startsWith("Opening") })
        phone.layouts.answer.complete(null)
        waitFor { phone.chatTab("m1")?.id == phone.nav.currentTabId }
        assertShows(phone, "m1")
        assertEquals(emptyList<String>(), notices(phone).map { it.title })
    }

    @Test
    fun `a layout read that hangs gives the reason and a way to try again`() {
        val phone = phone(project = "other")
        tapCardButton()
        passTime(11)
        val stuck = notices(phone).singleOrNull { it.action?.label == "Try again" }
        assertTrue("reason and retry: ${notices(phone).map { it.title }}", stuck?.description != null)
        phone.layouts.answer.complete(null)
        stuck!!.action!!.run()
        waitFor { phone.chatTab("m1")?.id == phone.nav.currentTabId }
        assertShows(phone, "m1")
        assertEquals(emptyList<String>(), notices(phone).map { it.title })
    }

    @Test
    fun `a Design chat's card moves the phone to its design`() {
        val phone = phone(payload = """{"design":{"slug":"landing"}}""")
        tapCardButton()
        composeRule.waitForIdle()
        assertEquals("the phone shows it", "design:landing", phone.nav.currentTabId)
    }
}
