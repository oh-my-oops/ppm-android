package dev.ohmyoops.ppm.app.ui.git

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.files.installBlankFileIcons
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * An empty Branch Review (`branch-review-tab.tsx`, local 9b5d24e71) says the head has no changes
 * since it branched from the base, not that the two trees are identical.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1024dp-h768dp-xhdpi")
class BranchReviewEmptyTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private lateinit var model: AppModel

    @Before
    fun connect() {
        installBlankFileIcons()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                return when {
                    path.endsWith("/git/repos") -> ok("""{"projectPath":"/w/demo","rootIsRepo":true,"repos":[{"path":"/w/demo","name":"demo","relative":""}]}""")
                    path.endsWith("/git/branches") -> ok(
                        """[{"name":"main","current":false,"remote":false,"commit":"1111111"},{"name":"feature","current":true,"remote":false,"commit":"1111111"}]""",
                    )
                    path.endsWith("/git/branch-diff") ->
                        ok("""{"base":"main","head":"feature","mode":"three-dot","mergeBase":"1111111","headCommit":"1111111","omitted":0,"files":[]}""")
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

    private fun ok(data: String) = MockResponse.Builder().addHeader("Content-Type", "application/json").body("{\"ok\":true,\"data\":$data}").build()

    private fun shown(text: String) = composeRule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun emptyReviewSaysNoChanges(mobile: Boolean) {
        val tab = WorkspaceTab(
            id = "branch-review:demo",
            type = "branch-review",
            title = "Branch Review",
            projectId = "demo",
            metadata = buildJsonObject {
                put("projectName", JsonPrimitive("demo"))
                put("base", JsonPrimitive("main"))
                put("head", JsonPrimitive("feature"))
            },
        )
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { BranchReviewBody(model = model, tab = tab) }
        }
        if (mobile) {
            // The phone lists the files in a dialog its Files button opens.
            composeRule.waitUntil(5_000) { shown("0 files") }
            composeRule.onNodeWithTag("branch-review-files-btn").performClick()
        }
        composeRule.waitUntil(5_000) {
            shown("feature has no changes since it branched from main. Uncommitted changes are not part of a branch review.")
        }
        assertFalse(shown("identical trees"))
    }

    @Test
    fun `tablet - an empty review says the branch has no changes since it branched`() = emptyReviewSaysNoChanges(mobile = false)

    @Test
    @Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
    fun `phone - an empty review says the branch has no changes since it branched`() = emptyReviewSaysNoChanges(mobile = true)

    @Test
    fun `with no branch picked yet it names neither`() {
        assertEquals(
            "This branch has no changes since it branched from the base. Uncommitted changes are not part of a branch review.",
            branchReviewEmptyText("", ""),
        )
    }
}
