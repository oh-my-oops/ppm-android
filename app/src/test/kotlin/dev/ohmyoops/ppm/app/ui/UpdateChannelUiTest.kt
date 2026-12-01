package dev.ohmyoops.ppm.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneReleaseNotesSheet
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ChangelogSection
import dev.ohmyoops.ppm.protocol.UpdateChannel
import dev.ohmyoops.ppm.state.ServerUpgrade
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

/**
 * The update channel (`update-channel-setting.tsx`, the chip's beta offer and the beta notes) on a
 * tablet and on a phone, which takes the 44 px targets.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp-xhdpi")
class UpdateChannelUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    // Unconfined: the server's answers resume where they land, not behind the test's main clock.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val requests: MutableList<String> = Collections.synchronizedList(mutableListOf())

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun shown(text: String) =
        composeRule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun tagged(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private val notes = listOf(
        ChangelogSection("0.27.0-beta.1", "2026-12-01", "### Added\n- **Updates**: a beta channel\n- more"),
        ChangelogSection("0.26.52", "2026-11-30", "### Fixed\n- A stable fix"),
        ChangelogSection("0.26.51", "2026-11-29", "- Older"),
    )

    @Test
    fun `the popover offers a beta as a beta, its notes in one line`() {
        val offer = ServerUpgrade.State(currentVersion = "0.26.52", availableVersion = "0.27.0-beta.1", channel = UpdateChannel.BETA, notes = notes).offer(null)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { UpgradePopover(offer, notesLoading = false, update = {}, later = {}) }
        }
        assertTrue(shown("Beta available"))
        assertTrue(shown("v0.26.52 → v0.27.0-beta.1"))
        assertTrue(tagged("upgrade-notes-entry-0.27.0-beta.1"))
        assertTrue(shown("beta"))
        assertTrue(shown("Updates: a beta channel"))
        assertFalse("a beta's body is one line", shown("more"))
        assertFalse(shown("ADDED"))
    }

    @Test
    fun `with no notes a beta says why it is offered`() {
        val offer = ServerUpgrade.State(currentVersion = "0.26.52", availableVersion = "0.27.0-beta.1", channel = UpdateChannel.BETA).offer(null)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { UpgradePopover(offer, notesLoading = false, update = {}, later = {}) }
        }
        assertTrue(shown("Beta v0.27.0-beta.1 is out. You get betas because this machine is on the beta channel."))
    }

    @Test
    fun `the tablet setting names each channel, keeps its toggle in place and picks`() {
        val picked = mutableListOf<UpdateChannel>()
        var channel by mutableState(UpdateChannel.STABLE)
        var offer by mutableState<UpdateChannelOffer?>(null)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column {
                    UpdateChannelContent(channel = channel, saving = null, offer = offer, serverVersion = "0.26.52", onPick = { picked += it })
                }
            }
        }
        assertTrue(shown("Update channel"))
        assertTrue(shown("Tested releases, each with full release notes."))
        assertTrue(shown("ppm config set update_channel beta"))
        val before = composeRule.onNodeWithTag("update-channel-toggle", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(28.dp, composeRule.onNodeWithTag("update-channel-option:beta", useUnmergedTree = true).getBoundsInRoot().let { it.bottom - it.top })
        composeRule.onNodeWithTag("update-channel-option:beta", useUnmergedTree = true).performClick()
        assertEquals(listOf(UpdateChannel.BETA), picked)

        channel = UpdateChannel.BETA
        offer = UpdateChannelOffer(UpdateChannel.BETA, "0.27.0-beta.1")
        composeRule.waitForIdle()
        assertTrue(shown("New features a few days before stable, each with a one-line note. Stable releases still come too."))
        assertTrue(shown("v0.27.0-beta.1 is available — update from the version in the status bar."))
        assertEquals(before, composeRule.onNodeWithTag("update-channel-toggle", useUnmergedTree = true).getBoundsInRoot())

        channel = UpdateChannel.STABLE
        composeRule.waitForIdle()
        assertFalse("an offer for another channel is not shown", shown("is available"))
    }

    @Test
    @Config(qualifiers = "w400dp-h844dp-xxhdpi")
    fun `the phone setting takes 44 px targets, waits while loading and says a beta machine stays on it`() {
        val picked = mutableListOf<UpdateChannel>()
        var channel by mutableState<UpdateChannel?>(null)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                Column {
                    UpdateChannelContent(
                        channel = channel, saving = null,
                        offer = UpdateChannelOffer(UpdateChannel.STABLE, null),
                        serverVersion = "0.27.0-beta.2", onPick = { picked += it },
                    )
                }
            }
        }
        assertTrue(shown("Loading…"))
        composeRule.onNodeWithTag("update-channel-option:beta", useUnmergedTree = true).performClick()
        assertEquals(emptyList<UpdateChannel>(), picked)
        assertEquals(44.dp, composeRule.onNodeWithTag("update-channel-option:stable", useUnmergedTree = true).getBoundsInRoot().let { it.bottom - it.top })

        channel = UpdateChannel.STABLE
        composeRule.waitForIdle()
        assertTrue(shown("You are on the newest stable version."))
        assertTrue(shown("This machine stays on v0.27.0-beta.2 until a stable release passes it."))
    }

    @Test
    @Config(qualifiers = "w400dp-h844dp-xxhdpi")
    fun `the phone notes show a beta's line only on a beta machine`() {
        var channel by mutableState<UpdateChannel?>(null)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneReleaseNotesSheet(installedVersion = "0.26.52", load = { notes }, onDismiss = {}, channel = channel)
            }
        }
        composeRule.waitUntil(3_000) { tagged("phone-release-notes-entry-0.26.52") }
        assertFalse("unknown is stable", tagged("phone-release-notes-entry-0.27.0-beta.1"))
        channel = UpdateChannel.BETA
        composeRule.waitUntil(3_000) { tagged("phone-release-notes-entry-0.27.0-beta.1") }
        assertTrue(tagged("phone-release-notes-beta"))
        assertTrue(shown("Updates: a beta channel"))
        assertFalse(shown("more"))
    }

    /** A server on [initial] (none: older than channels) that takes a channel change. */
    private fun serve(initial: String?): AppModel {
        var channel = initial
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request.method + " " + request.target
                val body = when {
                    request.method == "PUT" && request.url.encodedPath == "/api/upgrade/channel" -> {
                        if (channel == null) return MockResponse.Builder().code(404).body("{\"ok\":false,\"error\":\"Not found\"}").build()
                        channel = "beta"
                        "{\"ok\":true,\"data\":{\"channel\":\"beta\",\"availableVersion\":\"0.27.0-beta.1\"}}"
                    }
                    request.url.encodedPath == "/api/upgrade" -> {
                        val channelField = channel?.let { ",\"channel\":\"" + it + "\"" } ?: ""
                        val available = if (channel == "beta") "\"0.27.0-beta.1\"" else "null"
                        "{\"ok\":true,\"data\":{\"currentVersion\":\"0.26.52\",\"availableVersion\":" + available + ",\"installMethod\":\"bun\"" + channelField + "}}"
                    }
                    else -> return MockResponse.Builder().code(404).build()
                }
                return MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()
            }
        }
        server.start()
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        val api = ApiClient(server.url("/"), "secret")
        model.api = api
        model.upgrade = ServerUpgrade(api, scope, mutableSetOf(), notify = {}, reopen = {}, releaseNotes = { emptyList() })
        return model
    }

    @Test
    fun `the tablet block reads the channel, puts a change and says what it offers`() {
        val model = serve("stable")
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { Column { UpdateChannelBlock(model) } }
        }
        composeRule.waitUntil(5_000) { shown("Tested releases, each with full release notes.") }
        composeRule.onNodeWithTag("update-channel-option:beta", useUnmergedTree = true).performClick()
        composeRule.waitUntil(5_000) { shown("v0.27.0-beta.1 is available") }
        assertTrue(requests.contains("PUT /api/upgrade/channel"))
        assertTrue("the chip asks again past the cache", requests.contains("GET /api/upgrade?refresh=1"))
        composeRule.waitUntil(5_000) { model.upgrade!!.state.value.offer(null).beta }
    }

    @Test
    @Config(qualifiers = "w400dp-h844dp-xxhdpi")
    fun `the phone block hides for a server older than channels`() {
        val model = serve(null)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { Column { UpdateChannelBlock(model, leadingSeparator = true) } }
        }
        composeRule.waitUntil(5_000) { model.upgrade!!.state.value.checked }
        composeRule.waitForIdle()
        assertFalse(tagged("update-channel-setting"))
        assertFalse(shown("Update channel"))
    }

    private fun <T> mutableState(value: T) = androidx.compose.runtime.mutableStateOf(value)
}
