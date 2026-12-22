package dev.ohmyoops.ppm.app.ui.git

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.LocalWindowContentVisible
import dev.ohmyoops.ppm.app.ui.files.installBlankFileIcons
import dev.ohmyoops.ppm.app.ui.phone.git.PhoneGitTabBodyHost
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.git.BranchReviewState
import dev.ohmyoops.ppm.state.workspace.LayoutStorage
import dev.ohmyoops.ppm.state.workspace.NewTab
import dev.ohmyoops.ppm.state.workspace.PanelLayout
import dev.ohmyoops.ppm.state.workspace.WorkspaceStore
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import dev.ohmyoops.ppm.state.workspace.branchReviewMetadata
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** Branch Review as the web has it since ppm/238: several comparisons, and uncommitted changes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1024dp-h768dp-xhdpi")
class BranchReviewTabsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val diffs = CopyOnWriteArrayList<String>()
    private val contents = CopyOnWriteArrayList<String>()
    private lateinit var model: AppModel
    private lateinit var store: WorkspaceStore

    /** `old`: no `uncommitted` in answers; `new`: answers what was asked; `refuses`: always false. */
    @Volatile private var mode = "new"
    @Volatile private var checkedOut = "feat/x"
    @Volatile private var branchesFail = false
    @Volatile private var diffsFail = false
    @Volatile private var diffDelayMs = 0L
    @Volatile private var container = false

    @Before
    fun connect() {
        installBlankFileIcons()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.url
                return when {
                    url.encodedPath.endsWith("/git/repos") && container -> ok(
                        """{"root":"/w/demo","rootIsRepo":false,"repos":[{"path":"/w/demo/services/api","name":"api","relative":"services/api"}]}""",
                    )
                    url.encodedPath.endsWith("/git/repos") ->
                        ok("""{"root":"/w/demo","rootIsRepo":true,"repos":[{"path":"/w/demo","name":"demo","relative":"."}]}""")
                    url.encodedPath.endsWith("/git/branches") -> if (branchesFail) {
                        MockResponse.Builder().code(500).body("""{"ok":false,"error":"no branches"}""").build()
                    } else {
                        ok(listOf("main", "feat/x", "feat/y").joinToString(",", "[", "]") {
                            """{"name":"$it","current":${it == checkedOut},"remote":false,"commit":"1111111"}"""
                        })
                    }
                    url.encodedPath.endsWith("/git/branch-diff") -> {
                        diffs += url.encodedQuery.orEmpty()
                        if (diffsFail) return MockResponse.Builder().code(500).body("""{"ok":false,"error":"no diff"}""").build()
                        val asked = url.queryParameter("uncommitted")
                        val field = when {
                            asked == null || mode == "old" -> ""
                            mode == "refuses" -> ""","uncommitted":false"""
                            else -> ""","uncommitted":${asked == "1"}"""
                        }
                        val body = """{"base":"${url.queryParameter("base")}","head":"${url.queryParameter("head")}","mode":"three-dot",""" +
                            """"mergeBase":"1111111","headCommit":"2222222","omitted":0,"files":[{"path":"a.txt","status":"M",""" +
                            """"additions":1,"deletions":1,"binary":false,"blob":"b1"}]$field}"""
                        MockResponse.Builder().addHeader("Content-Type", "application/json")
                            .headersDelay(diffDelayMs, TimeUnit.MILLISECONDS)
                            .body("""{"ok":true,"data":$body}""").build()
                    }
                    url.encodedPath.endsWith("/git/file-full-diff") -> {
                        contents += url.encodedQuery.orEmpty()
                        ok("""{"original":"one\n","modified":"two\n","binary":false,"originalSize":4,"modifiedSize":4}""")
                    }
                    url.encodedPath.startsWith("/ws/") -> MockResponse.Builder().code(503).build()
                    else -> ok("{}")
                }
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "tok")
        model.selectedProject = "demo"
    }

    @After
    fun disconnect() = server.close()

    private fun ok(data: String) = MockResponse.Builder().addHeader("Content-Type", "application/json").body("""{"ok":true,"data":$data}""").build()

    private fun workspace(mobile: Boolean) {
        val saved = HashMap<String, PanelLayout>()
        store = WorkspaceStore(
            storage = object : LayoutStorage {
                override fun load(project: String): PanelLayout? = saved[project]
                override fun save(project: String, layout: PanelLayout) {
                    saved[project] = layout
                }
            },
            isMobile = { mobile },
        )
        store.switchProject("demo")
        AppModel::class.java.getDeclaredField("workspace").apply { isAccessible = true }.set(model, store)
        model.setWindowWide(!mobile)
    }

    private fun open(base: String, head: String, uncommitted: Boolean = false): String =
        store.openTab(NewTab("branch-review", "Branch Review", "demo", branchReviewMetadata("demo", null, base, head, uncommitted)))

    private fun tab(id: String): WorkspaceTab = store.state.value.panelOf(id)!!.tab(id)!!

    private fun metadata(id: String, key: String) = BranchReviewState.text(tab(id).metadata, key)

    private var shownId by mutableStateOf("")
    private var onScreen by mutableStateOf(true)

    private fun show(id: String, mobile: Boolean) {
        shownId = id
        composeRule.setContent {
            val state by store.state.collectAsState()
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalWindowContentVisible provides onScreen) {
                    val current = state.panelOf(shownId)!!.tab(shownId)!!
                    if (mobile) PhoneGitTabBodyHost(model, current) else androidx.compose.runtime.key(current.id) { BranchReviewBody(model, current) }
                }
            }
        }
    }

    private fun has(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun says(text: String) = composeRule.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** Idles the main looper too: a condition on the store or the server's log reads no semantics, which would have. */
    private fun await(what: () -> Boolean) = composeRule.waitUntil(10_000) {
        shadowOf(Looper.getMainLooper()).idle()
        what()
    }

    /** A state write from the test, announced at once: the recomposer may not hear of it otherwise. */
    private fun onUi(write: () -> Unit) = composeRule.runOnIdle {
        write()
        Snapshot.sendApplyNotifications()
    }

    /** Lets effects and requests run for a while, to show that nothing more happens. */
    private fun settle() {
        repeat(20) {
            composeRule.mainClock.advanceTimeBy(200)
            Thread.sleep(20)
            composeRule.waitForIdle()
        }
    }

    private fun checkboxReadsTheWorkingFile(mobile: Boolean) {
        workspace(mobile)
        val id = open("main", "feat/x")
        show(id, mobile)
        await { has("branch-review-uncommitted") }
        composeRule.onNodeWithTag("branch-review-uncommitted").assertIsOff()
        assertTrue(diffs.first().endsWith("uncommitted=0"))
        await { contents.isNotEmpty() }
        assertTrue("the committed side has a ref2", "ref2=2222222" in contents.first())
        contents.clear()

        composeRule.onNodeWithTag("branch-review-uncommitted").performClick()
        await { diffs.any { it.endsWith("uncommitted=1") } && contents.isNotEmpty() }
        composeRule.onNodeWithTag("branch-review-uncommitted").assertIsOn()
        assertEquals(JsonPrimitive(true), tab(id).metadata["uncommitted"])
        assertTrue("the working file is read without ref2", contents.none { "ref2" in it })

        composeRule.onNodeWithTag("branch-review-uncommitted").performClick()
        await { tab(id).metadata["uncommitted"] == null }
    }

    @Test
    fun `tablet - the box asks for the working tree and the viewer follows the answer`() = checkboxReadsTheWorkingFile(mobile = false)

    @Test
    @Config(sdk = [34], qualifiers = "w390dp-h840dp-xhdpi")
    fun `phone - the box asks for the working tree and the viewer follows the answer`() = checkboxReadsTheWorkingFile(mobile = true)

    private fun oldServerHasNoBox(mobile: Boolean) {
        mode = "old"
        workspace(mobile)
        val id = open("main", "feat/x", uncommitted = true)
        show(id, mobile)
        await { has("branch-review-file-a.txt") || has("git-diff-viewer") }
        settle()
        assertTrue(!has("branch-review-uncommitted"))
        assertTrue(!has("branch-review-uncommitted-note"))
        assertTrue("the viewer compares commits", contents.all { "ref2=2222222" in it })
    }

    @Test
    fun `tablet - an older server shows no box, even on a tab that asked`() = oldServerHasNoBox(mobile = false)

    @Test
    @Config(sdk = [34], qualifiers = "w390dp-h840dp-xhdpi")
    fun `phone - an older server shows no box, even on a tab that asked`() = oldServerHasNoBox(mobile = true)

    @Test
    fun `a head that is not checked out sends no param`() {
        workspace(mobile = false)
        show(open("main", "feat/y", uncommitted = true), mobile = false)
        await { diffs.isNotEmpty() }
        settle()
        assertTrue(diffs.none { "uncommitted" in it })
        assertTrue(!has("branch-review-uncommitted"))
    }

    @Test
    fun `a refused working tree says so and does not keep asking`() {
        mode = "refuses"
        workspace(mobile = false)
        show(open("main", "feat/x", uncommitted = true), mobile = false)
        await { has("branch-review-uncommitted-note") }
        settle()
        val asked = diffs.size
        settle()
        assertEquals(asked, diffs.size)
        assertTrue(asked <= 2)
        composeRule.onNodeWithTag("branch-review-uncommitted").assertIsOn()
        await { contents.isNotEmpty() }
        assertTrue(contents.all { "ref2=2222222" in it })
    }

    @Test
    fun `a failed branch list still loads the saved pair`() {
        branchesFail = true
        workspace(mobile = false)
        show(open("main", "feat/x", uncommitted = true), mobile = false)
        await { has("branch-review-file-a.txt") || has("git-diff-viewer") }
        // The diff loaded; the failure stays on screen beside it.
        settle()
        assertTrue(has("branch-review-error"))
        assertTrue(diffs.none { "uncommitted" in it })
    }

    @Test
    fun `edits while on are read one at a time`() {
        workspace(mobile = false)
        show(open("main", "feat/x", uncommitted = true), mobile = false)
        await { diffs.size == 1 && has("branch-review-uncommitted") }
        diffDelayMs = 300
        repeat(10) {
            model.notifyGitChanged("demo")
            composeRule.mainClock.advanceTimeBy(100)
            Thread.sleep(10)
        }
        await { diffs.size >= 2 }
        settle()
        assertTrue("ten edits made ${diffs.size - 1} reads", diffs.size in 2..3)
    }

    @Test
    fun `a tab back on screen reads the working tree again`() {
        workspace(mobile = false)
        show(open("main", "feat/x", uncommitted = true), mobile = false)
        await { diffs.size == 1 && has("branch-review-uncommitted") }
        onUi { onScreen = false }
        composeRule.waitForIdle()
        model.notifyGitChanged("demo")
        settle()
        assertEquals("nothing is read off screen", 1, diffs.size)
        onUi { onScreen = true }
        await { diffs.size == 2 }
    }

    @Test
    fun `a tab whose read failed reads again when it is back on screen`() {
        workspace(mobile = false)
        show(open("main", "feat/x", uncommitted = true), mobile = false)
        await { diffs.size == 1 && has("branch-review-uncommitted") }
        diffsFail = true
        model.notifyGitChanged("demo")
        await { has("branch-review-error") }
        onUi { onScreen = false }
        composeRule.waitForIdle()
        diffsFail = false
        val asked = diffs.size
        onUi { onScreen = true }
        await { diffs.size > asked && !has("branch-review-error") }
    }

    @Test
    fun `the socket coming back reads the working tree once`() {
        workspace(mobile = false)
        AppModel::class.java.getDeclaredMethod("startEvents", ApiClient::class.java).apply { isAccessible = true }.invoke(model, model.api)
        show(open("main", "feat/x", uncommitted = true), mobile = false)
        await { diffs.size == 1 && has("branch-review-uncommitted") }
        settle()
        onUi { model.events!!.onReady!!.invoke() }
        await { diffs.size == 2 }
        settle()
        assertEquals(2, diffs.size)
    }

    @Test
    fun `the default pair and the title are pinned only by a tab on screen`() {
        workspace(mobile = false)
        val id = open("", "")
        onUi { onScreen = false }
        show(id, mobile = false)
        await { diffs.isNotEmpty() }
        settle()
        assertNull(metadata(id, "base"))
        assertEquals("Branch Review", tab(id).title)
        onUi { onScreen = true }
        await { metadata(id, "head") == "feat/x" }
        assertEquals("main", metadata(id, "base"))
        assertEquals("main ← feat/x", tab(id).title)
    }

    private fun twoComparisonsKeepTheirOwn(mobile: Boolean) {
        workspace(mobile)
        val first = open("main", "feat/x")
        val second = open("main", "feat/y")
        assertNotEquals(first, second)
        show(first, mobile)
        await { tab(first).title == "main ← feat/x" && diffs.any { "head=feat%2Fx" in it } }
        onUi { shownId = second }
        await { tab(second).title == "main ← feat/y" && diffs.any { "head=feat%2Fy" in it } }
        settle()
        assertEquals("feat/x", metadata(first, "head"))
        assertEquals("feat/y", metadata(second, "head"))
        assertTrue("the other head is not checked out", !has("branch-review-uncommitted"))
        onUi { shownId = first }
        await { has("branch-review-uncommitted") && says("feat/x") }
    }

    @Test
    fun `tablet - two comparisons keep their own pair`() = twoComparisonsKeepTheirOwn(mobile = false)

    @Test
    @Config(sdk = [34], qualifiers = "w390dp-h840dp-xhdpi")
    fun `phone - two comparisons keep their own pair`() = twoComparisonsKeepTheirOwn(mobile = true)

    private fun newComparisonCopies(mobile: Boolean) {
        workspace(mobile)
        val first = open("main", "feat/x", uncommitted = true)
        show(first, mobile)
        await { has("branch-review-new") && has("branch-review-uncommitted") }
        composeRule.onNodeWithTag("branch-review-new").performClick()
        composeRule.waitForIdle()
        val all = store.state.value.panels.values.flatMap { it.tabs }.filter { it.type == "branch-review" }
        assertEquals(2, all.size)
        val copy = all.single { it.id != first }
        assertEquals(tab(first).metadata.kept(), copy.metadata.kept())
        if (mobile) assertEquals(copy.id, model.phoneTabVisit?.tabId) else assertNull(model.phoneTabVisit)
    }

    private fun JsonObject.kept() = filterKeys { it != "reviewId" && it != "lastActiveAt" }

    @Test
    fun `tablet - New comparison opens a copy`() = newComparisonCopies(mobile = false)

    @Test
    @Config(sdk = [34], qualifiers = "w390dp-h840dp-xhdpi")
    fun `phone - New comparison opens a copy and shows it`() = newComparisonCopies(mobile = true)

    @Test
    fun `Review branch focuses the default pair's tab and leaves other comparisons alone`() {
        workspace(mobile = false)
        val other = open("main", "feat/y")
        composeRule.setContent {}
        fun reviews() = store.state.value.panels.values.flatMap { it.tabs }.filter { it.type == "branch-review" }
        model.openBranchReviewTab("demo")
        await { reviews().size == 2 }
        val opened = reviews().single { it.id != other }
        assertEquals("main ← feat/x", opened.title)
        store.setActiveTab(other)
        model.openBranchReviewTab("demo")
        await { store.state.value.panelOf(opened.id)?.activeTabId == opened.id }
        assertEquals(2, reviews().size)
        assertEquals("feat/y", metadata(other, "head"))
    }

    @Test
    fun `an old tab in a container folder pins its repository, names it and keeps its ticks apart`() {
        container = true
        workspace(mobile = false)
        val id = store.openTab(
            NewTab("branch-review", "Branch Review", "demo", JsonObject(mapOf("projectName" to JsonPrimitive("demo")))),
        )
        assertEquals("branch-review:demo", id)
        model.branchReviewStore.saveReviewed(BranchReviewState.reviewKey("demo", "main", "feat/x"), mapOf("a.txt" to "b1"))
        show(id, mobile = false)
        await { tab(id).title == "main ← feat/x · services/api" && has("branch-review-progress") && says("1/1 reviewed") }
        assertEquals("/w/demo/services/api", metadata(id, "repo"))
        assertEquals("main", metadata(id, "base"))
        assertEquals("feat/x", metadata(id, "head"))
        assertEquals("the tab keeps the id it had", id, tab(id).id)
    }
}
