package dev.ohmyoops.ppm.app.ui.assistant

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import dev.ohmyoops.ppm.state.assistant.DecisionAnswer
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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
import org.robolectric.annotation.Config

private const val PHONE = "w400dp-h860dp-xxhdpi"
private const val TABLET = "w1280dp-h900dp-xhdpi"

/** The PPM Assistant's screens on a phone and on a tablet, against a scripted server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class AssistantUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val asked = CopyOnWriteArrayList<String>()
    private val bodies = CopyOnWriteArrayList<String>()
    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun card(id: String, kind: String, extra: String = "", status: String = "open", payload: String = "{}") =
        """{"id":"$id","kind":"$kind","projectName":"web","sessionId":"m1","title":"Title $id","body":"Body of $id",
            |"payload":$payload,"status":"$status","okOffered":true,"createdAt":1000,"updatedAt":1000$extra}""".trimMargin()

    private val decision = card("d1", "needs_decision")
    private val decision2 = card("d2", "urgent")
    private val approval = card(
        "a1", "approval",
        payload = """{"deciding":{"kind":"bash","title":"Bash","facts":[{"label":"Folder","value":"/w"}],"text":"ls -la","complete":true}}""",
    )
    private val done = card("o1", "done")
    private val rulesCard = card("r1", "rules_change", payload = """{"rulesComplete":true,"rulesHash":"h1","changes":[{"op":"add","line":"Be brief"}]}""")
    private val digest = card("g1", "digest", payload = """{"projects":[{"name":"web","state":"answered","items":["one","two"]}]}""")
    private val answered = card("x1", "needs_decision", status = "answered", extra = ""","answer":{"by":"user","channel":"ppm","at":2000,"ok":true}""")

    private val several = card(
        "m1", "needs_decision",
        payload = """{"rev":5,"multiple":true,"min":2,"options":[{"id":"a","label":"Wipe","irreversible":true},{"id":"b","label":"Keep"},{"id":"c","label":"Archive"}]}""",
    )

    private fun answers(open: List<String>, providers: String = "[]"): Map<String, String> = mapOf(
        "GET /api/assistant/cards/open" to """{"cards":[${open.joinToString(",")}]}""",
        "GET /api/assistant/cards" to """{"cards":[${open.joinToString(",")}]}""",
        "GET /api/assistant/waiting" to """{"total":${open.size},"byProject":{"web":${open.size}}}""",
        "GET /api/assistant/managers/web/check" to """{"permissionMode":"bypassPermissions","replaces":{"sessionId":"old","title":"Old chat"},"already":false}""",
        "GET /api/assistant/managers" to """{"managers":[{"projectName":"web","projectPath":"/w","sessionId":"m1","providerId":"claude","phase":"idle","waiting":${open.size}}]}""",
        "GET /api/assistant/main-session" to """{"main":null}""",
        "GET /api/assistant/telegram" to """{"enabled":true,"running":true,"quietWhileInPpm":true,"chats":[]}""",
        "GET /api/assistant/settings" to """{"settings":{"default_provider":"claude"}}""",
        "GET /api/project/__assistant__/chat/providers" to providers,
        "POST /api/assistant/cards/d1/ok" to """{"card":${decision.replace("\"open\"", "\"answered\"")},"to":"manager"}""",
        "POST /api/assistant/cards/d1/reply" to """{"card":${decision.replace("\"open\"", "\"answered\"")},"to":"manager"}""",
        "PUT /api/assistant/managers/web" to "{}",
    )

    private fun start(open: List<String>, extra: Map<String, String> = emptyMap()): Pair<AppModel, AssistantStore> {
        val routes = answers(open) + extra
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val line = request.method + " " + request.target
                asked += line
                request.body?.utf8()?.let(bodies::add)
                val key = routes.keys.filter { line.startsWith(it) }.maxByOrNull { it.length }
                // Nothing pooled: a later test's server can come back on this port.
                return key?.let { MockResponse.Builder().addHeader("Connection", "close").body(routes.getValue(it).let { r -> if (r.startsWith("""{"ok":""")) r else """{"ok":true,"data":$r}""" }).build() } ?: MockResponse.Builder().code(404).addHeader("Connection", "close").build()
            }
        }
        server.start()
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        // Its own token: GETs in flight are shared by token and address, and a port can come back in a later test.
        val api = ApiClient(server.url("/"), java.util.UUID.randomUUID().toString())
        model.api = api
        // Off the main looper: the store's reads must not wait on Robolectric's paused one.
        val store = AssistantStore(api, storeScope)
        store.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (store.view.value.let { it.open == null || it.managers == null || it.telegram == null || it.cards == null } && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        model.assistant.use(store, emptyList())
        return model to store
    }

    private fun waitRead(store: AssistantStore) = composeRule.waitUntil(20_000) {
        store.view.value.let { it.open != null && it.managers != null && it.telegram != null && it.cards != null }
    }

    private fun waitAsked(line: String) = composeRule.waitUntil(5_000) { asked.any { it.startsWith(line) } }

    private fun node(text: String): SemanticsNodeInteraction = composeRule.onNode(hasText(text), useUnmergedTree = true)

    @After
    fun stop() {
        storeScope.cancel()
        server.close()
    }

    private val assistantTab = WorkspaceTab("assistant", "assistant", "PPM Assistant", null, buildJsonObject { put("projectName", "__assistant__") })

    private fun showTab(mobile: Boolean, open: List<String>): AssistantStore {
        val (model, store) = start(open)
        // These tests describe the classic list on the tab; WaitingEntryUiTest covers the default.
        model.waitingPrefs.chooseClassic(true)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { AssistantTabBody(model, assistantTab) }
        }
        waitRead(store)
        return store
    }

    private fun checkTab(mobile: Boolean) {
        val store = showTab(mobile, listOf(decision, done))
        composeRule.onNodeWithTag("assistant-head").assertIsDisplayed()
        node(NO_PROVIDER_TEXT).assertIsDisplayed()
        node("Waiting on you · 2").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant-manager-chip-web").assertIsDisplayed()
        composeRule.onNode(hasContentDescription("Quiet while I'm at PPM", substring = true)).assertIsDisplayed()
        composeRule.onNodeWithTag("assistant-settings").assertIsDisplayed()
        node("Filter: All").performClick()
        node("Filter by project").assertIsDisplayed()
        node(FILTER_EXPLAINER).assertIsDisplayed()
        composeRule.onNodeWithTag("assistant-filter-web").performClick()
        composeRule.waitForIdle()
        assertEquals("web", store.view.value.filter)
        node("Filter: web").assertIsDisplayed()
    }

    @Test
    fun `the tab on a tablet shows its head, chips, filter and waiting cards`() = checkTab(mobile = false)

    @Test
    fun `the head's buttons sit against the right edge, with no window buttons while the tab is in no grid`() {
        showTab(mobile = false, open = listOf(decision))
        val head = composeRule.onNodeWithTag("assistant-head").getUnclippedBoundsInRoot()
        val gear = composeRule.onNodeWithTag("assistant-settings").getUnclippedBoundsInRoot()
        // The head's tag sits inside its padding: nothing may be left of the row after the last button.
        assertEquals(0f, (head.right - gear.right).value, 0.5f)
        for (tag in listOf("assistant-minimize", "assistant-maximize", "assistant-close")) {
            composeRule.onAllNodesWithTag(tag).assertCountEquals(0)
        }
    }

    @Config(qualifiers = PHONE)
    @Test
    fun `the tab on a phone shows its head, chips, filter and waiting cards`() = checkTab(mobile = true)

    private fun checkCards(mobile: Boolean) {
        val (model, store) = start(listOf(decision, approval, done, rulesCard, digest, answered))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (json in listOf(decision, approval, done, rulesCard, digest, answered)) {
                        StreamCard(model, AssistantCard.from(WireJson.parse(json))!!)
                    }
                }
            }
        }
        waitRead(store)
        node("Needs your decision").assertIsDisplayed()
        node("Needs your approval").performScrollTo().assertIsDisplayed()
        node("Allow").performScrollTo().assertIsDisplayed()
        node("ls -la").performScrollTo().assertIsDisplayed()
        node("Done").performScrollTo().assertIsDisplayed()
        node("Rules change waiting").performScrollTo().assertIsDisplayed()
        node("Approve change").performScrollTo().assertIsDisplayed()
        // A diff row: the mark in its own gutter, the rule's text as written (web 40662c916).
        node("Be brief").performScrollTo().assertIsDisplayed()
        node("Morning digest · 1 project, 2 items").performScrollTo().performClick()
        node("2. two").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("assistant-answered-x1").performScrollTo().assertIsDisplayed()
        node("OK").performScrollTo().performClick()
        waitAsked("POST /api/assistant/cards/d1/ok")
        assertTrue(bodies.any { WireJson.parse(it)["deviceId"].string != null })
    }

    @Test
    fun `cards on a tablet draw each kind and send an OK`() = checkCards(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `cards on a phone draw each kind and send an OK`() = checkCards(mobile = true)

    private fun checkDecisionSet(mobile: Boolean) {
        val (model, store) = start(listOf(decision, decision2))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { DecisionSetView(model, store) }
            }
        }
        waitRead(store)
        node("2 decisions waiting").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("assistant-decision-tab-d1").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("assistant-decision-tile-ok").performScrollTo().performClick()
        composeRule.onNodeWithTag("assistant-decision-send-all").performScrollTo().assertIsEnabled()
        // Under the web's 26rem (the phone's 400 dp) both labels are short and Prev/Next are gone.
        node(if (mobile) "Send all · 1" else "Send all answered (1/2)").assertIsDisplayed()
        if (mobile) {
            val row = composeRule.onNodeWithTag("assistant-decision-actions").getUnclippedBoundsInRoot()
            val one = composeRule.onNodeWithTag("assistant-decision-send-one").getUnclippedBoundsInRoot()
            val all = composeRule.onNodeWithTag("assistant-decision-send-all").getUnclippedBoundsInRoot()
            assertTrue("no Prev/Next on a narrow set", composeRule.onAllNodes(hasContentDescription("Previous card")).fetchSemanticsNodes().isEmpty())
            // Send this one's bounds are read inside its 1 dp border (cssBorder insets the clickable), so 2 dp less.
            assertEquals("each button gets half the row", (one.right - one.left).value, (all.right - all.left).value, 2.5f)
            assertTrue("Send all ends inside the row", all.right <= row.right)
            node("Send this").assertIsDisplayed()
        }
        composeRule.onNodeWithTag("assistant-decision-send-all").performClick()
        node("Send 1 answer?").assertIsDisplayed()
        node("No answer yet — keeps waiting").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant-decision-review-send").performClick()
        waitAsked("POST /api/assistant/cards/d1/ok")
    }

    @Test
    fun `the decision set on a tablet answers by tile and sends after a review`() = checkDecisionSet(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `the decision set on a phone answers by tile and sends after a review`() = checkDecisionSet(mobile = true)

    private fun checkManagerParts(mobile: Boolean) {
        val (model, store) = start(listOf(decision))
        var closed = false
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column {
                    ManagerChatBadge(model, "m1")
                    AssistantRailButton(model)
                    SetManagerChatDialog(model, "web", "s9", "My chat") { closed = true }
                }
            }
        }
        waitRead(store)
        composeRule.onNodeWithTag("manager-badge-m1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(hasContentDescription("PPM Assistant · 1 waiting")).assertIsDisplayed()
        node("My chat becomes the web manager: the chat PPM Assistant talks to about this project.").assertIsDisplayed()
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasText("Replace manager"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        node("This replaces the current manager, “Old chat”. That chat keeps its history.").assertIsDisplayed()
        node("•  $MANAGER_ASSIGN_BYPASS").assertIsDisplayed()
        composeRule.onNodeWithTag("set-manager-confirm").performClick()
        waitAsked("PUT /api/assistant/managers/web")
        composeRule.waitUntil(5_000) { closed }
    }

    @Test
    fun `manager parts on a tablet, the badge, rail count and the set-as-manager dialog`() = checkManagerParts(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `manager parts on a phone, the badge, rail count and the set-as-manager dialog`() = checkManagerParts(mobile = true)

    private fun checkListReportButtons(mobile: Boolean) {
        showTab(mobile, listOf(done))
        node("Open chat").assertExists()
        node("OK (read)").assertExists()
        composeRule.onNodeWithTag("assistant-card-reply").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant-reply-bar").assertExists()
        composeRule.onNodeWithTag("assistant-card-read").performScrollTo().performClick()
        waitAsked("POST /api/assistant/cards/o1/dismiss")
    }

    @Test
    fun `a report in the classic list has OK (read) and Reply, on a tablet`() = checkListReportButtons(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a report in the classic list has OK (read) and Reply, on a phone`() = checkListReportButtons(mobile = true)

    private fun checkReplyBar(mobile: Boolean) {
        val (model, store) = start(listOf(decision))
        var closed = false
        val target = AssistantCard.from(WireJson.parse(decision))!!
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { CardReplyBar(model, target) { closed = true } }
        }
        waitRead(store)
        node("Replying to card").assertIsDisplayed()
        node("web · Title d1").assertIsDisplayed()
        composeRule.onNode(hasTestTag("assistant-reply-input")).performTextInput("ship it")
        composeRule.onNodeWithTag("assistant-reply-send").performClick()
        waitAsked("POST /api/assistant/cards/d1/reply")
        assertTrue(bodies.any { it.contains("\"text\":\"ship it\"") })
        composeRule.waitUntil(5_000) { closed }
    }

    @Test
    fun `the reply bar on a tablet sends the words to the manager chat`() = checkReplyBar(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `the reply bar on a phone sends the words to the manager chat`() = checkReplyBar(mobile = true)

    /** The web's reply bar focuses its field for a new target, so the keyboard comes up with the bar (`card-reply-bar.tsx`). */
    @Config(qualifiers = PHONE)
    @Test
    fun `the reply bar takes the focus as it opens, so the keyboard comes up`() {
        val (model, store) = start(listOf(decision))
        val target = AssistantCard.from(WireJson.parse(decision))!!
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { CardReplyBar(model, target) {} }
        }
        waitRead(store)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("assistant-reply-input").assertIsFocused()
    }

    private fun height(node: SemanticsNodeInteraction): Dp = node.getUnclippedBoundsInRoot().height

    /** A control's whole box: its press area sits inside a 1 dp CSS border, which takes layout space as in CSS. */
    private fun boxHeight(node: SemanticsNodeInteraction): Dp = height(node) + 2.dp

    /** The set's tabs are the waiting cards: one sent leaves at once, a line says so and the next opens (web 1fe1af822, e5ab663a1). */
    private fun checkSentCardLeaves(mobile: Boolean) {
        val (model, store) = start(listOf(decision, decision2))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { DecisionSetView(model, store) }
            }
        }
        waitRead(store)
        node("2 decisions waiting").performClick()
        composeRule.onNodeWithTag("assistant-decision-tab-d1").performClick()
        composeRule.onNodeWithTag("assistant-decision-tile-ok").performScrollTo().performClick()
        composeRule.onNodeWithTag("assistant-decision-send-one").performScrollTo().performClick()
        waitAsked("POST /api/assistant/cards/d1/ok")
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag("assistant-decision-tab-d1")).fetchSemanticsNodes().isEmpty() }
        node("1 decision waiting").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant-decision-tab-d2").assertIsDisplayed()
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag("assistant-decision-flash")).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNode(hasText("Sent “Title d1”", substring = true), useUnmergedTree = true).assertIsDisplayed()
        assertEquals(if (mobile) "Send all · 0" else "Send all answered (0/1)", composeRule.onNodeWithTag("assistant-decision-send-all").fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString { it.text })
        assertTrue(store.view.value.decisions.picks.isEmpty())
    }

    @Test
    fun `the decision set on a tablet drops a sent card at once and says it was sent`() = checkSentCardLeaves(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `the decision set on a phone drops a sent card at once and says it was sent`() = checkSentCardLeaves(mobile = true)

    /** The manager chat's Waiting bar counts its cards, not its entries: two decisions are one entry and a 2 (web a6ab212c2). */
    private fun checkWaitingBar(mobile: Boolean): AppModel {
        val (model, store) = start(listOf(decision, decision2), extra = mapOf("GET /api/assistant/managers" to """{"managers":[{"projectName":"web","projectPath":"/w","sessionId":"m1","providerId":"claude","phase":"idle","waiting":5}]}"""))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { Column { ManagerChatWaitingCards(model, "m1") } }
        }
        waitRead(store)
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag("manager-waiting-toggle")).fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNode(hasText("2") and hasAnyAncestor(hasTestTag("manager-waiting-count")), useUnmergedTree = true).assertExists()
        return model
    }

    @Test
    fun `the waiting bar on a tablet counts each decision and keeps its 44 dp row`() {
        checkWaitingBar(mobile = false)
        assertEquals(44.dp, height(composeRule.onNodeWithTag("manager-waiting-toggle")))
    }

    @Config(qualifiers = PHONE)
    @Test
    fun `the waiting bar on a phone counts each decision on a 44 dp row and opens a sheet with the count`() {
        checkWaitingBar(mobile = true)
        composeRule.onNodeWithTag("manager-waiting-toggle").assertHeightIsEqualTo(44.dp)
        composeRule.onNodeWithTag("manager-waiting-toggle").performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodes(hasTestTag("assistant-decision-set"), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty() }
        // The row's badge and the sheet's head both say 2.
        assertEquals(2, composeRule.onAllNodes(hasText("2") and hasAnyAncestor(hasTestTag("assistant-waiting-badge")), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    /** The filter pill and the manager chips: 26 dp on a phone, 28 on a tablet (web 6fe4d8a15). */
    private fun checkChipRow(mobile: Boolean, expected: Dp) {
        showTab(mobile, listOf(decision, done))
        composeRule.onNodeWithTag("assistant-manager-chip-web").assertHeightIsEqualTo(expected)
        assertEquals(expected, boxHeight(composeRule.onNode(hasText("Filter: All") and hasClickAction())))
    }

    @Test
    fun `the chip row on a tablet is 28 dp`() = checkChipRow(mobile = false, expected = 28.dp)

    @Config(qualifiers = PHONE)
    @Test
    fun `the chip row on a phone is 26 dp`() = checkChipRow(mobile = true, expected = 26.dp)

    private val chose = card("c1", "needs_decision", payload = """{"options":[{"id":"a","label":"Acme"},{"id":"b","label":"Globex"}]}""")

    /** A card's buttons are the button standard, 28 dp and 26 on a phone; a card's choices at least 28 dp, 26 on a phone. */
    private fun checkCardSizes(mobile: Boolean) {
        val (model, store) = start(listOf(decision))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    StreamCard(model, AssistantCard.from(WireJson.parse(decision))!!)
                    StreamCard(model, AssistantCard.from(WireJson.parse(chose))!!)
                }
            }
        }
        waitRead(store)
        // OK is filled, with no border: its press area is its whole box.
        assertEquals(if (mobile) 26.dp else 28.dp, height(composeRule.onNode(hasText("OK") and hasClickAction())))
        assertEquals(if (mobile) 26.dp else 28.dp, boxHeight(composeRule.onAllNodes(hasText("Reply") and hasClickAction())[0]))
        for (id in listOf("a", "b")) {
            val h = boxHeight(composeRule.onNodeWithTag("assistant-card-choice-$id"))
            assertTrue("choice $id $h", h >= (if (mobile) 26.dp else 28.dp) && h < 44.dp)
        }
    }

    @Test
    fun `card buttons on a tablet are 28 dp and choices are at least 28`() = checkCardSizes(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `card buttons on a phone are 26 dp and choices at least 26`() = checkCardSizes(mobile = true)

    @Test
    fun `a card that takes several choices sends the ticked ones together, and only the yes says confirmed`() {
        val question = """{"ok":false,"error":"confirm_irreversible","data":{"question":"This cannot be undone. Wipe","card":$several}}"""
        val (model, store) = start(listOf(several), mapOf("POST /api/assistant/cards/m1/choose" to question))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    StreamCard(model, AssistantCard.from(WireJson.parse(several))!!)
                }
            }
        }
        waitRead(store)
        node("CHOOSE 2 TO 3").assertIsDisplayed()
        val send = composeRule.onNodeWithTag("assistant-card-choices-send")
        composeRule.onNodeWithTag("assistant-card-choice-b").performScrollTo().performClick()
        send.assertIsNotEnabled()
        composeRule.onNodeWithTag("assistant-card-choice-a").performScrollTo().performClick()
        assertTrue("a tick sends nothing", asked.none { it.startsWith("POST") })
        send.performScrollTo().assertIsEnabled().performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("assistant-card-confirm").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithTag("assistant-card-confirm").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { bodies.count { "optionIds" in it } == 2 }
        val (first, second) = bodies.filter { "optionIds" in it }
        assertTrue(first, """"optionIds":["a","b"]""" in first && "confirmed" !in first)
        assertTrue(second, """"optionIds":["a","b"]""" in second && """"confirmed":true""" in second)
    }

    @Test
    fun `the decision set ticks several tiles of one card and unticks them`() {
        val (model, store) = start(listOf(several))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) { DecisionSetView(model, store) }
            }
        }
        waitRead(store)
        node("1 decision waiting").assertIsDisplayed().performClick()
        fun tap(id: String) = composeRule.onNodeWithTag("assistant-decision-tile-choose:$id").performScrollTo().performClick()
        fun picked() = (store.view.value.decisions.picks["m1"]?.answer as? DecisionAnswer.ChooseMany)?.optionIds
        tap("c")
        composeRule.waitUntil(5_000) { picked() == listOf("c") }
        composeRule.onNodeWithTag("assistant-decision-send-one").assertIsNotEnabled()
        tap("a")
        composeRule.waitUntil(5_000) { picked() == listOf("a", "c") }
        composeRule.onNodeWithTag("assistant-decision-send-one").assertIsEnabled()
        tap("c")
        composeRule.waitUntil(5_000) { picked() == listOf("a") }
    }

    /** The decision set of the tab, open on the card that takes several choices, with two of them ticked. */
    private fun tickTwoInTheSet(extra: Map<String, String>): AssistantStore {
        val (model, store) = start(listOf(several), extra)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                Column(Modifier.verticalScroll(rememberScrollState())) { DecisionSetView(model, store) }
            }
        }
        waitRead(store)
        node("1 decision waiting").performClick()
        fun tap(id: String) = composeRule.onNodeWithTag("assistant-decision-tile-choose:$id").performScrollTo().performClick()
        tap("c")
        tap("a")
        composeRule.waitUntil(5_000) {
            (store.view.value.decisions.picks["m1"]?.answer as? DecisionAnswer.ChooseMany)?.optionIds == listOf("a", "c")
        }
        return store
    }

    private fun sent() = bodies.filter { "optionIds" in it }

    private fun waitFor(tag: String) =
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    @Test
    @Config(qualifiers = PHONE)
    fun `Send this one sends every ticked choice, and an irreversible one only after a second yes`() {
        val question = """{"ok":false,"error":"confirm_irreversible","data":{"question":"This cannot be undone. Wipe","card":$several}}"""
        tickTwoInTheSet(mapOf("POST /api/assistant/cards/m1/choose" to question))
        composeRule.onNodeWithTag("assistant-decision-send-one").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText("Yes, do it").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(1, sent().size)
        assertTrue(sent()[0], """"optionIds":["a","c"]""" in sent()[0] && "confirmed" !in sent()[0])
        composeRule.onNodeWithText("Yes, do it").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { sent().size == 2 }
        assertTrue(sent()[1], """"confirmed":true""" in sent()[1])
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `Send all reviews a multi-choice card and sends its ids`() {
        tickTwoInTheSet(mapOf("POST /api/assistant/cards/m1/choose" to """{"card":$several}"""))
        composeRule.onNodeWithTag("assistant-decision-send-all").performScrollTo().assertIsEnabled().performClick()
        waitFor("assistant-decision-review-send")
        assertTrue("the review sends nothing by itself", sent().isEmpty())
        composeRule.onNodeWithTag("assistant-decision-review-send").performClick()
        composeRule.waitUntil(5_000) { sent().size == 1 }
        assertTrue(sent()[0], """"optionIds":["a","c"]""" in sent()[0])
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `a choice the server refuses says why in the set`() {
        val refused = """{"ok":false,"error":"Pick at least 2 of these."}"""
        tickTwoInTheSet(mapOf("POST /api/assistant/cards/m1/choose" to refused))
        composeRule.onNodeWithTag("assistant-decision-send-one").performScrollTo().performClick()
        composeRule.waitUntil(5_000) {
            composeRule.waitForIdle()
            composeRule.onAllNodesWithText("Pick at least 2 of these.", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun showCard(payload: String) {
        val json = card("w1", "needs_decision", payload = payload)
        val (model, store) = start(listOf(json))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    StreamCard(model, AssistantCard.from(WireJson.parse(json))!!)
                }
            }
        }
        waitRead(store)
    }

    private fun assertShown(text: String) {
        node(text).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `a lone OK says what the card says it does`() {
        showCard("""{"does":"Restarts the web server."}""")
        assertShown("OK: Restarts the web server.")
    }

    @Test
    fun `a lone OK on a draft says where it sends`() {
        showCard("""{"draft":{"to":"the web manager","text":"hi","sha256":"s1"}}""")
        assertShown("OK, send: Sends this message to the web manager.")
    }

    @Test
    fun `a lone OK that can be undone still shows its effects`() {
        showCard("""{"effectsText":"Changes the Telegram alerts."}""")
        assertShown("Changes the Telegram alerts.")
    }

    @Test
    fun `a choice that can be undone still shows its effects`() {
        showCard("""{"options":[{"id":"a","label":"Quiet","effectsText":"Turns the alerts off."},{"id":"b","label":"Keep"}]}""")
        assertShown("Turns the alerts off.")
    }

    @Test
    fun `a decision tile that can be undone still shows its effects`() {
        val (model, store) = start(listOf(card("w2", "needs_decision", payload = """{"options":[{"id":"a","label":"Quiet","effectsText":"Turns the alerts off."},{"id":"b","label":"Keep"}]}""")))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Column(Modifier.verticalScroll(rememberScrollState())) { DecisionSetView(model, store) }
            }
        }
        waitRead(store)
        node("1 decision waiting").assertIsDisplayed().performClick()
        assertShown("Turns the alerts off.")
    }
}
