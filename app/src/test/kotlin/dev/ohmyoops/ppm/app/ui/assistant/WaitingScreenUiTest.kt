package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PHONE = "w400dp-h860dp-xxhdpi"
private const val TABLET = "w1280dp-h900dp-xhdpi"

/** The Waiting screen at the three widths of web's waiting window, chosen by its own width. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class WaitingScreenUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private fun count(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun has(text: String, substring: Boolean = false) =
        composeRule.onAllNodes(hasText(text, substring = substring), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun tap(tag: String) {
        composeRule.onNode(hasTestTag(tag)).performClick()
        composeRule.waitForIdle()
    }

    private fun waitFor(what: () -> Boolean) = composeRule.waitUntil(10_000) {
        composeRule.waitForIdle()
        what()
    }

    private val reportCard = ScriptedAssistantServer.card("r1", "done", project = "api")
    private val decisionCard = ScriptedAssistantServer.card(
        "d1", "needs_decision", payload = """{"rev":3,"options":[{"id":"a","label":"Ship it"},{"id":"b","label":"Wait"}]}""",
    )
    private val approvalCard = ScriptedAssistantServer.card(
        "a1", "approval", payload = """{"requestId":"q1","deciding":{"kind":"bash","title":"Bash","facts":[],"text":"git status","complete":true}}""",
    )

    private fun show(width: Int, mobile: Boolean, vararg open: String, metadata: Map<String, String> = emptyMap()) {
        for ((k, v) in ScriptedAssistantServer.base(open.toList())) server.route(k, v)
        server.route("POST /api/assistant/cards/") { """{"card":null}""" }
        val (model, _) = server.model()
        val tab = WorkspaceTab("waiting", "waiting", "Waiting on you", metadata = JsonObject(metadata.mapValues { JsonPrimitive(it.value) }))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Box(Modifier.width(width.dp).fillMaxSize()) { WaitingScreen(model, tab) }
            }
        }
        composeRule.waitForIdle()
    }

    private fun narrow(width: Int, mobile: Boolean) {
        show(width, mobile, decisionCard, reportCard)
        assertEquals(1, count("waiting-row-d1"))
        assertEquals(0, count("waiting-detail"))
        assertEquals(0, count("waiting-rail"))
        tap("waiting-row-d1")
        assertEquals(1, count("waiting-detail"))
        assertEquals(0, count("waiting-list"))
        assertEquals(true, has("1 of 2"))
        tap("waiting-next")
        assertEquals(true, has("2 of 2"))
        assertEquals(true, has("Body of r1"))
        tap("waiting-back")
        assertEquals(1, count("waiting-list"))
    }

    @Config(qualifiers = PHONE)
    @Test
    fun `a phone shows the list, then one request with its way back`() = narrow(400, mobile = true)

    @Test
    fun `a narrow window on a tablet is narrow too`() = narrow(500, mobile = false)

    @Test
    fun `a medium width keeps a rail beside the request and the rail opens the whole list`() {
        show(800, mobile = false, decisionCard, reportCard)
        assertEquals(1, count("waiting-rail"))
        assertEquals(1, count("waiting-detail"))
        assertEquals(0, count("waiting-list"))
        assertEquals(0, count("waiting-back"))
        tap("waiting-rail-list")
        assertEquals(1, count("waiting-list"))
    }

    @Test
    fun `a wide width shows both and a segment narrows the list`() {
        show(1100, mobile = false, decisionCard, reportCard)
        assertEquals(1, count("waiting-list"))
        assertEquals(1, count("waiting-detail"))
        tap("waiting-segment-reports")
        assertEquals(0, count("waiting-row-d1"))
        assertEquals(1, count("waiting-row-r1"))
        assertEquals(true, has("1 of 1"))
        tap("waiting-segment-all")
        tap("waiting-project-web")
        assertEquals(1, count("waiting-row-d1"))
        assertEquals(0, count("waiting-row-r1"))
    }

    @Test
    fun `an approval cannot be dismissed and says why`() {
        show(1100, mobile = false, approvalCard)
        composeRule.onNode(hasTestTag("waiting-dismiss")).assertIsNotEnabled()
        assertEquals(true, has("This request is answered, not dismissed"))
    }

    @Test
    fun `dismiss sends the revision the card was read at`() {
        show(1100, mobile = false, decisionCard)
        tap("waiting-dismiss")
        waitFor { server.bodyOf("POST /api/assistant/cards/d1/dismiss") != null }
        assertEquals("""{"rev":3}""", server.bodyOf("POST /api/assistant/cards/d1/dismiss"))
    }

    @Test
    fun `a choice is picked first and sent by Send`() {
        show(1100, mobile = false, decisionCard)
        composeRule.onNode(hasText("Ship it") and hasClickAction()).performScrollTo().performClick()
        composeRule.waitForIdle()
        assertNull(server.bodyOf("POST /api/assistant/cards/d1/choose"))
        composeRule.onNode(hasTestTag("assistant-card-choices-send")).performScrollTo().assertIsEnabled().performClick()
        waitFor { server.bodyOf("POST /api/assistant/cards/d1/choose") != null }
    }

    @Test
    fun `reply opens the reply box under the request`() {
        show(1100, mobile = false, decisionCard)
        composeRule.onNode(hasText("Reply") and hasClickAction() and hasAnyAncestor(hasTestTag("waiting-detail"))).performClick()
        composeRule.waitForIdle()
        assertEquals(1, count("assistant-reply-bar"))
    }

    @Test
    fun `the lines about the card are under its body`() {
        val card = ScriptedAssistantServer.card(
            "d2", "needs_decision", ""","heldBehind":2""",
            payload = """{"userSaid":[{"at":7,"text":"ship on Friday"}],"supersedes":[{"id":"w","title":"Old plan"}],
                |"handedTo":{"state":"not_handed","reason":"no manager","projectName":"web","to":"manager"}}""".trimMargin(),
        )
        show(1100, mobile = false, card)
        composeRule.onNode(hasTestTag("waiting-held-behind")).performScrollTo().assertIsDisplayed()
        assertEquals(true, has("You said before", substring = true))
        assertEquals(true, has("Previous card", substring = true))
        assertEquals(1, count("waiting-handed-to"))
    }

    @Test
    fun `the tab's kind filters the list and a card that left the list is read alone`() {
        server.route("GET /api/assistant/cards/gone") {
            """{"card":""" + ScriptedAssistantServer.card("gone", "needs_decision", status = "answered") + "}"
        }
        show(1100, mobile = false, decisionCard, reportCard, metadata = mapOf("waitingCard" to "gone", "waitingRequest" to "1"))
        waitFor { has("Body of gone") }
        assertEquals(true, has("Finished request"))
    }

    @Test
    fun `the tab's kind is applied`() {
        show(1100, mobile = false, decisionCard, reportCard, metadata = mapOf("waitingKind" to "reports", "waitingRequest" to "1"))
        assertEquals(0, count("waiting-row-d1"))
        assertEquals(1, count("waiting-row-r1"))
    }

    @Test
    fun `nothing waiting says so`() {
        show(1100, mobile = false)
        assertEquals(true, has("You're all caught up"))
    }

    private fun replyCard(unread: Boolean, state: String = "blocked") = ScriptedAssistantServer.card(
        "o1", "needs_decision",
        extra = ""","replyRequests":[{"id":"q","cardId":"o1","state":"$state","reply":"Check the host","result":"Cannot reach it",
            |"resultCard":"r9","createdAt":1000,"updatedAt":2000,"unread":$unread,"userNotified":true}]""".trimMargin(),
    )

    @Test
    fun `a card's reply request shows where it stands and each of its controls reaches the server`() {
        server.route("POST /api/assistant/cards/o1/replies/q/read") { """{"card":""" + replyCard(unread = false) + "}" }
        server.route("POST /api/assistant/cards/o1/replies/q/retry") { """{"card":""" + replyCard(unread = false, state = "pending") + "}" }
        server.route("POST /api/assistant/cards/o1/replies/q/close") { """{"card":""" + replyCard(unread = false, state = "closed") + "}" }
        show(1100, mobile = false, replyCard(unread = true))
        assertEquals(true, has("Your request", substring = true))
        assertEquals(true, has("Check the host"))
        assertEquals(true, has("Result blocked \u00B7 New"))
        assertEquals(true, has("Cannot reach it"))
        assertEquals(true, has("Linked result card"))
        assertEquals(true, has("Still waiting. Automatic reminders have stopped."))

        fun press(tag: String) {
            composeRule.onNode(hasTestTag(tag)).performScrollTo().performClick()
            composeRule.waitForIdle()
        }
        press("assistant-reply-read-q")
        waitFor { has("Result blocked") }
        assertEquals(0, count("assistant-reply-read-q"))
        press("assistant-reply-retry-q")
        waitFor { has("Waiting for result") }
        press("assistant-reply-close-q")
        waitFor { has("Closed") }
        assertEquals(0, count("assistant-reply-close-q"))
    }
}
