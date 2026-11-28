package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import dev.ohmyoops.ppm.app.ui.database.CONNECTION_EXPORT_EXPLANATION
import dev.ohmyoops.ppm.app.ui.database.CONNECTION_EXPORT_TITLE
import dev.ohmyoops.ppm.app.ui.database.ConnectionExportPasswordDialog
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.dbExportConnections
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * PPM's password, asked again (`eab1476eb`): on a password change, before the connections export and
 * before the Codex accounts export, with the server's wrong-guess and locked-out answers shown in
 * place. Phone and tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h900dp-xhdpi")
class PpmPasswordGateUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val bodies = CopyOnWriteArrayList<String>()

    @After fun tearDown() = server.close()

    private fun json(body: String, status: Int = 200) =
        MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()

    private fun serve(answer: (RecordedRequest) -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                bodies += "${request.method} ${request.url.encodedPath} ${request.body?.utf8().orEmpty()}"
                return answer(request)
            }
        }
        server.start()
    }

    private fun waitForText(text: String) = composeRule.waitUntil(5_000) {
        composeRule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    }

    private val locked = "Too many wrong PPM passwords. Try again in 5 min."

    private fun checkChangePassword(mobile: Boolean) {
        val answers = ArrayDeque(listOf<Throwable?>(PpmError.Server(403, "Current password is wrong"), PpmError.Server(429, locked), null))
        var submitted: Triple<String, String, String?>? = null
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                ChangePasswordBlock(currentRequired = true, onSubmit = { pwd, confirm, current ->
                    submitted = Triple(pwd, confirm, current)
                    answers.removeFirst()?.let { throw it }
                })
            }
        }
        composeRule.onNodeWithTag("settings-password-input").performTextReplacement("secret1")
        composeRule.onNodeWithTag("settings-password-confirm").performTextReplacement("secret1")
        // Being signed in is not enough: the current password comes first.
        composeRule.onNodeWithTag("settings-password-submit").assertIsNotEnabled()
        composeRule.onNodeWithTag("settings-password-current").performTextReplacement("wrong")
        composeRule.onNodeWithTag("settings-password-submit").assertIsEnabled().performClick()
        waitForText("Current password is wrong")
        assertEquals(Triple("secret1", "secret1", "wrong"), submitted)

        composeRule.onNodeWithTag("settings-password-submit").performClick()
        waitForText(locked)

        composeRule.onNodeWithTag("settings-password-current").performTextReplacement("right")
        composeRule.onNodeWithTag("settings-password-submit").performClick()
        waitForText("Password updated")
        assertEquals("right", submitted?.third)
    }

    @Test fun `tablet - a password change asks for the current one and shows the refusals`() = checkChangePassword(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - a password change asks for the current one and shows the refusals`() = checkChangePassword(mobile = true)

    @Test fun `with no password set the change asks for no current one`() {
        var submitted: String? = "unset"
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                ChangePasswordBlock(onSubmit = { _, _, current -> submitted = current })
            }
        }
        assertEquals(0, composeRule.onAllNodes(hasTestTag("settings-password-current")).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("settings-password-input").performTextReplacement("secret1")
        composeRule.onNodeWithTag("settings-password-confirm").performTextReplacement("secret1")
        composeRule.onNodeWithTag("settings-password-submit").performClick()
        waitForText("Password updated")
        assertNull(submitted)
    }

    private fun checkConnectionExport(mobile: Boolean) {
        val answers = ArrayDeque(
            listOf(
                json("""{"ok":false,"error":"Wrong PPM password"}""", 403),
                json("""{"ok":false,"error":"$locked"}""", 429),
                json("""{"ok":true,"data":{"version":1,"exported_at":"x","connections":[]}}"""),
            ),
        )
        serve { answers.removeFirst() }
        val api = ApiClient(server.url("/"), "t")
        var open by mutableStateOf(true)
        var exported = 0
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column {
                    BasicText("sidebar")
                    if (open) {
                        ConnectionExportPasswordDialog(
                            onCancel = { open = false },
                            onConfirm = { ppm ->
                                api.dbExportConnections(ppm)
                                exported++
                                open = false
                            },
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithText(CONNECTION_EXPORT_TITLE, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText(CONNECTION_EXPORT_EXPLANATION, useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("db-export-password-submit").assertIsNotEnabled()

        composeRule.onNodeWithTag("db-export-password-input").performTextReplacement("nope")
        composeRule.onNodeWithTag("db-export-password-submit").assertIsEnabled().performClick()
        waitForText("Wrong PPM password")
        assertTrue(open)
        composeRule.onNodeWithTag("db-export-password-submit").performClick()
        waitForText(locked)
        assertTrue(open)
        assertEquals(0, exported)

        composeRule.onNodeWithTag("db-export-password-input").performTextReplacement("secret")
        // Typing again clears the refusal.
        assertEquals(0, composeRule.onAllNodes(hasTestTag("db-export-password-error"), useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("db-export-password-submit").performClick()
        composeRule.waitUntil(5_000) { !open }
        assertEquals(1, exported)
        assertEquals("POST /api/db/connections/export {\"ppmPassword\":\"secret\"}", bodies.last())
        assertEquals(3, bodies.size)
    }

    @Test fun `tablet - the connections export waits for PPM's password and keeps a refusal in place`() = checkConnectionExport(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - the connections export waits for PPM's password and keeps a refusal in place`() = checkConnectionExport(mobile = true)

    private fun checkCodexExport(mobile: Boolean) {
        serve { req ->
            when ("${req.method} ${req.url.encodedPath}") {
                "POST /api/codex-accounts/export" -> MockResponse.Builder().code(200).addHeader("Content-Type", "application/json")
                    .body("""{"version":1,"encrypted":"abc"}""").build()
                else -> json("""{"ok":false,"error":"Not found"}""", 404)
            }
        }
        val api = ApiClient(server.url("/"), "t")
        // The panel inside the dialog's window: Robolectric never idles with a default-sized dialog open.
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column { CodexBackupPanel(api = api, onBusyChange = {}, onImported = {}, onClose = {}) }
            }
        }
        composeRule.onNodeWithTag("codex-backup-password-input").performTextReplacement("file-password")
        composeRule.onNodeWithText("PPM password", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("Confirms it is you before logins leave this machine.", useUnmergedTree = true).assertExists()
        // The backup's own password only encrypts the file: PPM's is asked as well.
        composeRule.onNodeWithTag("codex-backup-export").assertIsNotEnabled()
        composeRule.onNodeWithTag("codex-backup-ppm-password-input").performTextReplacement("secret")
        composeRule.onNodeWithTag("codex-backup-export").assertIsEnabled().performClick()
        waitForText("Exported & copied to clipboard")
        val export = bodies.single { it.startsWith("POST /api/codex-accounts/export") }
        assertTrue(export, export.contains("\"password\":\"file-password\""))
        assertTrue(export, export.contains("\"ppmPassword\":\"secret\""))
        // Used once: the field is empty again.
        composeRule.onNodeWithTag("codex-backup-export").assertIsNotEnabled()
    }

    @Test fun `with no password set the Codex export asks only for the backup's`() {
        serve { json("""{"ok":false,"error":"Not found"}""", 404) }
        val api = ApiClient(server.url("/"), "")
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column { CodexBackupPanel(api = api, onBusyChange = {}, onImported = {}, onClose = {}) }
            }
        }
        composeRule.onNodeWithTag("codex-backup-password-input").performTextReplacement("file-password")
        assertEquals(0, composeRule.onAllNodes(hasTestTag("codex-backup-ppm-password-input")).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("codex-backup-export").assertIsEnabled()
    }

    @Test fun `tablet - the Codex export sends PPM's password`() = checkCodexExport(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - the Codex export sends PPM's password`() = checkCodexExport(mobile = true)
}
