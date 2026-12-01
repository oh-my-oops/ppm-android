package dev.ohmyoops.ppm.app.ui.projects

import android.app.Application
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ProjectInfo
import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneOffset
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

private const val TABLET = "w1280dp-h900dp-xhdpi"
private const val PHONE = "w411dp-h891dp-xxhdpi"

// Real requests to a stand-in server: 5 s ran out once in a full parallel suite (as AssistantCardVoiceTest found).
private const val WAIT = 20_000L

/**
 * Project menu → Permissions (6b4ee8cfa, 0c97dd62d, `project-chat-mode-dialog.tsx`): the mode new
 * chats start in, the Bypass approval and its Revoke, Smart's strictness and production markers; a
 * server without the route shows its error and saves nothing. On a tablet dialog and a phone sheet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class ProjectPermissionsDialogTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private class Server(val missing: Boolean = false) {
        val patches: MutableList<JsonObject> = CopyOnWriteArrayList()
        var settings = """{"defaultPermissionMode":"default","bypassApproval":{"at":"2026-11-20T08:00:00.000Z"},"approvalStrictness":"strict","productionKeywords":["prod"],"productionHosts":[]}"""
        val web = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.url.encodedPath
                    if (missing && path.startsWith("/api/projects/")) return MockResponse.Builder().code(404).body("""{"ok":false,"error":"Not found"}""").build()
                    val data = when {
                        path == "/api/settings/ai" -> """{"default_provider":"claude","providers":{"claude":{"permission_mode":"acceptEdits"}}}"""
                        request.method == "PATCH" && path == "/api/projects/web/settings" -> {
                            patches += WireJson.parse(request.body!!.utf8()) as JsonObject
                            settings
                        }
                        path == "/api/projects/web/settings" -> settings
                        else -> return MockResponse.Builder().code(404).body("""{"ok":false,"error":"Not found"}""").build()
                    }
                    return MockResponse.Builder().body("""{"ok":true,"data":$data}""").build()
                }
            }
            start()
        }
    }

    private fun model(server: Server) = AppModel(ApplicationProvider.getApplicationContext<Application>()).also {
        it.api = ApiClient(server.web.url("/"), "tok")
    }

    /** Brought into view first where it sits in a scrolled part (the phone's buttons do not). */
    private fun tap(text: String) {
        val node = composeRule.onNodeWithText(text, useUnmergedTree = true)
        try {
            node.performScrollTo()
        } catch (_: AssertionError) {
        }
        node.performClick()
        composeRule.waitForIdle()
    }

    private fun has(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun choosesAndSaves(mobile: Boolean) {
        val server = Server()
        val closed = AtomicBoolean(false)
        try {
            val model = model(server)
            composeRule.setContent {
                PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { ProjectPermissionsDialog(model, "web") { closed.set(true) } }
            }
            composeRule.waitUntil(WAIT) { has("(now Smart)") }
            assertTrue(has("Project permissions"))
            assertTrue(has("How chats in web ask you. Chats that already exist keep their own mode."))
            assertTrue(has("Whatever Settings → AI Provider says (now Smart)."))
            composeRule.onNodeWithText("Ask before edits", useUnmergedTree = true).assertExists()
            composeRule.onNodeWithTag("project-bypass-approval", useUnmergedTree = true).assertExists()
            assertTrue(has("Bypass without asking."))
            assertTrue(has("The judge lets through only what is clearly routine"))
            // Nothing changed yet: Save does nothing.
            tap("Save")
            composeRule.waitForIdle()
            assertEquals(0, server.patches.size)
            tap("Bypass permissions")
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("project-bypass-note", useUnmergedTree = true).assertExists()
            tap("Relaxed")
            composeRule.onNodeWithContentDescription("Production hosts").performTextReplacement("db.example.com, , api.example.com ")
            tap("Save")
            composeRule.waitUntil(WAIT) { closed.get() }
            val patch = server.patches.single()
            assertEquals("bypassPermissions", patch["defaultPermissionMode"]!!.jsonPrimitive.content)
            assertEquals("relaxed", patch["approvalStrictness"]!!.jsonPrimitive.content)
            assertEquals(listOf("prod"), patch["productionKeywords"]!!.jsonArray.map { it.jsonPrimitive.content })
            assertEquals(listOf("db.example.com", "api.example.com"), patch["productionHosts"]!!.jsonArray.map { it.jsonPrimitive.content })
        } finally {
            server.web.close()
        }
    }

    @Test
    fun `tablet - picks a mode, strictness and hosts, and saves them`() = choosesAndSaves(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - picks a mode, strictness and hosts, and saves them`() = choosesAndSaves(mobile = true)

    private fun providerDefaultAndRevoke(mobile: Boolean) {
        val server = Server()
        try {
            val model = model(server)
            composeRule.setContent {
                PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { ProjectPermissionsDialog(model, "web") {} }
            }
            composeRule.waitUntil(WAIT) { has("(now Smart)") }
            tap("Revoke")
            composeRule.waitUntil(WAIT) { composeRule.onAllNodesWithTag("project-bypass-approval", useUnmergedTree = true).fetchSemanticsNodes().isEmpty() }
            val revoke = server.patches.single()
            assertEquals(setOf("bypassApproval"), revoke.keys)
            // "Provider's default" saves null.
            tap("Provider's default")
            tap("Save")
            composeRule.waitUntil(WAIT) { server.patches.size == 2 }
            assertEquals("null", server.patches[1]["defaultPermissionMode"].toString())
        } finally {
            server.web.close()
        }
    }

    @Test
    fun `tablet - Revoke drops the Bypass approval, and the provider's default saves no mode`() = providerDefaultAndRevoke(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - Revoke drops the Bypass approval, and the provider's default saves no mode`() = providerDefaultAndRevoke(mobile = true)

    private fun olderServer(mobile: Boolean) {
        val server = Server(missing = true)
        try {
            val model = model(server)
            composeRule.setContent {
                PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { ProjectPermissionsDialog(model, "web") {} }
            }
            composeRule.waitUntil(WAIT) { composeRule.onAllNodesWithTag("project-permissions-error", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
            tap("Save")
            composeRule.waitForIdle()
            assertEquals(0, server.patches.size)
        } finally {
            server.web.close()
        }
    }

    @Test
    fun `tablet - a server without the route shows the error and saves nothing`() = olderServer(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - a server without the route shows the error and saves nothing`() = olderServer(mobile = true)

    private fun fromTheMenu(mobile: Boolean) {
        val server = Server()
        try {
            val model = model(server)
            val project = ProjectInfo("web", "/home/u/web")
            composeRule.setContent {
                PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { ProjectActionsDialog(model, project) }
            }
            tap("Permissions…")
            composeRule.waitUntil(WAIT) { has("(now Smart)") }
            composeRule.onNodeWithTag("project-permissions", useUnmergedTree = true).assertExists()
            composeRule.onNodeWithText("Ask before edits", useUnmergedTree = true).assertExists()
        } finally {
            server.web.close()
        }
    }

    @Test
    fun `tablet - the project menu opens Permissions`() = fromTheMenu(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone - the project menu opens Permissions`() = fromTheMenu(mobile = true)

    @Test
    fun `the Bypass approval's date reads as a short local date, and a bad one as itself`() {
        assertEquals("11/20/26", bypassApprovalDate("2026-11-20T08:00:00.000Z", ZoneOffset.UTC))
        assertEquals("soon", bypassApprovalDate("soon", ZoneOffset.UTC))
    }
}
