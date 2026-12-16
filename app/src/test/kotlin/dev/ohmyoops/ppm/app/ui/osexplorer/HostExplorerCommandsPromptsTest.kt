package dev.ohmyoops.ppm.app.ui.osexplorer

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.tablet.Sidebar
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.HostDirectory
import dev.ohmyoops.ppm.protocol.HostFileEntry
import dev.ohmyoops.ppm.protocol.HostPlace
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.files.FileMutations
import dev.ohmyoops.ppm.state.osexplorer.HostCollision
import dev.ohmyoops.ppm.state.osexplorer.HostFileActions
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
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
import org.robolectric.shadows.ShadowDialog

/**
 * The questions a window's own transfers and deletes ask, through the dialogs its commands host: a name that is taken (Skip, Keep both
 * or Replace, for this item or the rest of the batch) and a delete that cannot go to a Trash. The same two dialogs the project tree's
 * drops ask with, held by one owner (`HostTransferPromptHost`), so a window that stops hosting them stops asking.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w600dp-h400dp")
class HostExplorerCommandsPromptsTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(compose)

    private val server = MockWebServer()
    private val scope = CoroutineScope(Dispatchers.Unconfined + SupervisorJob())
    private val toasts = CopyOnWriteArrayList<ErrorToastMessage>()
    private val old = HostFileEntry("old.txt", "/home/me/old.txt", "file", "file", size = 1)
    private val session = explorerSessionOn(
        HostDirectory(listOf(old), "/home/me", "/home", listOf(HostPlace("me", "/home/me")), "/", truncated = false),
    )
    private var shown by mutableStateOf(true)
    private var sidebarModel by mutableStateOf<AppModel?>(null)
    private lateinit var commands: HostExplorerCommands

    @Before
    fun start() {
        server.start()
        val api = ApiClient(server.url("/"), "secret")
        commands = HostExplorerCommands(toasts::add, api, session, HostFileActions(api, FileMutations(api), "/", null), null, scope)
        compose.setContent {
            sidebarModel?.let { Sidebar(it) }
            if (shown) {
                DisposableEffect(commands) {
                    commands.attach()
                    onDispose { commands.detach() }
                }
                commands.Dialogs()
            }
        }
        compose.waitForIdle()
    }

    @After
    fun stop() {
        scope.cancel()
        server.close()
        session.close()
    }

    private fun ok(data: String) = MockResponse.Builder().addHeader("Content-Type", "application/json").body("""{"ok":true,"data":""" + data + "}").build()

    private fun refused(code: String, status: Int = 409) = MockResponse.Builder().code(status).addHeader("Content-Type", "application/json")
        .body(buildJsonObject { put("ok", false); put("error", code); put("code", code) }.toString()).build()

    private fun moved(source: String, destination: String) = ok(buildJsonObject { put("source", source); put("destination", destination) }.toString())

    private fun waitFor(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun isShown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun waitUntilDone() = compose.waitUntil(10_000) { !commands.busy }

    private fun click(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    /** Back, or a tap outside the box: how a dialog is closed without choosing in it. */
    private fun pressBackInDialog() {
        compose.runOnUiThread { checkNotNull(ShadowDialog.getLatestDialog()).onBackPressed() }
        compose.waitForIdle()
    }

    private fun assertRequest(method: String, target: String, body: String? = null) {
        val request = checkNotNull(server.takeRequest(3, TimeUnit.SECONDS)) { "no request, $method $target was expected" }
        assertEquals(method, request.method)
        assertEquals(target, request.target)
        if (body != null) assertEquals(WireJson.parse(body), WireJson.parse(request.body!!.utf8()))
    }

    private val taken = "An item with that name already exists"

    @Test
    fun `a name that is taken asks in the window's dialog, and Skip leaves the item where it is`() {
        server.enqueue(refused("EEXIST"))
        commands.transfer(listOf("/src/a.txt"), "/home/me", copy = false)
        waitFor(taken)
        assertTrue(isShown("a.txt"))
        assertFalse("destination path is not shown", isShown("/home/me/a.txt"))
        assertFalse("single item has no Apply to all checkbox", isShown("Apply to all 0 remaining items"))
        assertFalse("single item has no Apply to all checkbox", isShown("Apply to all 1 remaining item"))
        assertTrue(isShown("Replacing moves the existing item to the Trash first, so it stays recoverable. Keep both adds a numbered suffix."))
        click("Skip")
        waitUntilDone()
        assertEquals(1, server.requestCount)
        assertEquals(emptyList<ErrorToastMessage>(), toasts.toList())
        assertFalse("the dialog is gone", isShown(taken))
    }

    @Test
    fun `Apply to all counts the remaining items in the batch and is hidden at the last`() {
        server.enqueue(refused("EEXIST"))
        server.enqueue(refused("EEXIST"))
        server.enqueue(refused("EEXIST"))
        commands.transfer(listOf("/src/a.txt", "/src/b.txt", "/src/c.txt"), "/home/me", copy = true)
        waitFor("a.txt")
        assertTrue(isShown("Apply to all 2 remaining items"))
        click("Skip")
        waitFor("b.txt")
        assertTrue(isShown("Apply to all 1 remaining item"))
        click("Skip")
        waitFor("c.txt")
        assertFalse(isShown("Apply to all 2 remaining items"))
        assertFalse(isShown("Apply to all 1 remaining item"))
        assertFalse(isShown("Apply to all 0 remaining items"))
        click("Skip")
        waitUntilDone()
    }

    @Test
    fun `Apply to all keeps one answer for the rest of the batch, and the next batch asks again`() {
        server.enqueue(refused("EEXIST"))
        server.enqueue(refused("ENOENT", 404))
        server.enqueue(moved("/src/a.txt", "/home/me/a (2).txt"))
        server.enqueue(refused("EEXIST"))
        server.enqueue(refused("ENOENT", 404))
        server.enqueue(moved("/src/b.txt", "/home/me/b (2).txt"))
        commands.transfer(listOf("/src/a.txt", "/src/b.txt"), "/home/me", copy = true)
        waitFor(taken)
        click("Apply to all 1 remaining item")
        click("Keep both")
        waitUntilDone()
        assertFalse("b.txt was not asked about", isShown("b.txt"))
        assertRequest("POST", "/api/fs/copy", """{"source":"/src/a.txt","destination":"/home/me/a.txt"}""")
        assertRequest("GET", "/api/fs/stat?path=%2Fhome%2Fme%2Fa%20%282%29.txt")
        assertRequest("POST", "/api/fs/copy", """{"source":"/src/a.txt","destination":"/home/me/a (2).txt"}""")
        assertRequest("POST", "/api/fs/copy", """{"source":"/src/b.txt","destination":"/home/me/b.txt"}""")
        assertRequest("GET", "/api/fs/stat?path=%2Fhome%2Fme%2Fb%20%282%29.txt")
        assertRequest("POST", "/api/fs/copy", """{"source":"/src/b.txt","destination":"/home/me/b (2).txt"}""")
        assertEquals(listOf("Copied 2 items"), toasts.map { it.title })

        server.enqueue(refused("EEXIST"))
        commands.transfer(listOf("/src/a.txt"), "/home/me", copy = true)
        waitFor(taken)
        click("Skip")
        waitUntilDone()
    }

    @Test
    fun `a delete for good asks first, and Cancel sends nothing`() {
        commands.permanentlyDelete(listOf(old))
        waitFor("Delete 1 item permanently?")
        assertTrue(isShown("This cannot be undone — the items do not go to the Trash."))
        assertTrue(isShown("old.txt"))
        click("Cancel")
        waitUntilDone()
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `Delete permanently lists at most 10 names and summarises the rest`() {
        val twelve = (1..12).map { HostFileEntry("f$it.txt", "/home/me/f$it.txt", "file", "file", size = 1) }
        commands.permanentlyDelete(twelve)
        waitFor("Delete 12 items permanently?")
        assertTrue(isShown("f1.txt"))
        assertTrue(isShown("f10.txt"))
        assertFalse(isShown("f11.txt"))
        assertTrue(isShown("and 2 more…"))
        click("Cancel")
        waitUntilDone()
    }

    @Test
    fun `Delete permanently sends the delete, and a host with no Trash asks the same way`() {
        server.enqueue(ok("""{"removed":"/home/me/old.txt","permanent":true,"trashed":false}"""))
        commands.permanentlyDelete(listOf(old))
        waitFor("Delete 1 item permanently?")
        click("Delete permanently")
        waitUntilDone()
        assertRequest("DELETE", "/api/fs/delete", """{"path":"/home/me/old.txt","permanent":true}""")

        server.enqueue(refused("NO_TRASH", 400))
        server.enqueue(ok("""{"removed":"/home/me/old.txt","permanent":true,"trashed":false}"""))
        commands.trash(listOf(old))
        waitFor("Delete 1 item permanently?")
        click("Delete permanently")
        waitUntilDone()
        assertRequest("DELETE", "/api/fs/delete", """{"path":"/home/me/old.txt","permanent":false}""")
        assertRequest("DELETE", "/api/fs/delete", """{"path":"/home/me/old.txt","permanent":true}""")
    }

    @Test
    fun `closing a question without an answer skips the item, or declines the delete`() {
        server.enqueue(refused("EEXIST"))
        commands.transfer(listOf("/src/a.txt"), "/home/me", copy = false)
        waitFor(taken)
        pressBackInDialog()
        waitUntilDone()
        assertEquals(1, server.requestCount)
        assertFalse("the dialog is gone", isShown(taken))

        commands.permanentlyDelete(listOf(old))
        waitFor("Delete 1 item permanently?")
        pressBackInDialog()
        waitUntilDone()
        assertEquals("no delete was sent", 1, server.requestCount)
    }

    @Test
    fun `a window that stops hosting the dialogs declines the delete that waits`() {
        commands.permanentlyDelete(listOf(old))
        waitFor("Delete 1 item permanently?")
        compose.runOnUiThread { shown = false }
        compose.waitForIdle()
        waitUntilDone()
        assertEquals("nothing was deleted", 0, server.requestCount)
    }

    @Test
    fun `a window that stops hosting the dialogs skips what waits and asks no more`() {
        server.enqueue(refused("EEXIST"))
        commands.transfer(listOf("/src/a.txt"), "/home/me", copy = false)
        waitFor(taken)
        compose.runOnUiThread { shown = false }
        compose.waitForIdle()
        waitUntilDone()
        assertEquals(1, server.requestCount)

        server.enqueue(refused("EEXIST"))
        commands.transfer(listOf("/src/a.txt"), "/home/me", copy = false)
        waitUntilDone()
        assertFalse("nothing to show it in", isShown(taken))
        assertEquals(2, server.requestCount)

        commands.permanentlyDelete(listOf(old))
        waitUntilDone()
        assertEquals("nothing to ask in, so nothing is deleted for good", 2, server.requestCount)
    }

    @Test
    fun `a second collision waiting behind the open prompt adds and N more to the description`() {
        val prompts = commands.prompts()
        val first = scope.launch { prompts.resolveCollision(HostCollision("/src/a.txt", "/home/me/a.txt", "a.txt", remaining = 0)) }
        waitFor("a.txt")
        assertFalse(isShown("a.txt — and 1 more"))
        val second = scope.launch { prompts.resolveCollision(HostCollision("/src/b.txt", "/home/me/b.txt", "b.txt", remaining = 0)) }
        waitFor("a.txt — and 1 more")
        click("Skip")
        waitFor("b.txt")
        assertFalse(isShown("b.txt — and 1 more"))
        click("Skip")
        compose.waitUntil(10_000) { first.isCompleted && second.isCompleted }
    }

    @Test
    fun `rail buttons expose their label as their accessible content description`() {
        val model = AppModel(ApplicationProvider.getApplicationContext())
        compose.runOnUiThread { sidebarModel = model }
        compose.waitForIdle()
        // ppm/164: this 400 dp rail keeps the open section, Git and Port Forwarding; the rest wait in More.
        for (label in listOf("Chat History", "Git", "Port Forwarding", "More", "Notifications", "Settings")) {
            compose.onNodeWithContentDescription(label).assertExists()
        }
        // The classic rail shows every item at once.
        compose.runOnUiThread { model.setRailClassicPref(true) }
        compose.waitForIdle()
        for (label in listOf("Chat History", "Explorer", "Search", "Teams", "Notifications", "File Explorer", "Settings")) {
            compose.onNodeWithContentDescription(label).assertExists()
        }
        compose.runOnUiThread { model.toggleSidebar() }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Expand sidebar").assertExists()
    }
}
