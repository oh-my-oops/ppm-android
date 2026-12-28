package dev.ohmyoops.ppm.app.ui

import android.app.Application
import android.content.ClipboardManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import java.util.concurrent.CopyOnWriteArrayList
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings → API Proxy against a fake server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ProxySettingsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private lateinit var model: AppModel

    /** "METHOD path body" of every write. */
    private val writes = CopyOnWriteArrayList<String>()

    @Volatile private var hasSwitch = true

    @Volatile private var refuse = false

    @Volatile private var refuseReveal = false

    @Volatile private var hasKey = true

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                if (request.method != "GET") writes += "${request.method} $path ${request.body?.utf8().orEmpty()}"
                if (refuse && request.method != "GET") return json("""{"ok":false,"error":"enabled must be a boolean"}""", 400)
                val switch = if (hasSwitch) ""","oauthToolPassthrough":false""" else ""
                return if (path.endsWith("/oauth-tool-passthrough")) {
                    json("""{"ok":true,"data":{"oauthToolPassthrough":true}}""")
                } else {
                    // As the server does: the whole key only for ?reveal=1, its first characters otherwise.
                    val reveal = request.url.queryParameter("reveal") == "1"
                    if (reveal && refuseReveal) return json("""{"ok":false,"error":"no reveal"}""", 500)
                    val key = if (!hasKey) "" else if (reveal) "ppm-full-key" else "ppm-..."
                    json(
                        """{"ok":true,"data":{"enabled":true,"authKey":"$key","authKeyRevealed":$reveal,""" +
                            """"requestCount":3,"localEndpoint":"http://localhost:8080/proxy/v1/messages",""" +
                            """"localOpenAiEndpoint":"http://localhost:8080/proxy/v1/chat/completions",""" +
                            """"tunnelUrl":"https://ppm.example.com",""" +
                            """"proxyEndpoint":"https://ppm.example.com/proxy/v1/messages",""" +
                            """"openAiEndpoint":"https://ppm.example.com/proxy/v1/chat/completions"$switch}}""",
                    )
                }
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "t")
    }

    @After
    fun stop() = server.close()

    private fun json(body: String, code: Int = 200): MockResponse =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun show(mobile: Boolean) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { ProxySettingsSection(model) }
            }
        }
    }

    private fun shown(tag: String) = composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    private fun passThrough(mobile: Boolean) {
        show(mobile)
        composeRule.waitUntil(5_000) { shown("proxy-tool-passthrough") }
        composeRule.onNodeWithTag("proxy-tool-passthrough").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { writes.size == 1 }
        assertEquals("""PUT /api/settings/proxy/oauth-tool-passthrough {"enabled":true}""", writes.single())
        composeRule.waitUntil(5_000) { !shown("proxy-saving") }
        // The switch took the answer: the next press turns it off again.
        composeRule.onNodeWithTag("proxy-tool-passthrough").performClick()
        composeRule.waitUntil(5_000) { writes.size == 2 }
        assertEquals("""PUT /api/settings/proxy/oauth-tool-passthrough {"enabled":false}""", writes[1])
    }

    @Test
    fun `the tool passthrough switch is saved on its own route (phone)`() = passThrough(mobile = true)

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    fun `the tool passthrough switch is saved on its own route (tablet)`() = passThrough(mobile = false)

    @Test
    fun `a server without the switch shows none`() {
        hasSwitch = false
        show(mobile = true)
        composeRule.waitUntil(5_000) { shown("proxy-auth-key") && shown("proxy-enable-toggle") }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("proxy-tool-passthrough").assertDoesNotExist()
    }

    @Test
    fun `a refused save is shown and the switch stays off`() {
        refuse = true
        show(mobile = true)
        composeRule.waitUntil(5_000) { shown("proxy-tool-passthrough") }
        composeRule.onNodeWithTag("proxy-tool-passthrough").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { shown("proxy-error") }
        composeRule.waitForIdle()
        // Still off: the next press asks for on again.
        composeRule.onNodeWithTag("proxy-tool-passthrough").performClick()
        composeRule.waitUntil(5_000) { writes.size == 2 }
        assertEquals(writes[0], writes[1])
    }

    private val clipboard: String?
        get() = ApplicationProvider.getApplicationContext<Application>()
            .getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.text?.toString()

    private fun press(tag: String) {
        composeRule.waitUntil(5_000) { shown(tag) }
        composeRule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    @Test
    fun `Copy Key copies the whole key, not the masked one`() {
        show(mobile = true)
        press("proxy-copy-key")
        composeRule.waitUntil(5_000) { clipboard != null }
        assertEquals("ppm-full-key", clipboard)
    }

    private fun copiedEnv(): String? {
        val before = clipboard
        press("proxy-copy-env")
        composeRule.waitUntil(5_000) { clipboard != before }
        return clipboard
    }

    private fun anthropicEnv(base: String) =
        "export ANTHROPIC_BASE_URL=\"$base\"\nexport ANTHROPIC_API_KEY=\"ppm-full-key\""

    private fun openAiEnv(base: String) =
        "export OPENAI_BASE_URL=\"$base\"\nexport OPENAI_API_KEY=\"ppm-full-key\""

    /** The SDKs append their own path, so the snippet carries the base and the screen keeps the endpoint. */
    @Test
    fun `Copy Env Snippet carries the whole key and the base URL the SDKs expect`() {
        show(mobile = true)
        composeRule.waitUntil(5_000) { shown("proxy-copy-key") }
        assertEquals(anthropicEnv("http://localhost:8080/proxy"), copiedEnv())
        composeRule.onNodeWithTag("proxy-endpoint-url").assertTextEquals("http://localhost:8080/proxy/v1/messages")
        press("proxy-provider-openai")
        assertEquals(openAiEnv("http://localhost:8080/proxy/v1"), copiedEnv())
        composeRule.onNodeWithText("Local URL").performScrollTo().performClick()
        assertEquals(openAiEnv("https://ppm.example.com/proxy/v1"), copiedEnv())
        press("proxy-provider-anthropic")
        assertEquals(anthropicEnv("https://ppm.example.com/proxy"), copiedEnv())
        composeRule.onNodeWithTag("proxy-endpoint-url").assertTextEquals("https://ppm.example.com/proxy/v1/messages")
    }

    @Test
    fun `without a key there is no env snippet to copy`() {
        hasKey = false
        show(mobile = true)
        composeRule.waitUntil(5_000) { shown("proxy-tool-passthrough") }
        composeRule.onNodeWithTag("proxy-copy-env").assertDoesNotExist()
        composeRule.onNodeWithTag("proxy-endpoint-url").assertExists()
    }

    @Test
    fun `a refused Enable is shown and the switch goes back`() {
        refuse = true
        show(mobile = true)
        composeRule.waitUntil(5_000) { shown("proxy-tool-passthrough") }
        press("proxy-enable-toggle")
        composeRule.waitUntil(5_000) { shown("proxy-error") }
        composeRule.waitForIdle()
        press("proxy-enable-toggle")
        composeRule.waitUntil(5_000) { writes.size == 2 }
        assertEquals(writes[0], writes[1])
    }

    @Test
    fun `a refused Generate Key is shown`() {
        refuse = true
        show(mobile = true)
        composeRule.waitUntil(5_000) { shown("proxy-tool-passthrough") }
        press("proxy-generate-key")
        composeRule.waitUntil(5_000) { shown("proxy-error") }
    }

    @Test
    fun `Show Key reveals it, and a later save keeps it whole`() {
        show(mobile = true)
        composeRule.waitUntil(5_000) { shown("proxy-show-key") }
        composeRule.onNodeWithTag("proxy-auth-key").assertTextEquals("ppm-...")
        press("proxy-show-key")
        composeRule.waitUntil(5_000) { !shown("proxy-show-key") }
        composeRule.onNodeWithTag("proxy-auth-key").assertTextEquals("ppm-full-key")
        press("proxy-enable-toggle")
        composeRule.waitUntil(5_000) { writes.size == 1 }
        composeRule.waitForIdle()
        Thread.sleep(300)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("proxy-auth-key").assertTextEquals("ppm-full-key")
    }

    @Test
    fun `a key that cannot be revealed is not copied`() {
        refuseReveal = true
        show(mobile = true)
        press("proxy-copy-key")
        composeRule.waitUntil(5_000) { shown("proxy-error") }
        assertNull(clipboard)
    }
}
