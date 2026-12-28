package dev.ohmyoops.ppm.app.ui.phone

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.vector
import dev.ohmyoops.ppm.protocol.ServerInfo
import dev.ohmyoops.ppm.state.workspace.LayoutStorage
import dev.ohmyoops.ppm.state.workspace.PanelLayout
import dev.ohmyoops.ppm.state.workspace.WorkspaceStore
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The phone chat screen's top-right app-bar button opens the PPM Assistant instead of Terminal
 * (ppm/197), using the same icon and minimal-mode gate as the drawer tile while keeping Terminal
 * reachable from the drawer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
class PhoneChatAppBarAssistantTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test
    fun chatAppBarActions_containsAssistantActionWithMatchingIcon_notOpenTerminal() {
        var assistantClicks = 0
        val actions = buildPhoneAppBarActions(
            activeArea = PhoneArea.CHAT,
            syntheticArea = null,
            hasRunningChat = false,
            onOpenChatHistory = {},
            onOpenAssistant = { assistantClicks++ },
            onNewChat = {},
            onNewTerminal = {},
            onRefreshGit = {},
            onBackToChat = {},
            minimal = false,
        )

        val labels = actions.map { it.label }
        assertEquals(listOf("Chat history", "Open PPM Assistant"), labels)
        assertFalse("Expected no 'Open terminal' action", labels.contains("Open terminal"))

        val assistantAction = actions[1]
        assertEquals(ProductIcon.BotMessageSquare.vector, assistantAction.icon)
        assistantAction.onClick()
        assertEquals(1, assistantClicks)
    }

    @Test
    fun chatAppBarActions_inMinimalMode_hidesAssistantActionWhenUnavailable() {
        assertFalse(PhoneArea.isAvailable(PhoneArea.ASSISTANT, minimal = true))
        val actions = buildPhoneAppBarActions(
            activeArea = PhoneArea.CHAT,
            syntheticArea = null,
            hasRunningChat = false,
            onOpenChatHistory = {},
            onOpenAssistant = {},
            onNewChat = {},
            onNewTerminal = {},
            onRefreshGit = {},
            onBackToChat = {},
            minimal = true,
        )

        assertEquals(listOf("Chat history"), actions.map { it.label })
    }

    @Test
    fun phoneShellChatScreen_showsAssistantButtonAndOpensAssistant_whileTerminalStaysInDrawer() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = PrefsStore(context).apply { put("onboarding.dismissed", "1") }
        val model = AppModel(context).apply { selectedProject = "ppm" }
        // With the Waiting screen on, this button opens its sheet first (WaitingEntryUiTest).
        model.waitingPrefs.chooseClassic(true)
        val saved = mutableMapOf<String, PanelLayout>()
        val store = WorkspaceStore(
            storage = object : LayoutStorage {
                override fun load(project: String): PanelLayout? = saved[project]
                override fun save(project: String, layout: PanelLayout) {
                    saved[project] = layout
                }
            },
            isMobile = { true },
        )
        store.switchProject("ppm")
        AppModel::class.java.getDeclaredField("workspace").apply { isAccessible = true }.set(model, store)

        val chatTab = WorkspaceTab(id = "chat:1", type = "chat", title = "Main Chat", projectId = "ppm")
        val nav = PhoneNav(initialTabId = chatTab.id)

        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneShell(
                    model = model,
                    nav = nav,
                    prefs = prefs,
                    overrideOpenTabs = listOf(chatTab),
                )
            }
        }
        composeRule.waitForIdle()

        // Chat app bar offers PPM Assistant, not Open terminal.
        composeRule.onNodeWithContentDescription("Open PPM Assistant").assertExists()
        assertEquals(0, composeRule.onAllNodesWithContentDescription("Open terminal").fetchSemanticsNodes().size)

        // Tapping the button opens the Assistant tab via model.openAssistant().
        composeRule.onNodeWithContentDescription("Open PPM Assistant").performClick()
        composeRule.waitForIdle()
        val assistantTab = store.state.value.mergedTabs.firstOrNull { it.first.type == "assistant" }?.first
        assertNotNull("Expected tapping 'Open PPM Assistant' to open an assistant tab", assistantTab)
        assertEquals(assistantTab!!.id, model.phoneTabVisit?.tabId)

        // Terminal remains reachable from the navigation drawer.
        composeRule.runOnIdle { nav.openDrawer() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText(PhoneArea.TERMINAL.title, useUnmergedTree = true).assertExists()
    }

    @Test
    fun phoneShellChatScreen_inMinimalMode_hidesAssistantAppBarButton() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = PrefsStore(context).apply { put("onboarding.dismissed", "1") }
        val model = AppModel(context).apply {
            selectedProject = "ppm"
            info = ServerInfo(version = "1", deviceName = null, tunnelActive = false, minimalMode = true)
        }
        val chatTab = WorkspaceTab(id = "chat:1", type = "chat", title = "Main Chat", projectId = "ppm")
        val nav = PhoneNav(initialTabId = chatTab.id)

        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneShell(
                    model = model,
                    nav = nav,
                    prefs = prefs,
                    overrideOpenTabs = listOf(chatTab),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithContentDescription("Chat history").assertExists()
        assertTrue(composeRule.onAllNodesWithContentDescription("Open PPM Assistant").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithContentDescription("Open terminal").fetchSemanticsNodes().isEmpty())
    }
}
