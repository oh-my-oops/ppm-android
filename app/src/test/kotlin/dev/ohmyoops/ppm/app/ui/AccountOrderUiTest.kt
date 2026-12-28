package dev.ohmyoops.ppm.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneAccountsPage
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What the web's accounts cards say about the order chats use accounts in (ppm/326): a Claude
 * account's priority, the chats running on an account now, and "On hold until".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h844dp-xxhdpi")
class AccountOrderUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val patches = mutableListOf<String>()
    @Volatile private var priority = 5
    @Volatile private var limited = true
    @Volatile private var running = true
    @Volatile private var refusal: String? = null
    private lateinit var model: AppModel

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                if (request.method == "PATCH" && path == "/api/accounts/acc-1") {
                    val body = request.body?.utf8().orEmpty()
                    synchronized(patches) { patches += body }
                    refusal?.let { return json("""{"ok":false,"error":"$it"}""", 400) }
                    priority = Regex("\"priority\":(-?\\d+)").find(body)?.groupValues?.get(1)?.toInt() ?: priority
                    return json("""{"ok":true,"data":{}}""")
                }
                val hold = if (limited) ""","limitUntil":$FAR,"limitReason":"weekly limit reached"""" else ""
                val full = """{"utilization":1.0,"resetsAt":"2100-01-01T00:00:00Z"}"""
                val data = when (path) {
                    "/api/accounts" ->
                        """[{"id":"acc-1","label":"Work","email":"me@example.com","status":"active","priority":$priority$hold}]"""
                    "/api/accounts/usage" ->
                        """[{"accountId":"acc-1","accountLabel":"Work","accountStatus":"active","isOAuth":true,"usage":{}}]"""
                    "/api/accounts/active" -> """{"id":"acc-1"}"""
                    "/api/codex-accounts" ->
                        """{"accounts":[{"id":"cx-1","label":"Codex","type":"chatgpt","status":"active"}]}"""
                    "/api/codex-accounts/usage" -> """{"cx-1":{"weekly":$full}}"""
                    "/api/antigravity-accounts" ->
                        """{"accounts":[{"id":"ag-1","label":"Gravity","email":"g@example.com","status":"active"}]}"""
                    "/api/antigravity-accounts/usage" ->
                        """{"ag-1":{"weekly":$full,"weeklyScoped":[{"group":"Claude & GPT","utilization":1.0,"resetsAt":"2100-01-01T00:00:00Z"}]}}"""
                    "/api/accounts/running-chats" -> if (running) RUNNING else """{"items":[]}"""
                    else -> "{}"
                }
                return json("""{"ok":true,"data":$data}""")
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "t")
    }

    @After
    fun stop() = server.close()

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    private fun shown(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun said(text: String) =
        composeRule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(tag: String) = composeRule.waitUntil(5_000) {
        composeRule.waitForIdle()
        shown(tag)
    }

    private fun show(mobile: Boolean, content: @Composable () -> Unit) = composeRule.setContent {
        PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile, content = content)
    }

    private fun openPhone() {
        show(mobile = true) { PhoneAccountsPage(model = model, onBack = {}) }
        waitFor("phone-account-more-acc-1")
    }

    private fun openTablet() {
        show(mobile = false) {
            Column(Modifier.verticalScroll(rememberScrollState())) { AccountsSettingsSection(model) }
        }
    }

    private fun tap(tag: String, scroll: Boolean = true) {
        val node = composeRule.onNodeWithTag(tag)
        if (scroll) node.performScrollTo()
        node.performClick()
    }

    @Test
    fun `a phone card says its priority, why it is on hold and how many chats run on it`() {
        openPhone()
        waitFor("account-chats-chip-acc-1")
        composeRule.onNodeWithTag("account-priority-acc-1", useUnmergedTree = true).assertTextContains("Priority 5 · used first")
        composeRule.onNodeWithTag("account-hold-acc-1", useUnmergedTree = true)
            .assertTextContains("weekly limit reached. Chats skip this account until then.", substring = true)
        composeRule.onNodeWithTag("account-chats-chip-acc-1").assertContentDescriptionEquals("2 chats running on Work")
    }

    @Test
    fun `an account nothing holds or runs on shows neither`() {
        priority = 0
        limited = false
        running = false
        openPhone()
        waitFor("account-priority-acc-1")
        composeRule.onNodeWithTag("account-priority-acc-1", useUnmergedTree = true).assertTextContains("Priority 0 (default order)")
        assertEquals(false, shown("account-hold-acc-1"))
        assertEquals(false, shown("account-chats-chip-acc-1"))
    }

    @Test
    fun `saving a priority sends it, and only a whole number in range can be saved`() {
        openPhone()
        waitFor("account-priority-edit-acc-1")
        tap("account-priority-edit-acc-1")
        waitFor("account-priority-input")
        composeRule.onNodeWithTag("account-priority-save").assertIsNotEnabled()

        composeRule.onNodeWithTag("account-priority-input").performTextReplacement("101")
        composeRule.onNodeWithTag("account-priority-save").assertIsNotEnabled()
        assertEquals(true, said("Enter a whole number from -100 to 100"))

        composeRule.onNodeWithTag("account-priority-input").performTextReplacement("-7")
        composeRule.onNodeWithTag("account-priority-save").assertIsEnabled()
        tap("account-priority-save", scroll = false)

        composeRule.waitUntil(5_000) {
            composeRule.waitForIdle()
            !shown("account-priority-sheet") && said("Priority -7 · used last")
        }
        assertEquals(listOf("""{"priority":-7}"""), synchronized(patches) { patches.toList() })
    }

    @Test
    fun `a refused priority says why and keeps the sheet open`() {
        refusal = "Account is gone"
        openPhone()
        waitFor("account-priority-edit-acc-1")
        tap("account-priority-edit-acc-1")
        waitFor("account-priority-input")
        composeRule.onNodeWithTag("account-priority-input").performTextReplacement("3")
        tap("account-priority-save", scroll = false)

        composeRule.waitUntil(5_000) {
            composeRule.waitForIdle()
            said("Account is gone")
        }
        assertEquals(true, shown("account-priority-sheet"))
    }

    @Test
    fun `the chip lists the chats on the account and opens the one picked`() {
        openPhone()
        waitFor("account-chats-chip-acc-1")
        tap("account-chats-chip-acc-1")
        waitFor("account-running-chat-session-two")
        assertEquals(true, said("Running on Work · 2"))
        assertEquals(true, said("Night plan"))
        // A chat with no title goes by the start of its id.
        assertEquals(true, said("session-"))

        model.toasts.clear()
        tap("account-running-chat-s1", scroll = false)
        composeRule.waitForIdle()

        assertEquals(listOf("Project \"ghost\" is not in this PPM"), model.toasts.map { it.message.title })
    }

    @Test
    fun `phone Codex and Antigravity cards say they are on hold and what runs on them`() {
        openPhone()
        tap("phone-accounts-provider-codex", scroll = false)
        waitFor("account-hold-cx-1")
        waitFor("account-chats-chip-cx-1")
        assertEquals("priority is Claude's only", false, shown("account-priority-cx-1"))

        tap("phone-accounts-provider-antigravity", scroll = false)
        waitFor("account-hold-ag-1")
        waitFor("account-chats-chip-ag-1")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    fun `the tablet Claude card has the same three things`() {
        openTablet()
        waitFor("account-chats-chip-acc-1")
        waitFor("account-hold-acc-1")
        composeRule.onNodeWithTag("account-priority-acc-1", useUnmergedTree = true).assertTextContains("Priority 5 · used first")
        tap("account-priority-edit-acc-1")
        waitFor("account-priority-input")
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-xhdpi")
    fun `tablet Codex and Antigravity cards say they are on hold and what runs on them`() {
        openTablet()
        waitFor("accounts-tab-codex")
        tap("accounts-tab-codex", scroll = false)
        waitFor("account-hold-cx-1")
        waitFor("account-chats-chip-cx-1")

        tap("accounts-tab-antigravity", scroll = false)
        waitFor("account-hold-ag-1")
        waitFor("account-chats-chip-ag-1")
    }

    private companion object {
        /** 2100-01-01, in the seconds the server sends. */
        const val FAR = 4_102_444_800L
        const val RUNNING = """{"items":[
            {"provider":"claude","accountId":"acc-1","sessionId":"s1","project":"ghost","title":"Night plan"},
            {"provider":"claude","accountId":"acc-1","sessionId":"session-two","project":"ghost"},
            {"provider":"codex","accountId":"cx-1","sessionId":"s3","project":"ghost","title":"Fix build"},
            {"provider":"antigravity","accountId":"ag-1","sessionId":"s4","project":"ghost","title":"Draw"}
        ]}"""
    }
}
