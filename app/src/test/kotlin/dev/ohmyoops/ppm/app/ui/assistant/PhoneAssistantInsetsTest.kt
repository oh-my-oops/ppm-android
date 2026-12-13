package dev.ohmyoops.ppm.app.ui.assistant

import android.app.Application
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.ui.phone.PhoneArea
import dev.ohmyoops.ppm.app.ui.phone.PhoneNav
import dev.ohmyoops.ppm.app.ui.phone.PhoneWorkspaceAreaBody
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * On a phone the Assistant is the web's chat pane in a full-screen tab, and that pane assumes a page
 * that ends above the system bars. Without the navigation bar's and the keyboard's insets its
 * composer's bottom row sat under the gesture bar's home indicator, and the keyboard, once up,
 * covered the whole composer: an ordinary phone chat gets both from `BottomActionCard`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class PhoneAssistantInsetsTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pageView: View? = null
    private val tab = WorkspaceTab("assistant", "assistant", "PPM Assistant", null, buildJsonObject { put("projectName", "__assistant__") })

    private val routes = mapOf(
        "GET /api/assistant/cards/open" to """{"cards":[]}""",
        "GET /api/assistant/cards" to """{"cards":[]}""",
        "GET /api/assistant/waiting" to """{"total":0,"byProject":{}}""",
        "GET /api/assistant/managers" to """{"managers":[]}""",
        "GET /api/assistant/main-session" to """{"main":null}""",
        "GET /api/assistant/telegram" to """{"enabled":true,"running":true,"quietWhileInPpm":true,"chats":[]}""",
        "GET /api/assistant/settings" to """{"settings":{"default_provider":"claude"}}""",
        "GET /api/project/__assistant__/chat/providers" to "[]",
    )

    private fun show() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val line = request.method + " " + request.target
                val key = routes.keys.filter { line.startsWith(it) }.maxByOrNull { it.length }
                return key?.let { MockResponse.Builder().addHeader("Connection", "close").body("""{"ok":true,"data":${routes[it]}}""").build() }
                    ?: MockResponse.Builder().code(404).addHeader("Connection", "close").build()
            }
        }
        server.start()
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        val api = ApiClient(server.url("/"), java.util.UUID.randomUUID().toString())
        model.api = api
        val store = AssistantStore(api, storeScope)
        store.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (store.view.value.let { it.open == null || it.managers == null || it.telegram == null || it.cards == null } && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        model.assistant.use(store, emptyList())
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                Page { PhoneWorkspaceAreaBody(model = model, area = PhoneArea.ASSISTANT, tab = tab, nav = PhoneNav()) }
            }
        }
        composeRule.waitUntil(20_000) { store.view.value.let { it.open != null && it.managers != null && it.telegram != null && it.cards != null } }
        composeRule.waitForIdle()
    }

    @Composable
    private fun Page(content: @Composable () -> Unit) {
        pageView = LocalView.current
        Box(Modifier.fillMaxSize()) { content() }
    }

    /** The system puts [navigationBar] and, when it is up, [keyboard] pixels under the page. */
    private fun bars(navigationBar: Int, keyboard: Int = 0) {
        composeRule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, navigationBar))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
                .setVisible(WindowInsetsCompat.Type.ime(), keyboard > 0)
                .build()
            ViewCompat.dispatchApplyWindowInsets(pageView!!, insets)
        }
        composeRule.waitForIdle()
    }

    /** Pixels between the tab's foot and the page's foot. */
    private fun clearance(): Float {
        val tabBottom = composeRule.onNodeWithTag("assistant-tab").getUnclippedBoundsInRoot().bottom
        val pageBottom = composeRule.onRoot().getUnclippedBoundsInRoot().bottom
        return (pageBottom - tabBottom).value * composeRule.density.density
    }

    @After
    fun stop() {
        storeScope.cancel()
        server.close()
    }

    @Test
    fun `the tab ends above the gesture bar's home indicator`() {
        show()
        bars(navigationBar = 144)
        val gap = clearance()
        assertTrue("the Assistant's foot is $gap px above the page's, under the 144 px navigation bar", gap >= 144f - 1f)
    }

    @Test
    fun `the tab rides on the keyboard, so the composer stays in view while typing`() {
        show()
        bars(navigationBar = 144, keyboard = 1000)
        val gap = clearance()
        assertTrue("the Assistant's foot is $gap px above the page's, under the 1000 px keyboard", gap >= 1000f - 1f)
    }
}
