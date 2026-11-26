package dev.ohmyoops.ppm.app.ui.settings

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.phone.settings.PhoneHostedSettingsPage
import dev.ohmyoops.ppm.app.ui.settings.vault.VaultChosenFile
import dev.ohmyoops.ppm.app.ui.settings.vault.VaultFileUpload
import dev.ohmyoops.ppm.app.ui.settings.vault.VaultFileUploadDialog
import dev.ohmyoops.ppm.app.ui.settings.vault.VaultFocus
import dev.ohmyoops.ppm.app.ui.settings.vault.VaultSettingsSection
import dev.ohmyoops.ppm.app.ui.settings.vault.vaultShrinkScale
import dev.ohmyoops.ppm.app.ui.settings.vault.vaultShrunkName
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.VaultValueField
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.VaultItemMeta
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

/** Settings → Vault's files, the value of many lines and `?openVault=`, on a phone and a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class VaultFilesUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @After
    fun clearFocus() {
        VaultFocus.itemId = null
    }

    private val secId = "0f8fad5b-d9cb-469f-a165-70867728950e"

    private fun vaultServer(requests: MutableList<String>, bodies: MutableList<String>) = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                requests += "${request.method} $path"
                bodies += request.body?.utf8().orEmpty()
                if (path == "/api/vault/files/f1/content") {
                    return MockResponse.Builder()
                        .body(Buffer().write(byteArrayOf(1, 2, 3)))
                        .addHeader("Content-Type", "image/png")
                        .addHeader("Content-Disposition", "inline; filename*=UTF-8''front.png")
                        .build()
                }
                val body = when (path) {
                    // The Secure tier is open in Settings, so nothing asks for its password first.
                    "/api/vault/status" -> """{"publicCount":0,"tiers":{"secure":{"enabled":true,"itemCount":1,"lockedUntil":0,"attemptsLeft":5,"settingsOpenUntil":4102444800000},"sealed":{"enabled":false,"itemCount":0,"lockedUntil":0,"attemptsLeft":5,"settingsOpenUntil":0}}}"""
                    "/api/vault/items" -> """[{"id":"$secId","tier":"secure","name":"Passport","kind":"passport","createdAt":1,"updatedAt":1700000000000,
                        "attachments":[{"id":"f1","itemId":"$secId","label":"Front","type":"image/png","size":419000,"createdAt":1,"updatedAt":1}]}]"""
                    else -> "{}"
                }
                return MockResponse.Builder().body("""{"ok":true,"data":$body}""").build()
            }
        }
        start()
    }

    private fun settingsTest(mobile: Boolean, check: (List<String>, List<String>) -> Unit) {
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val bodies = Collections.synchronizedList(mutableListOf<String>())
        val server = vaultServer(requests, bodies)
        try {
            val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
            model.api = ApiClient(server.url("/"), "tok")
            composeRule.setContent {
                PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                    if (mobile) PhoneHostedSettingsPage("Vault", "phone-settings-vault-page", {}) { VaultSettingsSection(model) }
                    else VaultSettingsSection(model)
                }
            }
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("vault-file-f1").fetchSemanticsNodes().isNotEmpty() }
            check(requests, bodies)
        } finally {
            server.close()
        }
    }

    private fun waitFor(requests: List<String>, request: String) =
        composeRule.waitUntil(5_000) { synchronized(requests) { request in requests } }

    @Test
    fun `a secure item lists its file, and Preview opens it on this device only (tablet)`() = settingsTest(mobile = false) { requests, bodies ->
        composeRule.onNodeWithText("PNG · 409 KB").assertExists()
        composeRule.onNodeWithTag("vault-file-count", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithContentDescription("Attach a photo or PDF").assertExists()
        composeRule.onNodeWithContentDescription("Preview Front").performClick()
        waitFor(requests, "POST /api/vault/files/f1/content")
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("vault-viewer").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("vault-viewer-countdown").assertExists()
        val open = bodies[requests.indexOf("POST /api/vault/files/f1/content")]
        assertTrue(open, "\"download\"" !in open && "\"password\"" !in open)
    }

    @Test
    fun `Rename sends the new label and Delete asks first (phone)`() = settingsTest(mobile = true) { requests, bodies ->
        composeRule.onNodeWithTag("phone-settings-vault-page").assertExists()
        composeRule.onNodeWithContentDescription("Rename Front").performClick()
        composeRule.onNodeWithTag("vault-rename-label").performTextClearance()
        composeRule.onNodeWithTag("vault-rename-label").performTextInput("Photo page")
        composeRule.onNode(hasText("Rename") and hasClickAction()).performClick()
        waitFor(requests, "PATCH /api/vault/files/f1")
        assertTrue(bodies[requests.indexOf("PATCH /api/vault/files/f1")].contains("\"label\":\"Photo page\""))

        composeRule.onNodeWithContentDescription("Delete Front").performClick()
        composeRule.onNodeWithText("Delete “Front”?").assertExists()
        assertTrue("POST /api/vault/files/f1/delete" !in requests)
        composeRule.onNode(hasText("Delete") and hasClickAction()).performClick()
        waitFor(requests, "POST /api/vault/files/f1/delete")
    }

    @Test
    fun `a link to an item marks it once the list is in (tablet)`() {
        VaultFocus.itemId = secId
        settingsTest(mobile = false) { _, _ ->
            composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("vault-item-marked").fetchSemanticsNodes().isNotEmpty() }
            assertEquals(null, VaultFocus.itemId)
        }
    }

    private fun uploadTest(mobile: Boolean, askPassword: Boolean, check: (List<String>, List<String>, () -> Boolean) -> Unit) {
        val requests = Collections.synchronizedList(mutableListOf<String>())
        val bodies = Collections.synchronizedList(mutableListOf<String>())
        val server = vaultServer(requests, bodies)
        try {
            val api = ApiClient(server.url("/"), "tok")
            val item = VaultItemMeta(secId, "secure", "Passport", "passport", 1, 1)
            var closed = false
            composeRule.setContent {
                PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                    VaultFileUploadDialog(
                        api,
                        VaultFileUpload(item, askPassword),
                        onClose = { closed = true },
                        onDone = {},
                        initialFile = VaultChosenFile(Uri.parse("content://test/bill.pdf"), "bill.pdf", "application/pdf", 4),
                        readBytes = { byteArrayOf(37, 80, 68, 70) },
                    )
                }
            }
            check(requests, bodies) { closed }
        } finally {
            server.close()
        }
    }

    @Test
    fun `attaching a PDF uploads it with its label, and a locked tier asks for its password (phone)`() = uploadTest(mobile = true, askPassword = true) { requests, bodies, closed ->
        composeRule.onNodeWithText("Attach a file to “Passport”").assertExists()
        composeRule.onNodeWithTag("vault-upload-chosen", useUnmergedTree = true).assertExists()
        // A PDF is never shrunk, so there is nothing to keep.
        assertEquals(0, composeRule.onAllNodesWithTag("vault-keep-original").fetchSemanticsNodes().size)
        composeRule.onNode(hasText("Attach") and hasClickAction()).assertIsNotEnabled()
        composeRule.onNodeWithContentDescription("Secure tier password").performTextInput("pw")
        composeRule.onNode(hasText("Attach") and hasClickAction()).performClick()
        waitFor(requests, "POST /api/vault/items/$secId/files")
        composeRule.waitUntil(5_000) { closed() }
        val form = bodies[requests.indexOf("POST /api/vault/items/$secId/files")]
        assertTrue(form.contains("filename=\"bill.pdf\""))
        assertTrue(form.contains("name=\"password\""))
    }

    @Test
    fun `an open tier uploads without a password (tablet)`() = uploadTest(mobile = false, askPassword = false) { requests, bodies, closed ->
        composeRule.onNode(hasText("Attach") and hasClickAction()).performClick()
        waitFor(requests, "POST /api/vault/items/$secId/files")
        composeRule.waitUntil(5_000) { closed() }
        assertTrue("name=\"password\"" !in bodies[requests.indexOf("POST /api/vault/items/$secId/files")])
    }

    @Test
    fun `a value of many lines is hidden as discs with its size, and Show reveals it (phone)`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                var value by remember { mutableStateOf("") }
                VaultValueField(value, { value = it }, "Value", enabled = true)
            }
        }
        composeRule.onNodeWithTag("vault-value-field-masked").performTextInput("line one\r\nline two")
        composeRule.onNodeWithTag("vault-value-size", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithText("2 lines · 17 / 8,000").assertExists()
        composeRule.onNodeWithContentDescription("Show value").performClick()
        composeRule.onNodeWithTag("vault-value-field").assertExists()
    }

    @Test
    fun `a photo is shrunk to its longest side, and keeps PNG as PNG`() {
        assertEquals(1.0, vaultShrinkScale(1200, 800), 0.0)
        assertEquals(0.5, vaultShrinkScale(4000, 3000), 0.0)
        assertEquals(0.5, vaultShrinkScale(3000, 4000), 0.0)
        assertEquals("scan.heic.jpg", vaultShrunkName("scan.heic.webp", "image/webp"))
        assertEquals("IMG_1.png", vaultShrunkName("IMG_1.PNG", "image/png"))
        assertEquals("IMG_2.jpg", vaultShrunkName("IMG_2.jpeg", "image/jpeg"))
        assertEquals("photo.jpg", vaultShrunkName(".jpg", "image/jpeg"))
    }
}
