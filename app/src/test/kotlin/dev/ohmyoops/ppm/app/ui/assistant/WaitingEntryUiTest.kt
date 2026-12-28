package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.ui.test.onNodeWithText
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import android.app.Application
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.WaitingDevicePrefs
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.assistant
import androidx.compose.runtime.mutableStateOf
import dev.ohmyoops.ppm.app.ui.AppearanceExtrasSection
import dev.ohmyoops.ppm.app.ui.CommandPalette
import dev.ohmyoops.ppm.app.ui.TabBody
import dev.ohmyoops.ppm.app.ui.phone.PhoneNav
import dev.ohmyoops.ppm.app.ui.phone.PhoneShell
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.PanelLayout
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import dev.ohmyoops.ppm.state.assistant.WaitingKind
import dev.ohmyoops.ppm.state.windows.WindowStore
import dev.ohmyoops.ppm.state.workspace.windowIdFromPanelId
import dev.ohmyoops.ppm.state.workspace.LayoutStorage
import dev.ohmyoops.ppm.state.workspace.WorkspaceStore
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PHONE = "w400dp-h860dp-xxhdpi"

/** Every way into the new Waiting screen, and the switch that keeps the old one (ppm/326 batch 2). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h900dp-xhdpi")
class WaitingEntryUiTest {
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

    private class Setup(val model: AppModel, val assistant: AssistantStore, val workspace: WorkspaceStore) {
        fun tabs(type: String) = workspace.state.value.panels.values.flatMap { it.tabs }.filter { it.type == type }
        fun waiting(): WorkspaceTab? = tabs("waiting").singleOrNull()
        fun meta(key: String) = waiting()?.metadata?.get(key)?.jsonPrimitive?.contentOrNull
    }

    private fun card(id: String, kind: String) = ScriptedAssistantServer.card(id, kind)

    private fun setup(wide: Boolean, classic: Boolean = false, managerWaiting: Int = 0): Setup {
        val open = listOf(card("d1", "decision"), card("r1", "done"))
        for ((key, value) in ScriptedAssistantServer.base(open)) server.route(key, value)
        server.route("GET /api/assistant/managers") {
            """{"managers":[{"projectName":"web","projectPath":"/w","sessionId":"m1","providerId":"claude","phase":"idle","waiting":$managerWaiting}]}"""
        }
        val (model, assistant) = server.model()
        val saved = mutableMapOf<String, PanelLayout>()
        val windows = if (wide) WindowStore(Values(), "windows") else null
        val workspace = WorkspaceStore(
            storage = object : LayoutStorage {
                override fun load(project: String): PanelLayout? = saved[project]
                override fun save(project: String, layout: PanelLayout) {
                    saved[project] = layout
                }
            },
            isMobile = { !wide },
            windows = windows,
        )
        workspace.switchProject("web")
        model.selectedProject = "web"
        AppModel::class.java.getDeclaredField("workspace").apply { isAccessible = true }.set(model, workspace)
        AppModel::class.java.getDeclaredField("windows\$delegate").apply { isAccessible = true }.set(model, mutableStateOf(windows))
        model.setWindowWide(wide)
        model.waitingPrefs.chooseClassic(classic)
        return Setup(model, assistant, workspace)
    }

    private fun show(mobile: Boolean, content: @Composable () -> Unit) {
        composeRule.setContent { PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { content() } }
        composeRule.waitForIdle()
    }

    private fun has(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun hasWords(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true)
        .fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(condition: () -> Boolean) = composeRule.waitUntil(10_000) {
        composeRule.waitForIdle()
        condition()
    }

    private fun tap(tag: String) {
        composeRule.onNode(hasTestTag(tag), useUnmergedTree = false).performClick()
        composeRule.waitForIdle()
    }

    private fun tapDescription(start: String) {
        composeRule.onNode(hasContentDescription(start, substring = true)).performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun classicIsOffUntilChosen_andStaysOnThisDevice() {
        val values = Values()
        assertEquals(false, WaitingDevicePrefs(values).classic)
        WaitingDevicePrefs(values).chooseClassic(true)
        assertEquals(true, WaitingDevicePrefs(values).classic)
    }

    @Test
    fun firstRunStartsSeenAtNow_andOpeningNeverFallsBehindTheNewestCard() {
        val setup = setup(wide = false)
        val cards = setup.assistant.view.value.open.orEmpty()
        assertEquals(2, cards.size)
        val values = Values()
        assertEquals(500L, WaitingDevicePrefs(values) { 500L }.seenAt)
        assertEquals(500L, WaitingDevicePrefs(values) { 900L }.seenAt)
        WaitingDevicePrefs(values) { 600L }.markWaitingSeen(cards)
        assertEquals(1000L, WaitingDevicePrefs(values) { 1L }.seenAt)
    }

    @Test
    fun openWaiting_opensOneTabWithTheFilter_andAppliesItAgain() {
        val setup = setup(wide = false)

        setup.model.assistant.openWaiting(project = "web", kind = WaitingKind.from("decisions"), card = "d1")

        assertEquals("waiting", setup.waiting()?.id)
        assertEquals("Waiting on you", setup.waiting()?.title)
        assertEquals("web", setup.meta("waitingProject"))
        assertEquals("decisions", setup.meta("waitingKind"))
        assertEquals("d1", setup.meta("waitingCard"))
        assertEquals("waiting", setup.model.phoneTabVisit?.tabId)
        val first = setup.meta("waitingRequest")
        assertNotNull(first)

        setup.model.assistant.openWaiting(kind = WaitingKind.from("reports"))

        assertEquals(1, setup.tabs("waiting").size)
        assertNull(setup.meta("waitingProject"))
        assertEquals("reports", setup.meta("waitingKind"))
        assertNull(setup.meta("waitingCard"))
        assertNotEquals(first, setup.meta("waitingRequest"))
        assertTrue(setup.model.waitingPrefs.seenAt >= 1000L)
    }

    @Test
    fun openWaiting_onATabletOpensAWindow() {
        val setup = setup(wide = true)

        setup.model.assistant.openWaiting()
        setup.model.assistant.openWaiting()

        assertEquals(1, setup.tabs("waiting").size)
        val panel = setup.workspace.state.value.panelOf("waiting")?.id.orEmpty()
        assertNotNull("expected a window panel, was $panel", windowIdFromPanelId(panel))
    }

    @Test
    fun theAssistantsOpenWaitingAnswersTheTabAndProject() {
        val setup = setup(wide = false)

        val answer = setup.model.assistant.openWaitingFor(buildJsonObject { put("project", "web"); put("kind", "rules") })

        assertEquals(JsonPrimitive("waiting"), answer["tabId"])
        assertEquals(JsonPrimitive("web"), answer["project"])
        assertEquals("rules", setup.meta("waitingKind"))
    }

    @Test
    fun aWaitingTabShowsTheWaitingScreen() {
        val setup = setup(wide = false, classic = true) // a synced tab is drawn whatever this device chose
        show(mobile = true) { TabBody(setup.model, WorkspaceTab("waiting", "waiting", "Waiting on you")) }
        waitFor { has("waiting-screen") }
    }

    @Test
    fun assistantWithNoChat_showsOnlyTheChip_whichOpensWaiting() {
        val setup = setup(wide = false)
        show(mobile = true) { AssistantTabBody(setup.model, WorkspaceTab("assistant", "assistant", "PPM Assistant")) }
        waitFor { has("assistant-waiting-chip") }
        assertTrue(!has("assistant-waiting-list"))

        tap("assistant-waiting-chip")

        assertNotNull(setup.waiting())
        assertNull(setup.meta("waitingProject"))
    }

    @Test
    fun assistantInClassic_keepsItsList() {
        val setup = setup(wide = false, classic = true)
        show(mobile = true) { AssistantTabBody(setup.model, WorkspaceTab("assistant", "assistant", "PPM Assistant")) }
        waitFor { has("assistant-waiting-list") }
        assertTrue(!has("assistant-waiting-chip"))
        assertNull(setup.waiting())
    }

    @Test
    fun aManagersBadgeOpensWaitingOnThatProject() {
        val setup = setup(wide = false, managerWaiting = 2)
        show(mobile = true) { AssistantTabBody(setup.model, WorkspaceTab("assistant", "assistant", "PPM Assistant")) }
        waitFor { composeRule.onAllNodes(hasContentDescription("from web waiting on you", substring = true)).fetchSemanticsNodes().isNotEmpty() }

        tapDescription("from web waiting on you")

        assertEquals("web", setup.meta("waitingProject"))
    }

    private fun showPhoneChat(setup: Setup) {
        val prefs = PrefsStore(ApplicationProvider.getApplicationContext<Application>()).apply { put("onboarding.dismissed", "1") }
        val chat = WorkspaceTab(id = "chat:1", type = "chat", title = "Main Chat", projectId = "web")
        show(mobile = true) {
            PhoneShell(model = setup.model, nav = PhoneNav(initialTabId = chat.id), prefs = prefs, overrideOpenTabs = listOf(chat))
        }
    }

    @Test
    @Config(qualifiers = PHONE)
    fun thePhonesAssistantButtonShowsTheBreakdown_andARowOpensThatFilter() {
        val setup = setup(wide = false)
        showPhoneChat(setup)

        tapDescription("Open PPM Assistant")
        waitFor { has("waiting-entry-sheet") }
        assertNull(setup.waiting())

        tap("waiting-entry-decisions")

        assertEquals("decisions", setup.meta("waitingKind"))
        assertTrue(!has("waiting-entry-sheet"))
    }

    @Test
    @Config(qualifiers = PHONE)
    fun theBreakdownAlsoOpensTheAssistant() {
        val setup = setup(wide = false)
        showPhoneChat(setup)

        tapDescription("Open PPM Assistant")
        waitFor { has("waiting-entry-sheet") }
        tap("waiting-entry-assistant")

        assertEquals(1, setup.tabs("assistant").size)
        assertNull(setup.waiting())
    }

    @Test
    @Config(qualifiers = PHONE)
    fun inClassicTheAssistantButtonOpensTheAssistantAtOnce() {
        val setup = setup(wide = false, classic = true)
        showPhoneChat(setup)

        tapDescription("Open PPM Assistant")

        assertTrue(!has("waiting-entry-sheet"))
        assertEquals(1, setup.tabs("assistant").size)
    }

    @Test
    fun thePaletteOffersWaiting() {
        val setup = setup(wide = false)
        show(mobile = false) { CommandPalette(setup.model, "Waiting on", {}) }
        waitFor { hasWords("Waiting on you") }
    }

    @Test
    fun thePaletteOpensWithChatThenWaitingThenAssistant() {
        val setup = setup(wide = false)
        show(mobile = false) { CommandPalette(setup.model, "", {}) }
        waitFor { hasWords("Waiting on you") && hasWords("PPM Assistant") }
        fun top(label: String) =
            composeRule.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        assertTrue(top("New AI Chat") < top("Waiting on you"))
        assertTrue(top("Waiting on you") < top("PPM Assistant"))
        assertTrue(top("PPM Assistant") < top("New File"))
    }

    @Test
    fun thePaletteInClassicDoesNot() {
        val setup = setup(wide = false, classic = true)
        show(mobile = false) { CommandPalette(setup.model, "PPM Assist", {}) }
        waitFor { hasWords("PPM Assistant") }
        assertTrue(!hasWords("Waiting on you"))
    }

    @Test
    fun appearanceHasTheClassicWaitingSwitch() {
        val setup = setup(wide = false)
        show(mobile = false) {
            Column(Modifier.verticalScroll(rememberScrollState())) { AppearanceExtrasSection(setup.model) }
        }

        composeRule.onNode(hasTestTag("settings-classic-waiting")).performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue(setup.model.waitingPrefs.classic)
    }
}
