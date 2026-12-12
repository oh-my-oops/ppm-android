package dev.ohmyoops.ppm.app.ui.phone.settings

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/**
 * ppm/125 on the phone: an account whose token the server stopped renewing no longer looks like a healthy account
 * with an old reading. vincent-claude showed "active", a toggle and 100 % / 60 % read 18 hours earlier.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h844dp-xxhdpi")
class PhoneAccountsHealthTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private lateinit var model: AppModel

    /** The accounts the fake server lists, as `/api/accounts` and `/api/accounts/usage` answer them. */
    @Volatile private var accounts = ""
    @Volatile private var usages = ""

    private fun iso(offsetMs: Long) = Instant.ofEpochMilli(System.currentTimeMillis() + offsetMs).toString()
    private fun seconds(offsetMs: Long) = (System.currentTimeMillis() + offsetMs) / 1000
    private val hour = 3_600_000L

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = when (request.url.encodedPath) {
                    "/api/accounts" -> """{"ok":true,"data":[$accounts]}"""
                    "/api/accounts/usage" -> """{"ok":true,"data":[$usages]}"""
                    "/api/accounts/active" -> """{"ok":true,"data":{"id":"none"}}"""
                    else -> """{"ok":true,"data":{}}"""
                }
                return MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "t")
    }

    @After
    fun stop() = server.close()

    private fun shown(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun openPage(firstCard: String) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { PhoneAccountsPage(model = model, onBack = {}) }
        }
        composeRule.waitUntil(5_000) { shown("phone-account-more-$firstCard") }
    }

    private fun usageEntry(id: String, readAgoMs: Long, sessionResetOffsetMs: Long) =
        """{"accountId":"$id","accountLabel":"$id","accountStatus":"active","isOAuth":true,"usage":{
            "lastFetchedAt":"${iso(-readAgoMs)}",
            "session":{"utilization":1.0,"resetsAt":"${iso(sessionResetOffsetMs)}","resetsInMinutes":182,"windowHours":5},
            "weekly":{"utilization":0.6,"resetsAt":"${iso(5 * 24 * hour)}","resetsInHours":120,"windowHours":168}}}"""

    @Test
    fun `a lapsed token that is not being renewed is said, and the old numbers are dimmed with their age`() {
        // Lapsed 16 hours ago with a refresh token: the server has been failing to renew it.
        accounts = """{"id":"acc-stuck","label":"vincent","status":"active","expiresAt":${seconds(-16 * hour)},"hasRefreshToken":true,"reauthRequired":false}"""
        usages = usageEntry("acc-stuck", readAgoMs = 18 * hour, sessionResetOffsetMs = -15 * hour)
        openPage("acc-stuck")

        composeRule.waitUntil(5_000) { shown("phone-account-note-acc-stuck") }
        composeRule.onNodeWithTag("phone-account-note-acc-stuck").assertTextContains("Can't renew the token", substring = true)
        composeRule.onNodeWithTag("phone-account-stale-acc-stuck").assertTextContains("Updated 18h", substring = true)
        // The 5-hour window ended 15 hours ago and nothing has been read since: a dash, not 0 %.
        composeRule.onNodeWithText("—", useUnmergedTree = true).assertIsDisplayed()
        assertFalse(composeRule.onAllNodesWithText("0%", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        // Not proven to need a sign-in: the toggle stays, there is no Sign in button.
        assertTrue(shown("phone-account-toggle-acc-stuck"))
        assertFalse(shown("phone-account-signin-acc-stuck"))
    }

    @Test
    fun `a rejected refresh token, or a lapsed token with none, offers Sign in as the tablet does`() {
        accounts = """
            {"id":"acc-rejected","label":"rejected","status":"active","expiresAt":${seconds(hour)},"hasRefreshToken":true,"reauthRequired":true},
            {"id":"acc-dead","label":"dead","status":"active","expiresAt":${seconds(-hour)},"hasRefreshToken":false,"reauthRequired":false}"""
        usages = usageEntry("acc-rejected", readAgoMs = 60_000, sessionResetOffsetMs = 2 * hour) + "," +
            usageEntry("acc-dead", readAgoMs = 60_000, sessionResetOffsetMs = 2 * hour)
        openPage("acc-rejected")

        composeRule.waitUntil(5_000) { shown("phone-account-signin-acc-rejected") }
        composeRule.onNodeWithTag("phone-account-note-acc-rejected").assertTextContains("Sign in again", substring = true)
        assertFalse(shown("phone-account-toggle-acc-rejected"))
        composeRule.waitUntil(5_000) { shown("phone-account-signin-acc-dead") }
        composeRule.onNodeWithTag("phone-account-note-acc-dead").assertTextContains("Token expired", substring = true)
    }

    @Test
    fun `a healthy account read a minute ago carries no note and no stale line`() {
        accounts = """{"id":"acc-ok","label":"ok","status":"active","expiresAt":${seconds(hour)},"hasRefreshToken":true,"reauthRequired":false}"""
        usages = usageEntry("acc-ok", readAgoMs = 60_000, sessionResetOffsetMs = 2 * hour)
        openPage("acc-ok")

        assertFalse(shown("phone-account-note-acc-ok"))
        assertFalse(shown("phone-account-stale-acc-ok"))
        assertTrue(shown("phone-account-toggle-acc-ok"))
    }
}
