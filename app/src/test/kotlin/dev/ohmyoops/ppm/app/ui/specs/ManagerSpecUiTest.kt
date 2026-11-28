package dev.ohmyoops.ppm.app.ui.specs

import android.app.Application
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.CollabApprovalCard
import dev.ohmyoops.ppm.chat.LocalPpmApprovals
import dev.ohmyoops.ppm.chat.PpmApprovals
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ProjectInfo
import dev.ohmyoops.ppm.protocol.SessionCollabAnswer
import dev.ohmyoops.ppm.protocol.SessionCollabApprovalInput
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

private const val TABLET = "w1280dp-h900dp-xhdpi"
private const val PHONE = "w400dp-h840dp-xhdpi"

/**
 * A project's manager chat managing its specs (web fce1bed5e): the card that asks for the right,
 * and a document it approved, named in the Spec pane with Undo — on a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class ManagerSpecUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val seen = CopyOnWriteArrayList<String>()

    /** Whether the manager's approval of requirements.md still stands. */
    @Volatile private var byManager = true

    private fun view(): String {
        val approvals = if (byManager) """{"requirements":{"at":"x","by":{"kind":"manager","sessionId":"m1","reason":"Matches the plan"}}}""" else "{}"
        val status = if (byManager) "approved" else "draft"
        return """{"slug":"login","title":"Login flow","kind":"feature","workflow":"requirements-first","checks":"standard",
            "current":"design","order":["requirements","design","tasks"],
            "phases":{"requirements":{"status":"$status","file":"specs/login/requirements.md","issues":[],"text":"# Login needs","submitted":${!byManager},"approveBlocked":null},
            "design":{"status":"missing","file":"specs/login/design.md","issues":[],"text":null,"submitted":false,"approveBlocked":null},
            "tasks":{"status":"missing","file":"specs/login/tasks.md","issues":[],"text":null,"submitted":false,"approveBlocked":null}},
            "approvals":$approvals,
            "waves":{"waves":[],"moved":[],"optional":[],"issues":[]},"tasks":[],
            "suite":null,"run":null,"runLive":false,"sessionId":"s-1","updatedAt":"2026-11-11T08:00:00.000Z"}"""
    }

    private fun ok(data: String) = MockResponse.Builder().addHeader("Connection", "close").body("""{"ok":true,"data":$data}""").build()

    private fun model(): AppModel {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.url.encodedPath
                seen += request.method + " " + path
                return when {
                    path == "/api/project/p/specs/login/undo-manager-approval/requirements" -> {
                        byManager = false
                        ok("""{"message":"requirements.md waits for your review again.","spec":${view()}}""")
                    }
                    path == "/api/project/p/specs/login" -> ok(view())
                    else -> MockResponse.Builder().code(404).addHeader("Connection", "close").build()
                }
            }
        }
        server.start()
        return AppModel(ApplicationProvider.getApplicationContext<Application>()).apply {
            api = ApiClient(server.url("/"), "secret")
            selectedProject = "p"
            projects = listOf(ProjectInfo(name = "p", path = "/repo"))
        }
    }

    @After
    fun stop() {
        server.close()
    }

    private fun waitFor(condition: () -> Boolean) = composeRule.waitUntil(5_000L) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        condition()
    }

    private fun count(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun shows(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun approvedByManager(mobile: Boolean) {
        val model = model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Box(Modifier.size(if (mobile) 400.dp else 900.dp, 800.dp)) {
                    SpecDetail(model, "p", "login", onOpenChat = { _, _ -> })
                }
            }
        }
        waitFor { count("phone-spec-screen") > 0 && shows("Login flow") }
        // The document the manager approved, picked from the stepper.
        composeRule.onNodeWithTag("phone-spec-step:requirements", useUnmergedTree = true).performClick()
        waitFor { shows("Approved by manager — Matches the plan") }
        composeRule.onNodeWithTag("phone-spec-undo-manager", useUnmergedTree = true).performClick()
        waitFor { seen.contains("POST /api/project/p/specs/login/undo-manager-approval/requirements") }
        waitFor { !shows("Approved by manager") }
        assertEquals(0, count("phone-spec-undo-manager"))
    }

    @Test
    fun `a document the manager approved says so, with its reason, and Undo takes it back (tablet)`() = approvedByManager(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `a document the manager approved says so, with its reason, and Undo takes it back (phone)`() = approvedByManager(mobile = true)

    private val answers = mutableListOf<Pair<String, SessionCollabAnswer>>()
    private val approvals = object : PpmApprovals {
        override suspend fun answerCollab(requestId: String, answer: SessionCollabAnswer) {
            answers += requestId to answer
        }

        override suspend fun answerDb(requestId: String, approved: Boolean, password: String?) = Unit
    }

    private fun grantCard(mobile: Boolean) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalPpmApprovals provides approvals) {
                    CollabApprovalCard("sm-1", SessionCollabApprovalInput.SpecManager("ppm"))
                }
            }
        }
        composeRule.onNodeWithText("The manager chat asks to manage specs in ppm").assertExists()
        assertTrue(shows("It could then do everything you can do in the Spec pane for this project's specs"))
        composeRule.onNodeWithText("Resetting a task in Thorough unlocks its locked tests, so the task's chat can change them.").assertExists()
        composeRule.onNodeWithText("Allow lasts until you revoke it in Settings → PPM Assistant, where every action it takes is listed.").assertExists()
        // Answered once or not at all: no "for this session".
        assertTrue(composeRule.onAllNodes(hasText("Allow for this session"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Deny").assertExists()
        composeRule.onNodeWithText("Allow once").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("sm-1" to SessionCollabAnswer.ALLOW_ONCE), answers)
    }

    @Test
    fun `the card asking for the right says what it allows (tablet)`() = grantCard(mobile = false)

    @Test
    @Config(qualifiers = PHONE)
    fun `the card asking for the right says what it allows (phone)`() = grantCard(mobile = true)
}
