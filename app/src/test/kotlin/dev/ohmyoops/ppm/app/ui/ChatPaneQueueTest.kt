package dev.ohmyoops.ppm.app.ui

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ChatFrame
import dev.ohmyoops.ppm.protocol.ProjectInfo
import dev.ohmyoops.ppm.protocol.QueuedMessage
import dev.ohmyoops.ppm.protocol.SessionInfo
import dev.ohmyoops.ppm.protocol.SessionPhase
import dev.ohmyoops.ppm.state.DraftLocalStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The tablet's queue stack (`queued-messages-stack.tsx`): a message sent while the AI works is not
 * drawn as a bubble (the server echoes it when the AI starts on it), so the stack above the composer
 * is the only place it shows until then.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xxhdpi")
class ChatPaneQueueTest {

    private val compose = createComposeRule(StandardTestDispatcher())

    @get:Rule
    val rules: RuleChain = withComposeActivity(compose)

    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var context: Context
    private lateinit var model: AppModel
    private lateinit var api: ApiClient
    private val session = SessionInfo(id = "s-1", providerId = "claude", title = "Fix the parser")

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val data = when {
                    path.startsWith("/ws/") -> return MockResponse.Builder().code(503).build()
                    path.endsWith("/messages") -> """{"messages":[],"total":0,"hasMore":false}"""
                    else -> """{}"""
                }
                return MockResponse.Builder().code(200).body("""{"ok":true,"data":$data}""").build()
            }
        }
        server.start()
        context = ApplicationProvider.getApplicationContext<Application>()
        model = AppModel(context)
        api = ApiClient(server.url("/"), "secret")
        model.api = api
        model.selectedProject = "p"
        model.projects = listOf(ProjectInfo(name = "p", path = "/repo"))
        model.sessions = listOf(session)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun startedTab(): ChatTab = ChatTab("tab-1", session, "p", "claude").also {
        it.start(api, scope, DraftLocalStore(PrefsStore(context, "chat-pane-queue-test"), "server"))
    }

    private fun show(tab: ChatTab) {
        compose.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Box(Modifier.size(width = 800.dp, height = 700.dp)) {
                    ChatPane(model = model, tab = tab)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun feed(tab: ChatTab, frame: ChatFrame) {
        compose.runOnIdle {
            tab.controller!!.transcript.handle(frame)
            tab.controller!!.markTeamRead()
        }
        compose.waitForIdle()
    }

    @Test
    fun aMessageSentMidTurn_showsInTheQueueStack_andHasNoPriorityChip() {
        val tab = startedTab()
        show(tab)
        feed(tab, ChatFrame.PhaseChanged(SessionPhase.THINKING))
        assertTrue(compose.onAllNodesWithTag("composer-priority-chip").fetchSemanticsNodes().isEmpty())

        compose.runOnIdle { tab.draft.setTextAndPlaceCursorAtEnd("one more thing") }
        compose.onNodeWithContentDescription("Send message").performClick()
        compose.waitForIdle()
        assertEquals("", tab.draft.text.toString())
        assertTrue("queued, not drawn", tab.controller!!.state.value.items.none { it.text == "one more thing" })

        // The server's queue as it answers that send.
        feed(tab, ChatFrame.QueueState(listOf(QueuedMessage("q1", "one more thing", 0))))
        compose.onNodeWithText("1 queued · sent when the AI is ready").assertExists()
        compose.onNodeWithText("one more thing").assertExists()
        compose.onNodeWithText("Send now").assertExists()
    }

    private fun queued(tab: ChatTab, vararg messages: QueuedMessage) =
        feed(tab, ChatFrame.QueueState(messages.toList()))

    private fun edit() {
        compose.onAllNodes(hasContentDescription("Edit queued message")).onFirst().performClick()
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun openedTab(): ChatTab {
        val tab = startedTab()
        show(tab)
        feed(tab, ChatFrame.PhaseChanged(SessionPhase.THINKING))
        queued(tab, QueuedMessage("q1", "fix the tests too", 0), QueuedMessage("q2", "and the docs", 0))
        return tab
    }

    @Test
    fun editRewritesAQueuedMessageInPlace_andCancelEmptiesTheBox() {
        val tab = openedTab()

        edit()
        assertEquals("fix the tests too", tab.draft.text.toString())
        compose.onNodeWithText("Editing a queued message").assertExists()
        compose.onNodeWithText("2 queued · sent when the AI is ready").assertExists()

        compose.onNodeWithText("Cancel edit").performClick()
        compose.waitForIdle()
        assertEquals("", tab.draft.text.toString())
        assertNull(tab.queuedEdit.link)
        assertEquals(0, count("Editing a queued message"))
    }

    @Test
    fun editLeavesTypedTextAlone() {
        val tab = openedTab()
        compose.runOnIdle { tab.draft.setTextAndPlaceCursorAtEnd("half a thought") }

        edit()

        assertEquals("half a thought", tab.draft.text.toString())
        assertNull(tab.queuedEdit.link)
    }

    @Test
    fun aRefusedEditTakesItsUntouchedTextBack() {
        val tab = openedTab()
        edit()

        feed(tab, ChatFrame.QueueEditStarted("q1", "Already read"))

        assertEquals("", tab.draft.text.toString())
        assertNull(tab.queuedEdit.link)
    }

    @Test
    fun aRefusedEditKeepsChangedText_andSaysSendAddsANewMessage() {
        val tab = openedTab()
        edit()
        compose.runOnIdle { tab.draft.setTextAndPlaceCursorAtEnd("fix the tests and lint") }

        feed(tab, ChatFrame.QueueEditStarted("q1", "Already read"))

        assertEquals("fix the tests and lint", tab.draft.text.toString())
        compose.onNodeWithText("The original is already being read; Send adds this as a new message.").assertExists()
        compose.onNodeWithContentDescription("Dismiss").performClick()
        compose.waitForIdle()
        assertNull(tab.queuedEdit.link)
        assertEquals("fix the tests and lint", tab.draft.text.toString())
    }

    @Test
    fun theAisQueuedMessageCanOnlyBeRemoved() {
        val tab = startedTab()
        show(tab)
        queued(tab, QueuedMessage("q1", "from another chat", 0, from = "ai"))

        assertTrue(compose.onAllNodes(hasContentDescription("Edit queued message")).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithContentDescription("Remove queued message").assertExists()
    }

    @Test
    fun aSavedEditComesBackWithoutItsPrefix_andIsNotRetakenByItself() {
        val store = DraftLocalStore(PrefsStore(context, "chat-pane-queue-test"), "server")
        val first = openedTab()
        edit()
        compose.waitForIdle()

        val again = ChatTab("tab-1", session, "p", "claude").also { it.start(api, scope, store) }
        compose.waitUntil(5_000) { again.draft.text.isNotEmpty() }

        assertEquals("fix the tests too", first.draft.text.toString())
        assertEquals("fix the tests too", again.draft.text.toString())
        assertEquals("q1", again.queuedEdit.link?.id)
        assertEquals(false, again.queuedEdit.unanswered)
    }

    @Test
    fun aServerThatNeverAnswersGetsTheOldTakeBack() {
        val tab = openedTab()
        edit()

        compose.runOnIdle { assertEquals("q1", tab.abandonQueuedEdit()) }
        compose.waitForIdle()
        assertEquals("", tab.draft.text.toString())

        edit()
        feed(tab, ChatFrame.QueueTakenBack("q1", "fix the tests too", null))
        assertEquals("fix the tests too", tab.draft.text.toString())
        assertNull(tab.queuedEdit.link)
        assertNull(tab.controller!!.state.value.queueAnswer)
    }

    @Test
    fun aStopKeepsTheQueue_held_andTheHeaderSaysItWaitsForThePerson() {
        val tab = startedTab()
        show(tab)
        feed(tab, ChatFrame.PhaseChanged(SessionPhase.THINKING))
        feed(tab, ChatFrame.QueueState(listOf(QueuedMessage("q1", "queued before stop", 0))))
        compose.onNodeWithText("1 queued · sent when the AI is ready").assertExists()

        // Stop: the server keeps the entry, paused, and the turn ends without sending it.
        feed(tab, ChatFrame.QueueState(listOf(QueuedMessage("q1", "queued before stop", 0, paused = true))))
        feed(tab, ChatFrame.PhaseChanged(SessionPhase.IDLE))
        compose.onNodeWithText("1 held after Stop · sent only when you send them").assertExists()
        compose.onNodeWithText("queued before stop").assertExists()
        compose.onNodeWithText("Send now").assertExists()

        // A message queued after the Stop goes at its turn's end as before.
        feed(
            tab,
            ChatFrame.QueueState(listOf(QueuedMessage("q1", "queued before stop", 0, paused = true), QueuedMessage("q2", "after", 0))),
        )
        compose.onNodeWithText("2 queued · 1 held after Stop").assertExists()
    }
}
