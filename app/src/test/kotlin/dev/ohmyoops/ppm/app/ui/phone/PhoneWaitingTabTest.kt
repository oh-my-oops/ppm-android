package dev.ohmyoops.ppm.app.ui.phone

import android.app.Application
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.ui.assistant.ScriptedAssistantServer
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.LayoutStorage
import dev.ohmyoops.ppm.state.workspace.PanelLayout
import dev.ohmyoops.ppm.state.workspace.WorkspaceState
import dev.ohmyoops.ppm.state.workspace.WorkspaceStore
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.serialization.json.JsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A "Waiting on you" tab on a phone shows the Waiting screen, never "opens on a tablet". */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class PhoneWaitingTabTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private val waitingTab = WorkspaceTab("waiting", "waiting", "Waiting on you", metadata = JsonObject(emptyMap()))

    @Test
    fun `a restored Waiting tab lists the cards, goes back and answers one`() = restored(classic = false)

    @Test
    fun `a restored Waiting tab does the same with Classic Waiting on`() = restored(classic = true)

    @Test
    fun `opening Waiting brings the screen up on a phone`() {
        val model = model(classic = false)
        val (workspace, layout) = openPhoneLayout(model)
        val nav = PhoneNav(initialTabId = PhoneNav.areaTabId(PhoneArea.CHAT))
        show(model, nav, emptyList())

        composeRule.runOnIdle {
            model.assistant.openWaiting()
            // The app follows the workspace's state into `layout`; a test without a server does it here.
            layout.value = workspace.state.value
        }
        waitFor { count("waiting-row-a") == 1 }

        assertEquals("waiting", model.activeTabId)
        assertEquals(model.activeTabId, nav.currentTabId)
    }

    private fun restored(classic: Boolean) {
        val model = model(classic)
        val nav = PhoneNav(initialTabId = waitingTab.id)
        show(model, nav, listOf(waitingTab))

        waitFor { count("waiting-row-a") == 1 }
        assertEquals(1, count("waiting-screen"))
        tap("waiting-row-a")
        waitFor { count("waiting-detail") == 1 }
        tap("waiting-back")
        waitFor { count("waiting-detail") == 0 && count("waiting-row-a") == 1 }

        tap("waiting-row-a")
        composeRule.onNode(hasText("OK") and hasClickAction()).performClick()
        waitFor { "POST /api/assistant/cards/a/ok" in server.asked }
    }

    private fun model(classic: Boolean): AppModel {
        PrefsStore(ApplicationProvider.getApplicationContext<Application>()).put("onboarding.dismissed", "1")
        ScriptedAssistantServer.base(listOf(ScriptedAssistantServer.card("a", "needs_decision")))
            .forEach { (line, answer) -> server.route(line, answer) }
        val answered = ScriptedAssistantServer.card("a", "needs_decision", status = "answered")
        server.route("POST /api/assistant/cards/a/ok", """{"card":$answered,"to":"manager"}""")
        val (model, _) = server.model()
        model.selectedProject = "web"
        model.waitingPrefs.chooseClassic(classic)
        return model
    }

    /** A phone's layout of project "web", as [dev.ohmyoops.ppm.app.ui.assistant.WaitingEntryUiTest] sets one up. */
    private fun openPhoneLayout(model: AppModel): Pair<WorkspaceStore, MutableState<WorkspaceState?>> {
        val saved = mutableMapOf<String, PanelLayout>()
        val workspace = WorkspaceStore(
            storage = object : LayoutStorage {
                override fun load(project: String): PanelLayout? = saved[project]
                override fun save(project: String, layout: PanelLayout) {
                    saved[project] = layout
                }
            },
            isMobile = { true },
        )
        workspace.switchProject("web")
        AppModel::class.java.getDeclaredField("workspace").apply { isAccessible = true }.set(model, workspace)
        val layout = mutableStateOf<WorkspaceState?>(workspace.state.value)
        AppModel::class.java.getDeclaredField("layout\$delegate").apply { isAccessible = true }.set(model, layout)
        return workspace to layout
    }

    private fun show(model: AppModel, nav: PhoneNav, tabs: List<WorkspaceTab>) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneShell(
                    model = model,
                    nav = nav,
                    prefs = PrefsStore(ApplicationProvider.getApplicationContext<Application>()),
                    overrideOpenTabs = tabs.ifEmpty { null },
                )
            }
        }
    }

    private fun count(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun tap(tag: String) {
        composeRule.onNode(hasTestTag(tag), useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
    }

    private fun waitFor(what: () -> Boolean) = composeRule.waitUntil(10_000) {
        composeRule.waitForIdle()
        what()
    }
}
