package dev.ohmyoops.ppm.app.ui.phone

import android.app.Application
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.ui.assistant.AssistantLevel
import dev.ohmyoops.ppm.app.ui.assistant.assistantLevel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.kit.AppBar
import dev.ohmyoops.ppm.design.kit.AppBarAction
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.Json
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The phone chat app bar's PPM Assistant button carries the number of cards waiting on the user
 * (ppm/217), from the same count the drawer tile and the tablet rail read (`assistantWaitingCount`),
 * and nothing at 0.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
class PhoneChatAppBarAssistantBadgeTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @After
    fun stop() {
        storeScope.cancel()
        server.close()
    }

    private fun actions(waiting: Int?) = buildPhoneAppBarActions(
        activeArea = PhoneArea.CHAT,
        syntheticArea = null,
        hasRunningChat = false,
        onOpenChatHistory = {},
        onOpenAssistant = {},
        onNewChat = {},
        onNewTerminal = {},
        onRefreshGit = {},
        onBackToChat = {},
        minimal = false,
        assistantWaiting = waiting ?: 0,
    )

    @Test
    fun theAssistantAction_carriesTheWaitingCount_andNothingAtZero() {
        assertEquals(3, actions(3).single { it.label.startsWith("Open PPM Assistant") }.badgeCount)
        assertEquals(0, actions(0).single { it.label.startsWith("Open PPM Assistant") }.badgeCount)
    }

    @Test
    fun theAssistantLabel_namesTheCountOnlyWhenSomethingWaits() {
        assertEquals("Open PPM Assistant · 2 waiting", actions(2).last().label)
        assertEquals("Open PPM Assistant", actions(0).last().label)
    }

    @Test
    fun chatHistory_neverGetsTheBadge() {
        assertEquals(0, actions(5).first { it.label == "Chat history" }.badgeCount)
    }

    private fun showChat(total: Int, type: String = "chat", classic: Boolean = false): AssistantStore {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val line = request.method + " " + request.target
                val body = if (line.startsWith("GET /api/assistant/waiting")) """{"total":$total,"byProject":{"web":$total}}""" else null
                return if (body != null) {
                    MockResponse.Builder().addHeader("Connection", "close").body("""{"ok":true,"data":$body}""").build()
                } else {
                    MockResponse.Builder().code(404).addHeader("Connection", "close").build()
                }
            }
        }
        server.start()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val prefs = PrefsStore(context).apply { put("onboarding.dismissed", "1") }
        val model = AppModel(context).apply { selectedProject = "ppm" }
        val api = ApiClient(server.url("/"), java.util.UUID.randomUUID().toString())
        model.api = api
        model.waitingPrefs.chooseClassic(classic)
        val store = AssistantStore(api, storeScope)
        store.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (store.view.value.waiting.total != total && System.currentTimeMillis() < deadline) Thread.sleep(10)
        model.assistant.use(store, emptyList())
        val chatTab = WorkspaceTab(id = "chat:1", type = type, title = "Main Chat", projectId = "ppm")
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneShell(model = model, nav = PhoneNav(initialTabId = chatTab.id), prefs = prefs, overrideOpenTabs = listOf(chatTab))
            }
        }
        composeRule.waitForIdle()
        return store
    }

    private fun badges() = composeRule.onAllNodes(hasTestTag("app-bar-action-badge"), useUnmergedTree = true).fetchSemanticsNodes()

    @Test
    fun phoneShell_showsTheNumber_onTheAssistantButton_andFollowsTheStore() {
        val store = showChat(total = 3)
        composeRule.onNodeWithContentDescription("Open PPM Assistant · 3 waiting").assertIsDisplayed()
        assertEquals(1, badges().size)
        // The button is clickable, so it merges its children: with the badge's own semantics cleared the
        // number is not among the button's text, and TalkBack reads only its label ("· 3 waiting").
        composeRule.onNodeWithContentDescription("Open PPM Assistant · 3 waiting").assert(!hasText("3"))

        // A card answered: the server announces the new count.
        composeRule.runOnIdle { store.handleEvent("assistant:waiting_changed", Json.parseToJsonElement("""{"total":1,"byProject":{"web":1}}""")) }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Open PPM Assistant · 1 waiting").assertIsDisplayed()

        composeRule.runOnIdle { store.handleEvent("assistant:waiting_changed", Json.parseToJsonElement("""{"total":0,"byProject":{}}""")) }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Open PPM Assistant").assertIsDisplayed()
        assertEquals(0, badges().size)
    }

    @Test
    fun phoneShell_showsNoBadge_whenNothingWaits() {
        showChat(total = 0)
        composeRule.onNodeWithContentDescription("Open PPM Assistant").assertIsDisplayed()
        assertEquals(0, badges().size)
        assertNull(composeRule.onAllNodes(hasContentDescription("waiting", substring = true)).fetchSemanticsNodes().firstOrNull())
    }

    @Test
    fun otherScreens_haveTheAssistantButtonToo_asWebsBottomBar() {
        showChat(total = 2, type = "git-log")
        composeRule.onNodeWithContentDescription("Back to the chat").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Back to the chat").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Open PPM Assistant · 2 waiting").assertIsDisplayed()
    }

    @Test
    fun classicWaiting_keepsTheButtonOnTheChatScreenOnly() {
        showChat(total = 2, type = "git-log", classic = true)
        composeRule.onNodeWithContentDescription("Back to the chat").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Open PPM Assistant · 2 waiting").assertDoesNotExist()
    }

    @Test
    fun theLevel_isUrgentThenDecisionThenNone_asWebs() {
        assertEquals(AssistantLevel.URGENT, assistantLevel(total = 3, decisions = 2, openUrgentCards = 1))
        assertEquals(AssistantLevel.DECISION, assistantLevel(total = 3, decisions = 2, openUrgentCards = 0))
        assertEquals(AssistantLevel.NONE, assistantLevel(total = 3, decisions = 0, openUrgentCards = 1))
        assertEquals(AssistantLevel.NONE, assistantLevel(total = 0, decisions = 0, openUrgentCards = 0))
    }

    @Test
    fun aCountOver99_stillDrawsABadge() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                AppBar(
                    title = "Chat",
                    actions = listOf(AppBarAction(icon = ProductIcon.BotMessageSquare, label = "Open PPM Assistant", badgeCount = 120, onClick = {})),
                )
            }
        }
        composeRule.waitForIdle()
        assertEquals(1, badges().size)
    }
}
