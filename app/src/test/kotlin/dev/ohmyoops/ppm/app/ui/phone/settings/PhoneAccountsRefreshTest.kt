package dev.ohmyoops.ppm.app.ui.phone.settings

import android.app.Application
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * The refresh button of the phone's Accounts page (ppm/124). The web's ppm/51 made it read Anthropic (`?refresh=1`),
 * spin until the numbers land and stay off meanwhile; the app's button read the stored numbers and showed nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h844dp-xxhdpi")
class PhoneAccountsRefreshTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val usageQueries = mutableListOf<String?>()
    /** How long the server takes over a refresh, as a real sweep does. */
    @Volatile private var refreshDelayMs = 0L
    private lateinit var model: AppModel

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                val builder = MockResponse.Builder().code(200).addHeader("Content-Type", "application/json")
                val body = when (path) {
                    "/api/accounts" -> """{"ok":true,"data":[{"id":"acc-1","label":"Work","email":"me@example.com","status":"active"}]}"""
                    "/api/accounts/usage" -> {
                        val refresh = request.url.queryParameter("refresh")
                        synchronized(usageQueries) { usageQueries += refresh }
                        if (refresh != null) builder.headersDelay(refreshDelayMs, TimeUnit.MILLISECONDS)
                        """{"ok":true,"data":[{"accountId":"acc-1","accountLabel":"Work","accountStatus":"active","isOAuth":true,"usage":{}}]}"""
                    }
                    "/api/accounts/active" -> """{"ok":true,"data":{"id":"acc-1"}}"""
                    else -> """{"ok":true,"data":{}}"""
                }
                return builder.body(body).build()
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "t")
    }

    @After
    fun stop() = server.close()

    private fun shown(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun queries() = synchronized(usageQueries) { usageQueries.toList() }

    private fun openPage() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { PhoneAccountsPage(model = model, onBack = {}) }
        }
        composeRule.waitUntil(5_000) { shown("phone-account-more-acc-1") }
    }

    @Test
    fun `the refresh button asks the server to read Anthropic, and the page opening does not`() {
        openPage()
        assertEquals("opening the page reads what is stored", listOf<String?>(null), queries())

        composeRule.onNodeWithTag("phone-accounts-refresh").performClick()
        composeRule.waitUntil(5_000) { queries().size == 2 }
        assertEquals(listOf<String?>(null, "1"), queries())
    }

    @Test
    fun `the icon spins and the button is off until the numbers land`() {
        refreshDelayMs = 1_500
        openPage()
        composeRule.onNodeWithTag("phone-accounts-refresh").assertIsEnabled()
        assertFalse("nothing spins before a click", shown("phone-accounts-refresh-spinning"))

        composeRule.onNodeWithTag("phone-accounts-refresh").performClick()
        composeRule.waitUntil(2_000) { shown("phone-accounts-refresh-spinning") }
        composeRule.onNodeWithTag("phone-accounts-refresh").assertIsNotEnabled()

        composeRule.waitUntil(10_000) { !shown("phone-accounts-refresh-spinning") }
        composeRule.onNodeWithTag("phone-accounts-refresh").assertIsEnabled()
        assertTrue("one refresh asked, however long it took", queries().count { it == "1" } == 1)
    }
}
