package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.orgRules
import dev.ohmyoops.ppm.app.rulesChange
import dev.ohmyoops.ppm.app.ui.settings.assistant.AssistantSettingsTab
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.OrgRuleScope
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.CardTeamChange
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
private const val CARD_ID = "0b9d6c2e-6f1a-4c55-9a43-2f1e5d0c7a11"

/**
 * The org notice and rules cards (web 082671257, 58c315db3, 40662c916, a71637851, 97775736e,
 * 1b3ade4f5): the team note, review-style diff rows, a held change read whole with Approve on the
 * card, the screen it is decided on when it cannot be shown, and the `/rules-change/<id>` viewer —
 * each on a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class RulesCardsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() {
        server.stop()
        AssistantSettingsTab.tab = "general"
        AssistantSettingsTab.rulesProject = null
    }

    private fun parse(json: String) = AssistantCard.from(WireJson.parse(json))!!

    private fun has(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun shows(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String) = composeRule.waitUntil(5_000) { has(tag) }
    private fun waitText(text: String) = composeRule.waitUntil(5_000) { shows(text) }

    private fun show(mobile: Boolean, extraRoutes: Map<String, String> = emptyMap(), content: @Composable (AppModel) -> Unit): AppModel {
        for ((k, v) in ScriptedAssistantServer.base()) server.route(k, v)
        for ((k, v) in extraRoutes) server.route(k, v)
        val (model, _) = server.model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { content(model) }
                }
            }
        }
        composeRule.waitForIdle()
        return model
    }

    private val team = """{"teamChange":{"project":"web","agentSessionId":"s7","agentTitle":"Reviewer","providerId":"codex",
        "facts":[{"label":"Title","from":"Checker","to":"Reviewer"},{"label":"Icon","from":null,"to":"bug"}]}}"""

    private fun note(payload: String, id: String = "n1") =
        ScriptedAssistantServer.card(id, "rules_note", payload = payload)

    private fun change(payload: String, id: String = CARD_ID) =
        ScriptedAssistantServer.card(id, "rules_change", payload = payload)

    private fun review(waiting: Boolean = true, changes: String? = null, proposed: String? = null, baseChanged: Boolean = false, hidden: Boolean = false, card: String = change(SCOPED)) =
        """{"card":$card,"change":{"waiting":$waiting,"changes":${changes ?: "null"},"proposed":${proposed?.let { "\"$it\"" } ?: "null"},
            "hiddenCharacters":$hidden,"baseChanged":$baseChanged}}"""

    private val manyLines = (1..41).joinToString(",", "[", "]") { """{"op":"add","line":"- rule $it"}""" }

    // A team note: kind and project on one line, the title on its own, each field as it was and is.

    private fun teamNote(mobile: Boolean) {
        var opened: CardTeamChange? = null
        show(mobile) { RulesNoteCard(parse(note(team)), onOpenChat = { opened = it }) }
        assertTrue(shows("Team changed"))
        assertTrue(!shows("Rules updated"))
        composeRule.onNode(hasText("web") and hasAnyAncestor(hasTestTag("note-head")), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("Title n1") and hasTestTag("note-title"), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("Title: Checker → Reviewer") and hasAnyAncestor(hasTestTag("team-note-facts")), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("Icon: bug") and hasAnyAncestor(hasTestTag("team-note-facts")), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("team-note-open-chat").performClick()
        composeRule.runOnIdle {
            assertEquals("s7", opened?.agentSessionId)
            assertEquals("codex", opened?.providerId)
        }
    }

    @Test
    fun `a team note lists what changed and opens the agent's chat on a tablet`() = teamNote(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a team note lists what changed and opens the agent's chat on a phone`() = teamNote(mobile = true)

    // A rules note's lines read as a review: the mark in its gutter, a rule's own dash kept as text.

    private fun noteLines(mobile: Boolean) {
        show(mobile) { RulesNoteCard(parse(note("""{"added":["- keep it short"],"removed":["Push to main"]}"""))) }
        assertTrue(shows("Rules updated"))
        assertTrue(!has("rules-diff-add"))
        composeRule.onNodeWithTag("rules-note-lines").performClick()
        waitTag("rules-diff-add")
        composeRule.onNode(hasText("- keep it short") and hasAnyAncestor(hasTestTag("rules-diff-add")), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("+") and hasAnyAncestor(hasTestTag("rules-diff-add")), useUnmergedTree = true).assertExists()
        composeRule.onNode(hasText("−") and hasAnyAncestor(hasTestTag("rules-diff-remove")), useUnmergedTree = true).assertExists()
        assertTrue(!shows("+ - keep it short"))
    }

    @Test
    fun `a rules note's lines are drawn as review rows on a tablet`() = noteLines(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a rules note's lines are drawn as review rows on a phone`() = noteLines(mobile = true)

    // A held change the card cannot carry whole is read from its layer and approved on the card.

    private fun wholeChange(mobile: Boolean) {
        show(
            mobile,
            mapOf(
                "GET /api/assistant/cards/$CARD_ID/rules-change" to review(changes = manyLines, hidden = true),
                "POST /api/org/rules/layer/decision" to """{"layer":null}""",
            ),
        ) { AssistantCardView(it, parse(change(SCOPED))) }
        waitTag("rules-change-full")
        assertTrue(shows("The whole change: 41 lines, in file order."))
        assertTrue(shows("- rule 41"))
        assertTrue(has("rules-change-hidden-characters"))
        assertTrue(!has("rules-incomplete"))
        // The screen it is decided on stays one tap away.
        composeRule.onNode(hasText("Open in Rules") and hasAnyAncestor(hasTestTag("rules-change-open-screen")), useUnmergedTree = true).assertExists()
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag("rules-change-approve") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("rules-change-approve").performClick()
        composeRule.waitUntil(5_000) { server.bodyOf("POST /api/org/rules/layer/decision") != null }
        val body = server.bodyOf("POST /api/org/rules/layer/decision")!!
        assertTrue(body, body.contains("\"kind\":\"project\"") && body.contains("\"hash\":\"h1\"") && body.contains("approve"))
    }

    @Test
    fun `a held change too long for the card is read whole and approved on it on a tablet`() = wholeChange(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a held change too long for the card is read whole and approved on it on a phone`() = wholeChange(mobile = true)

    // When the whole change cannot be read, the card sends the user to Settings, on that project's rules.

    private fun unreadable(mobile: Boolean) {
        val model = show(mobile) { AssistantCardView(it, parse(change("""{"rulesHash":"h1","rulesComplete":false,"changes":[{"op":"add","line":"- a"}]}"""))) }
        waitText("could not be loaded (")
        assertTrue(shows("Open in Settings to see it whole and decide."))
        assertTrue(!has("rules-change-approve"))
        composeRule.onNodeWithTag("rules-change-open-screen").performClick()
        composeRule.runOnIdle {
            assertEquals("web", AssistantSettingsTab.rulesProject)
            assertEquals("managers", AssistantSettingsTab.tab)
            assertTrue(model.orgRules.requested == null)
        }
    }

    @Test
    fun `a change that cannot be read opens the project's rules in Settings on a tablet`() = unreadable(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a change that cannot be read opens the project's rules in Settings on a phone`() = unreadable(mobile = true)

    // A change no longer waiting, or over rules that moved, says so and opens the layer on the Rules screen.

    private fun stale(mobile: Boolean) {
        val model = show(
            mobile,
            mapOf("GET /api/assistant/cards/$CARD_ID/rules-change" to review(waiting = true, baseChanged = true)),
        ) { AssistantCardView(it, parse(change(SCOPED))) }
        waitText("The rules in force changed after this was proposed")
        composeRule.onNodeWithTag("rules-change-open-screen").performClick()
        composeRule.runOnIdle {
            val request = model.orgRules.requested
            assertEquals(OrgRuleScope("project", "/w"), request?.layer)
            assertEquals("web", request?.project)
        }
    }

    @Test
    fun `a change over rules that moved opens its layer on the Rules screen on a tablet`() = stale(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a change over rules that moved opens its layer on the Rules screen on a phone`() = stale(mobile = true)

    // The `/rules-change/<id>` viewer: the same card over the app, read again after a decision.

    private fun viewer(mobile: Boolean) {
        var reads = 0
        val model = show(mobile, mapOf("POST /api/org/rules/layer/decision" to """{"layer":null}""")) { RulesChangeViewerHost(it) }
        server.route("GET /api/assistant/cards/$CARD_ID/rules-change") {
            reads += 1
            if (reads == 1) review(changes = """[{"op":"remove","line":"Push to main"}]""")
            else review(waiting = false, card = ScriptedAssistantServer.card(CARD_ID, "rules_change", status = "approved", payload = SCOPED))
        }
        composeRule.runOnIdle { model.rulesChange.open(CARD_ID) }
        waitTag("rules-change-viewer")
        waitTag("rules-change-full")
        assertTrue(shows("Rules change"))
        assertTrue(shows("The whole change: 1 line, in file order."))
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag("rules-change-approve") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("rules-change-approve").performClick()
        composeRule.waitUntil(5_000) { reads >= 2 }
        composeRule.waitUntil(5_000) { !has("rules-change-approve") }
    }

    @Test
    fun `the rules-change viewer shows the card and reads it again after Approve on a tablet`() = viewer(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `the rules-change viewer shows the card and reads it again after Approve on a phone`() = viewer(mobile = true)

    private fun viewerError(mobile: Boolean) {
        val model = show(mobile) { RulesChangeViewerHost(it) }
        composeRule.runOnIdle { model.rulesChange.open(CARD_ID) }
        waitText("Could not open the change:")
        assertTrue(has("rules-change-viewer-error"))
        // Only a card id of the server's shape is opened at all.
        composeRule.runOnIdle {
            model.rulesChange.close()
            model.rulesChange.open("../etc")
            assertEquals(null, model.rulesChange.openId)
        }
    }

    @Test
    fun `a viewer whose card cannot be read says why on a tablet`() = viewerError(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a viewer whose card cannot be read says why on a phone`() = viewerError(mobile = true)

    private companion object {
        const val SCOPED = """{"rulesHash":"h1","rulesComplete":false,"rulesScope":{"kind":"project","id":"/w"},"changes":[{"op":"add","line":"- rule 1"}]}"""
    }
}
