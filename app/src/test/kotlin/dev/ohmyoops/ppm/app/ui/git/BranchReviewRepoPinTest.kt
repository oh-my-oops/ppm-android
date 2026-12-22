package dev.ohmyoops.ppm.app.ui.git

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.files.installBlankFileIcons
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A Branch Review tab in a project folder holding several repositories: the repository is the
 * tab's own (its `repo` metadata). Picking one there never moves Source Control's choice.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1024dp-h768dp-xhdpi")
class BranchReviewRepoPinTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val branchReads = CopyOnWriteArrayList<String>()
    private lateinit var model: AppModel

    @Before
    fun connect() {
        installBlankFileIcons()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path.endsWith("/git/repos") -> ok(
                        """{"projectPath":"/w/demo","rootIsRepo":false,"repos":[""" +
                            """{"path":"/w/demo/api","name":"api-svc","relative":"api"},{"path":"/w/demo/web","name":"web-app","relative":"web"}]}""",
                    )
                    path.endsWith("/git/branches") -> {
                        branchReads += request.url.queryParameter("repo").orEmpty()
                        ok("""[{"name":"main","current":true,"remote":false,"commit":"1111111"}]""")
                    }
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

    private fun reviewTab(repo: String?) = WorkspaceTab(
        id = "branch-review:demo",
        type = "branch-review",
        title = "Branch Review",
        projectId = "demo",
        metadata = buildJsonObject {
            put("projectName", JsonPrimitive("demo"))
            if (repo != null) put("repo", JsonPrimitive(repo))
        },
    )

    private fun pinnedReadsItsOwn(mobile: Boolean) {
        model.chooseGitRepo("demo", "/w/demo/api")
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                BranchReviewBody(model = model, tab = reviewTab("/w/demo/web"))
            }
        }
        // The tab reads the repository it was opened on; Source Control's choice stays where it was.
        composeRule.waitUntil(5_000) { branchReads.isNotEmpty() }
        assertEquals("/w/demo/web", branchReads.first())
        assertEquals("/w/demo/api", model.gitChosenRepoPath["demo"])
        composeRule.onNodeWithText("web-app", useUnmergedTree = true).assertExists()
    }

    /**
     * A tab whose repository is no longer listed asks again, never borrowing Source Control's, and
     * the pick is written to this tab alone, without the pair of the other repository.
     */
    private fun pickStaysWithTheTab(mobile: Boolean) {
        model.chooseGitRepo("demo", "/w/demo/api")
        var tab by mutableStateOf(reviewTab("/w/demo/gone"))
        val writes = CopyOnWriteArrayList<Map<String, JsonElement?>>()
        val titles = CopyOnWriteArrayList<String?>()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                BranchReviewBody(
                    model = model,
                    tab = tab,
                    write = { title, changes ->
                        titles += title
                        writes += changes
                        tab = tab.copy(metadata = JsonObject((tab.metadata + changes).mapNotNull { (k, v) -> v?.let { k to it } }.toMap()))
                    },
                )
            }
        }
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("web-app", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue("nothing is read or written before a pick", branchReads.isEmpty() && writes.isEmpty())
        composeRule.onNodeWithText("web-app", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) { branchReads.contains("/w/demo/web") }
        assertEquals(mapOf("repo" to JsonPrimitive("/w/demo/web"), "base" to null, "head" to null), writes.first())
        assertEquals("the old pair's title goes with it", "Branch Review", titles.first())
        assertEquals("/w/demo/api", model.gitChosenRepoPath["demo"])
    }

    @Test
    fun `tablet - a Branch Review works in its own repository`() = pinnedReadsItsOwn(mobile = false)

    @Test
    @Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
    fun `phone - a Branch Review works in its own repository`() = pinnedReadsItsOwn(mobile = true)

    @Test
    fun `tablet - a pick in the tab is the tab's alone`() = pickStaysWithTheTab(mobile = false)

    @Test
    @Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
    fun `phone - a pick in the tab is the tab's alone`() = pickStaysWithTheTab(mobile = true)
}
