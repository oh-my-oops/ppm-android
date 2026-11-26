package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PHONE = "w400dp-h860dp-xxhdpi"
private const val TABLET = "w1280dp-h900dp-xhdpi"

/**
 * A chat's approval and question mirrored as Assistant cards, and card withdrawal (web 380987834,
 * b59dbb05b, e8e789458, 8648958bf, e7e656fd0, f7e2cea78, d7fcd704f), each on a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class AssistantMirrorCardsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private fun node(text: String) = composeRule.onNode(hasText(text), useUnmergedTree = true)

    private fun has(text: String, substring: Boolean = false) =
        composeRule.onAllNodes(hasText(text, substring = substring), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun parse(json: String) = AssistantCard.from(WireJson.parse(json))!!

    private fun show(mobile: Boolean, open: List<String> = emptyList(), vararg cards: String): AppModel {
        for ((k, v) in ScriptedAssistantServer.base(open)) server.route(k, v)
        server.route("POST /api/assistant/cards/") { """{"card":null}""" }
        val (model, _) = server.model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { for (c in cards) AssistantCardView(model, parse(c)) }
            }
        }
        composeRule.waitForIdle()
        return model
    }

    private fun approval(id: String, payload: String, extra: String = "") =
        ScriptedAssistantServer.card(id, "approval", extra, payload = payload)

    private val deciding = """"deciding":{"kind":"bash","title":"Bash","facts":[],"text":"git status","complete":true}"""

    // A queued card shows that it waits, with nothing to press; one stood still says since when.

    private fun queued(mobile: Boolean) {
        show(
            mobile, emptyList(),
            approval("a1", """{"requestId":"r1","queued":true,$deciding}""", ""","outbound":"sent""""),
            approval("a2", """{"requestId":"r2","waitingSince":1000,"scheduledTurn":true,$deciding}""", ""","outbound":"held""""),
        )
        node("Waiting behind another card").assertIsDisplayed()
        node("Waits behind another card of this chat: answer that one first.").assertIsDisplayed()
        assertEquals(1, composeRule.onAllNodes(hasText("Allow") and hasClickAction()).fetchSemanticsNodes().size)
        // A queued card says nothing of Telegram yet; the one in front does.
        assertTrue(!has("Sent to Telegram"))
        node("Held for the end of quiet hours").assertIsDisplayed()
        assertTrue(has("A scheduled run of this chat has stood still waiting since", substring = true))
    }

    @Test
    fun `a queued card has nothing to press and an overdue one says since when on a tablet`() = queued(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a queued card has nothing to press and an overdue one says since when on a phone`() = queued(mobile = true)

    // Allow & remember allows this request and remembers its kind.

    private fun remember(mobile: Boolean) {
        show(mobile, emptyList(), approval("a1", """{"requestId":"r1","remember":{"label":"Run `git status`","suggest":true},$deciding}"""))
        node("You have allowed this 3 times. Remember it?").assertIsDisplayed()
        assertTrue(has("Run `git status`", substring = true))
        composeRule.onNodeWithTag("remember-approval").assertHeightIsEqualTo(if (mobile) 26.dp else 28.dp)
        // The card's own buttons keep the button standard too.
        val allow = composeRule.onNode(hasText("Allow") and hasClickAction())
        assertEquals((if (mobile) 26f else 28f), allow.getUnclippedBoundsInRoot().height.value, 0.01f)
        composeRule.onNodeWithTag("remember-approval").performClick()
        composeRule.waitUntil(5_000) { server.bodyOf("POST /api/assistant/cards/a1/answer") != null }
        val body = server.bodyOf("POST /api/assistant/cards/a1/answer")!!
        assertTrue(body, body.contains("\"decision\":\"allow\"") && body.contains("\"remember\":true"))
    }

    @Test
    fun `Allow and remember sends remember on a tablet`() = remember(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `Allow and remember sends remember on a phone`() = remember(mobile = true)

    // A Design chat's card and an MCP sign-in are answered elsewhere.

    private fun inPpm(mobile: Boolean) {
        show(
            mobile, emptyList(),
            approval("d1", """{"requestId":"r1","answerInPpm":"design","design":{"slug":"landing"},"chat":{"title":"Landing","providerId":"claude"}}"""),
            approval("m1", """{"requestId":"r2","answerInPpm":"mcp_sign_in","mcpServer":"slack"}"""),
        )
        node("Needs you in the design").assertIsDisplayed()
        node("Answer it in the design: a Design chat is answered beside its canvas.").assertIsDisplayed()
        node("Needs a sign-in").assertIsDisplayed()
        assertEquals(2, composeRule.onAllNodes(hasText("Open in PPM"), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `design and sign-in cards say where they are answered on a tablet`() = inPpm(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `design and sign-in cards say where they are answered on a phone`() = inPpm(mobile = true)

    // A mirrored question is answered with the chat's own form: Other, several choices, Skip.

    private val questions = """{"requestId":"r1","questions":[
        |{"id":"q1","question":"Which DB?","options":[{"label":"Postgres"},{"label":"SQLite"}],"allowsFreeText":true},
        |{"id":"q2","question":"Which tests?","multiSelect":true,"options":[{"label":"unit"},{"label":"e2e"}]}]}""".trimMargin()

    private fun question(mobile: Boolean) {
        show(mobile, emptyList(), ScriptedAssistantServer.card("q", "question", payload = questions))
        composeRule.onNodeWithTag("assistant-card-question-form").assertIsDisplayed()
        // The first takes typed text.
        composeRule.onNode(hasSetTextAction()).performTextInput("DuckDB")
        node("Next →").performScrollTo().performClick()
        // The second takes no typed text, and several choices.
        assertTrue(composeRule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
        node("unit").performClick()
        node("e2e").performClick()
        node("Submit ✓").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { server.bodyOf("POST /api/assistant/cards/q/answer") != null }
        val body = WireJson.parse(server.bodyOf("POST /api/assistant/cards/q/answer")!!).toString()
        assertTrue(body, body.contains("\"q1\":[\"DuckDB\"]"))
        assertTrue(body, body.contains("\"q2\":[\"unit\",\"e2e\"]"))
    }

    @Test
    fun `a mirrored question is answered with Other and several choices on a tablet`() = question(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a mirrored question is answered with Other and several choices on a phone`() = question(mobile = true)

    private fun skipAndSecret(mobile: Boolean) {
        show(
            mobile, emptyList(),
            ScriptedAssistantServer.card("q", "question", payload = """{"questions":[{"id":"q1","question":"Branch?","options":[{"label":"main"}]}]}"""),
            ScriptedAssistantServer.card("s", "question", payload = """{"questions":[{"id":"p","question":"Password?","options":[],"allowsFreeText":true,"secret":true}]}"""),
        )
        // A secret is typed in the chat itself.
        node("Answer it in the manager chat.").assertIsDisplayed()
        node("Skip").performClick()
        composeRule.waitUntil(5_000) { server.bodyOf("POST /api/assistant/cards/q/answer") != null }
        assertTrue(server.bodyOf("POST /api/assistant/cards/q/answer")!!.contains("\"decision\":\"deny\""))
    }

    @Test
    fun `Skip denies and a secret is answered in the chat on a tablet`() = skipAndSecret(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `Skip denies and a secret is answered in the chat on a phone`() = skipAndSecret(mobile = true)

    // Withdrawal: the status line, Restore, Show new card, what a card replaces, a closed task.

    private val withdrawn = ScriptedAssistantServer.card(
        "w1", "needs_decision",
        extra = ""","answer":{"by":"manager","channel":"chat","at":1000,"withdrawn":{"sessionId":"m1","reason":"stale","supersededBy":{"id":"n1","title":"New plan"}}}""",
        status = "dismissed",
    )
    private val replacing = ScriptedAssistantServer.card(
        "n1", "needs_decision",
        payload = """{"supersedes":[{"id":"w1","title":"Old plan"}],"aboutTask":{"taskId":"t1","ref":"web/7"},"taskClosed":{"closedAs":"done","at":2000}}""",
    )

    private fun withdrawal(mobile: Boolean) {
        show(mobile, listOf(replacing), withdrawn, replacing)
        composeRule.waitUntil(5_000) { has("Replaced by “New plan”", substring = true) }
        node("Replaces an earlier card: “Old plan”").assertIsDisplayed()
        node("Task web/7 was closed (done). If this no longer needs you, dismiss it.").assertIsDisplayed()
        node("Show new card").assertIsDisplayed()
        node("Restore").performClick()
        composeRule.waitUntil(5_000) { server.asked.any { it.startsWith("POST /api/assistant/cards/w1/restore") } }
    }

    @Test
    fun `a withdrawn card can be restored and leads to the new one on a tablet`() = withdrawal(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a withdrawn card can be restored and leads to the new one on a phone`() = withdrawal(mobile = true)

    @Test
    fun `a waiting card its author withdrew is said once with Undo`() {
        val waiting = ScriptedAssistantServer.card("w1", "needs_decision")
        for ((k, v) in ScriptedAssistantServer.base(listOf(waiting))) server.route(k, v)
        server.route("POST /api/assistant/cards/w1/restore") { """{"card":$waiting}""" }
        val (model, store) = server.model()
        store.onWithdrawn = { card -> model.announceWithdrawal(store, card) }
        val frame = WireJson.parse("""{"card":$withdrawn}""")
        store.handleEvent("assistant:card", frame)
        store.handleEvent("assistant:card", frame)
        composeRule.waitUntil(5_000) { model.toasts.isNotEmpty() }
        assertEquals(1, model.toasts.size)
        val toast = model.toasts.single().message
        assertEquals("The web manager replaced a card", toast.title)
        assertEquals("“Title w1” → “New plan”", toast.description)
        toast.action!!.run()
        composeRule.waitUntil(5_000) { server.asked.any { it.startsWith("POST /api/assistant/cards/w1/restore") } }
    }
}
