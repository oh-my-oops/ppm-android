package dev.ohmyoops.ppm.app

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.StoredVoiceDraft
import dev.ohmyoops.ppm.protocol.TabCloseResult
import dev.ohmyoops.ppm.protocol.TabsRequest
import dev.ohmyoops.ppm.protocol.TabsResult
import dev.ohmyoops.ppm.protocol.VoiceSettingsView
import dev.ohmyoops.ppm.state.workspace.WorkspaceStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * `close_tabs` on this device (`answer-tab-tabs.ts`): a chat whose only unsent work is a voice
 * recording, or a new chat whose draft this app keeps as `__new__`, is skipped and stays open.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class AppTabTabsTest {
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private lateinit var model: AppModel
    private lateinit var api: ApiClient

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.url.encodedPath.startsWith("/ws/")) {
                    MockResponse.Builder().code(503).build()
                } else {
                    MockResponse.Builder().addHeader("Content-Type", "application/json").body("""{"ok":true,"data":{}}""").build()
                }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.setWindowWide(true)
        api = ApiClient(server.url("/"), "secret")
        model.api = api
        model.selectedProject = "p"
        // The workspace the app opens on connecting, opened the same way.
        AppModel::class.java.getDeclaredMethod("openWorkspace", ApiClient::class.java).apply { isAccessible = true }.invoke(model, api)
        val store = AppModel::class.java.getDeclaredField("workspace").apply { isAccessible = true }.get(model) as WorkspaceStore
        store.switchProject("p")
        idle()
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))

    /** Opens a new chat tab and returns its id and its chat. */
    private fun openChat(): Pair<String, ChatTab> {
        val before = model.layout?.panels?.values?.flatMap { it.tabs }?.map { it.id }.orEmpty().toSet()
        model.newChat()
        idle()
        val id = model.layout!!.panels.values.flatMap { it.tabs }.first { it.type == "chat" && it.id !in before }.id
        val chat = model.chatTabOf(id)
        assertNotNull("the model gives the tab its chat", chat)
        return id to chat!!
    }

    private fun close(asker: ChatTab, vararg ids: String, drafts: Set<String> = emptySet()): List<TabCloseResult> {
        val result = model.answerTabsRequest(asker, TabsRequest("r1", "close", ids.toList(), emptySet(), drafts))
        idle()
        return (result as TabsResult.Closed).results
    }

    private fun open(id: String) = model.layout?.panels?.values?.any { panel -> panel.tabs.any { it.id == id } } == true

    @Test
    fun `a chat holding only an unsent voice recording is skipped and stays open`() {
        val (askerId, asker) = openChat()
        val (voiceId, voice) = openChat()
        val (plainId, _) = openChat()
        model.voiceMessages.changed(VoiceSettingsView(enabled = true, reviewBeforeSend = true, whisperReady = true), "p")
        voice.voiceMessage.host = ChatVoiceMessage.Host(ApplicationProvider.getApplicationContext<Application>(), model.voiceMessages, {}) {}
        voice.voiceMessage.attach(api, scope) {}
        voice.voiceMessage.restore(StoredVoiceDraft("/home/u/.ppm/uploads/voice-1.wav", 12))
        assertNotNull(voice.voiceMessage.draft)
        assertTrue("no text, no file", voice.draft.text.isBlank() && voice.attachments.isEmpty())

        val results = close(asker, voiceId, plainId)
        assertEquals(TabCloseResult(voiceId, "skipped", "It has a draft message that was not sent."), results[0])
        assertEquals(TabCloseResult(plainId, "closed"), results[1])
        assertTrue("the chat with the recording stays", open(voiceId))
        assertTrue(!open(plainId))
        assertTrue(open(askerId))
    }

    @Test
    fun `a new chat whose draft this app stored as __new__ is skipped and stays open`() {
        val (_, asker) = openChat()
        val (newId, _) = openChat()
        val results = close(asker, newId, drafts = setOf("__new__"))
        assertEquals("skipped", results.single().outcome)
        assertTrue(open(newId))
    }
}
