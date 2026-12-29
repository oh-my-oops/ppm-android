package dev.ohmyoops.ppm.app.ui.assistant

import org.robolectric.shadows.ShadowDialog
import org.robolectric.Shadows.shadowOf
import kotlinx.serialization.json.long
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.Json
import android.os.Looper
import android.content.DialogInterface
import android.app.TimePickerDialog
import android.app.DatePickerDialog
import android.app.AlertDialog
import android.app.Application
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import org.junit.Assert.assertTrue
import dev.ohmyoops.ppm.state.assistant.WaitingSort
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.WaitingDevicePrefs
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.onNodeWithTag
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

    @Test
    fun `an open request keeps its dot until it is opened, on a phone too`() {
        show(400, true, ScriptedAssistantServer.card("a", "needs_decision"), ScriptedAssistantServer.card("b", "needs_decision"))
        assertEquals(1, count("waiting-unread-a"))
        assertEquals(1, count("waiting-unread-b"))
    }

    @Test
    fun `opening a request takes its dot away, and the chosen sort orders the list and is kept`() {
        val newer = ScriptedAssistantServer.card("b", "needs_decision").replace("\"createdAt\":1000", "\"createdAt\":2000")
        show(1000, false, ScriptedAssistantServer.card("a", "needs_decision"), newer)
        fun top(id: String) = composeRule.onNodeWithTag("waiting-row-$id").fetchSemanticsNode().positionInRoot.y
        tap("waiting-row-a")
        tap("waiting-row-b")
        assertEquals(0, count("waiting-unread-a"))
        assertEquals(0, count("waiting-unread-b"))

        assertTrue(has("Sort: Priority"))
        tap("waiting-sort")
        assertTrue(has("Sort: Newest first"))
        assertTrue(top("b") < top("a"))
        tap("waiting-sort")
        assertTrue(has("Sort: Oldest first"))
        assertTrue(top("a") < top("b"))

        val kept = WaitingDevicePrefs(PrefsStore(ApplicationProvider.getApplicationContext()))
        assertEquals(WaitingSort.OLDEST, kept.sort)
        assertEquals(setOf("a", "b"), kept.seen.toSet())
    }

    @Test
    fun `a jump to another card opens it here`() {
        show(1100, mobile = false, decisionCard, reportCard)
        assertEquals(false, has("Body of r1"))
        composeRule.runOnIdle { model.assistant.store!!.jumpTo("r1") }
        waitFor { has("Body of r1") }
    }

    @Config(qualifiers = PHONE)
    @Test
    fun `a jump on a phone leaves the list for the card`() {
        show(400, mobile = true, decisionCard, reportCard)
        composeRule.runOnIdle { model.assistant.store!!.jumpTo("r1") }
        waitFor { count("waiting-detail") == 1 && has("Body of r1") }
    }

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

    private lateinit var model: AppModel

    private fun show(width: Int, mobile: Boolean, vararg open: String, metadata: Map<String, String> = emptyMap()) {
        for ((k, v) in ScriptedAssistantServer.base(open.toList())) server.route(k, v)
        server.route("POST /api/assistant/cards/") { """{"card":null}""" }
        model = server.model().first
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

    @Config(qualifiers = PHONE)
    @Test
    fun `a card that takes several choices sends every ticked id from the Waiting screen`() {
        val several = ScriptedAssistantServer.card(
            "m1", "needs_decision",
            payload = """{"rev":5,"multiple":true,"min":2,"options":[{"id":"a","label":"Wipe"},{"id":"b","label":"Keep"},{"id":"c","label":"Archive"}]}""",
        )
        show(400, true, several)
        tap("waiting-row-m1")
        for (id in listOf("c", "a")) composeRule.onNode(hasTestTag("assistant-card-choice-$id")).performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNode(hasTestTag("assistant-card-choices-send")).performScrollTo().performClick()
        waitFor { server.bodyOf("POST /api/assistant/cards/m1/choose") != null }
        val body = server.bodyOf("POST /api/assistant/cards/m1/choose").orEmpty()
        assertEquals(true, """"optionIds":["a","c"]""" in body)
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

    private fun checkReportButtons(width: Int, mobile: Boolean) {
        show(width, mobile, reportCard)
        if (count("waiting-detail") == 0) tap("waiting-row-r1")
        assertTrue(has("Mark as read"))
        // Open chat stays in the screen's bar only.
        assertEquals(0, composeRule.onAllNodes(hasText("Open chat") and hasClickAction() and hasAnyAncestor(hasTestTag("assistant-card-done"))).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("assistant-card-reply").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(1, count("assistant-reply-bar"))
        composeRule.onNodeWithTag("assistant-card-read").assertIsDisplayed().performClick()
        waitFor { server.bodyOf("POST /api/assistant/cards/r1/dismiss") != null }
    }

    @Test
    fun `a report is marked read or replied to from under it, on a tablet`() = checkReportButtons(1100, mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a report is marked read or replied to from under it, on a phone`() = checkReportButtons(400, mobile = true)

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

    private fun owedCard(state: String = "blocked") = ScriptedAssistantServer.card(
        "w1", "needs_decision", status = "answered", project = "api",
        extra = ""","replyRequests":[{"id":"q","cardId":"w1","state":"$state","reply":"Check the host","createdAt":1000,"updatedAt":2000}]""",
    )
    private val sleepingCard = ScriptedAssistantServer.card("s1", "done", project = "web", extra = ""","snoozedUntil":4102444800000""")

    private fun sideLists(awaiting: String?, snoozed: String?) {
        server.route("GET /api/assistant/cards/open?awaiting=1") { """{"cards":[""" + awaiting.orEmpty() + "]}" }
        server.route("GET /api/assistant/cards/open?snoozed=1") { """{"cards":[""" + snoozed.orEmpty() + """],"zone":"Europe/London"}""" }
        server.route("GET /api/assistant/cards/w1") { """{"card":""" + owedCard() + "}" }
        server.route("GET /api/assistant/cards/s1") { """{"card":$sleepingCard}""" }
    }

    @Test
    fun answeredAndSnoozedSectionsStartClosedAndRememberBeingOpened() {
        sideLists(owedCard(), sleepingCard)
        show(1100, mobile = false, reportCard)
        waitFor { count("waiting-awaiting-toggle") == 1 && count("waiting-snoozed-toggle") == 1 }
        assertEquals(0, count("waiting-awaiting-w1"))
        assertEquals(0, count("waiting-snoozed-s1"))
        tap("waiting-awaiting-toggle")
        tap("waiting-snoozed-toggle")
        assertEquals(1, count("waiting-awaiting-w1"))
        assertEquals(true, has("\u201CCheck the host\u201D"))
        assertEquals(true, has("Blocked", substring = true))
        assertEquals(1, count("waiting-snoozed-s1"))
        assertEquals(true, has("back ", substring = true))
        val prefs = WaitingDevicePrefs(PrefsStore(ApplicationProvider.getApplicationContext<Application>()))
        assertEquals(true, prefs.awaitingOpen)
        assertEquals(true, prefs.snoozedOpen)
    }

    @Test
    fun sideSectionsAreHiddenWhenThereIsNothingInThem() {
        sideLists(null, null)
        show(1100, mobile = false, reportCard)
        assertEquals(0, count("waiting-awaiting-toggle"))
        assertEquals(0, count("waiting-snoozed-toggle"))
    }

    @Test
    fun sideSectionsShowUnderTheEmptyStateOnAPhone() {
        sideLists(owedCard(), sleepingCard)
        show(400, mobile = true)
        waitFor { count("waiting-awaiting-toggle") == 1 && count("waiting-snoozed-toggle") == 1 }
    }

    @Test
    fun anAnsweredRowOpensItsRequest() {
        sideLists(owedCard(), null)
        show(1100, mobile = false, reportCard)
        waitFor { count("waiting-awaiting-toggle") == 1 }
        tap("waiting-awaiting-toggle")
        tap("waiting-awaiting-w1")
        waitFor { has("Your request", substring = true) }
    }

    @Test
    fun showNowAsksToUnsnoozeAndSaysWhenItCannot() {
        sideLists(null, sleepingCard)
        show(1100, mobile = false, reportCard)
        waitFor { count("waiting-snoozed-toggle") == 1 }
        tap("waiting-snoozed-toggle")
        server.forget("POST /api/assistant/cards/")
        tap("waiting-unsnooze-s1")
        waitFor { server.asked.any { it.startsWith("POST /api/assistant/cards/s1/unsnooze") } }
        waitFor { model.toasts.any { it.message.title == "Not found" } }
    }

    private val hour = 3_600_000L

    private fun snoozeRoutes(expiresAt: String = "null") {
        sideLists(null, null)
        server.route("GET /api/assistant/cards/snooze-choices") {
            """{"choices":[{"id":"1h","at":4102444800000,"label":"In 1 hour","detail":"10:00","afterDeadline":false},
                |{"id":"before_deadline","at":4102444800000,"label":"Before it expires","detail":"11:00","afterDeadline":false},
                |{"id":"tomorrow","at":4102531200000,"label":"Tomorrow","detail":"09:00 tomorrow","afterDeadline":true}],
                |"expiresAt":$expiresAt,"zone":"Europe/London"}""".trimMargin()
        }
        server.route("POST /api/assistant/cards/d1/snooze") {
            """{"card":""" + ScriptedAssistantServer.card("d1", "needs_decision", extra = ""","snoozedUntil":4102444800000""") + "}"
        }
    }

    private fun openSnooze(expiresAt: String = "null") {
        snoozeRoutes(expiresAt)
        show(1100, mobile = false, decisionCard, reportCard)
        waitFor { count("waiting-snooze") == 1 }
        tap("waiting-snooze")
        waitFor { count("waiting-snooze-1h") == 1 }
    }

    private fun snoozeBody() = server.bodyOf("POST /api/assistant/cards/d1/snooze")

    @Test
    fun snoozingSendsTheChoiceWithTheRevisionAndUndoBringsTheCardBack() {
        openSnooze()
        tap("waiting-snooze-1h")
        waitFor { model.toasts.any { it.message.title.startsWith("Snoozed until ") } }
        assertEquals("""{"choice":"1h","rev":3}""", snoozeBody())
        waitFor { count("waiting-snooze-1h") == 0 }
        model.toasts.first { it.message.title.startsWith("Snoozed until ") }.message.action!!.run()
        waitFor { server.asked.any { it.startsWith("POST /api/assistant/cards/d1/unsnooze") } }
    }

    @Test
    fun aTimePastTheDeadlineAsksBeforeItIsSent() {
        openSnooze(expiresAt = "4102448400000")
        tap("waiting-snooze-tomorrow")
        assertEquals(1, count("waiting-snooze-confirm"))
        assertNull(snoozeBody())
        tap("waiting-snooze-anyway")
        waitFor { snoozeBody() != null }
        assertEquals("""{"choice":"tomorrow","rev":3,"confirmPastDeadline":true}""", snoozeBody())
    }

    @Test
    fun theConfirmOffersTheTimeBeforeTheDeadline() {
        openSnooze(expiresAt = "4102448400000")
        tap("waiting-snooze-tomorrow")
        tap("waiting-snooze-instead")
        waitFor { snoozeBody() != null }
        assertEquals("""{"choice":"before_deadline","rev":3}""", snoozeBody())
    }

    @Test
    fun aRefusedSnoozeSaysWhyAndKeepsTheTimesOpen() {
        openSnooze()
        server.forget("POST /api/assistant/cards/d1/snooze")
        server.forget("POST /api/assistant/cards/")
        tap("waiting-snooze-1h")
        waitFor { model.toasts.any { it.message.title == "Not found" } }
        assertEquals(1, count("waiting-snooze-1h"))
    }

    @Test
    fun aPickedDayAndTimeAreSentAsAnInstant() {
        openSnooze()
        val from = System.currentTimeMillis()
        composeRule.onNode(hasTestTag("waiting-snooze-pick")).performScrollTo()
        tap("waiting-snooze-pick")
        acceptDialog(DatePickerDialog::class.java)
        acceptDialog(TimePickerDialog::class.java)
        waitFor { snoozeBody() != null }
        val body = Json.parseToJsonElement(snoozeBody()!!).jsonObject
        val until = body.getValue("until").jsonPrimitive.long
        // The picker starts a day ahead, on the whole hour.
        assertTrue("$from $until", until - from in 22 * hour..26 * hour)
        assertEquals(0L, until % (hour / 4))
        assertNull(body["choice"])
    }

    private fun acceptDialog(kind: Class<*>) {
        waitFor { kind.isInstance(ShadowDialog.getLatestDialog()) && ShadowDialog.getLatestDialog().isShowing }
        composeRule.runOnUiThread {
            (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        }
        shadowOf(Looper.getMainLooper()).idle()
        composeRule.waitForIdle()
    }

    @Test
    fun aSignInNoticeCannotBeSnoozed() {
        val signIn = ScriptedAssistantServer.card("f1", "failed", payload = """{"mcpServer":"notion"}""")
        sideLists(null, null)
        show(1100, mobile = false, signIn)
        waitFor { count("waiting-snooze") == 1 }
        composeRule.onNode(hasTestTag("waiting-snooze")).assertIsNotEnabled()
    }

    private val reports = mapOf("waitingKind" to "reports")

    private fun dismissScript(vararg answers: String) {
        var next = 0
        server.route("POST /api/assistant/cards/dismiss-reports") { answers[minOf(next++, answers.lastIndex)] }
        server.route("POST /api/assistant/cards/restore-reports") { """{"count":1}""" }
    }

    private fun toast(title: String) = model.toasts.firstOrNull { it.message.title == title }

    private fun bodiesOf(line: String) = server.bodies.filter { it.first.startsWith(line) }.map { it.second }

    @Test
    fun dismissAllReportsIsOfferedOnlyUnderTheReportsFilter() {
        show(1100, mobile = false, reportCard, decisionCard)
        waitFor { count("waiting-sort") == 1 }
        assertEquals(0, count("waiting-dismiss-reports"))
    }

    @Test
    fun dismissAllReportsIsOffWithNothingToDismiss() {
        show(1100, mobile = false, decisionCard, metadata = reports)
        waitFor { count("waiting-dismiss-reports") == 1 }
        composeRule.onNode(hasTestTag("waiting-dismiss-reports")).assertIsNotEnabled()
    }

    @Test
    fun dismissAllReportsTakesEveryBatchAndUndoBringsAllOfThemBack() {
        show(1100, mobile = false, reportCard, metadata = reports + ("waitingProject" to "api"))
        dismissScript("""{"count":500,"left":1,"batch":"b1"}""", """{"count":1,"left":0,"batch":"b2"}""")
        waitFor { count("waiting-dismiss-reports") == 1 }
        server.route("GET /api/assistant/cards/open", """{"cards":[]}""")
        tap("waiting-dismiss-reports")
        waitFor { toast("Dismissed 501 reports") != null && count("waiting-dismiss-reports") == 1 && !has("Dismissing", substring = true) }
        waitFor { has("Nothing matches these filters.") }
        val sent = bodiesOf("POST /api/assistant/cards/dismiss-reports")
        assertEquals(2, sent.size)
        assertEquals("api", Json.parseToJsonElement(sent[0]).jsonObject.getValue("project").jsonPrimitive.content)

        toast("Dismissed 501 reports")!!.message.action!!.run()
        waitFor { bodiesOf("POST /api/assistant/cards/restore-reports").size == 2 }
        val restored = bodiesOf("POST /api/assistant/cards/restore-reports").map {
            Json.parseToJsonElement(it).jsonObject.getValue("batch").jsonPrimitive.content
        }
        assertEquals(listOf("b1", "b2"), restored.sorted())
    }

    @Test
    fun aDismissThatFailsHalfWaySaysSoAndKeepsTheUndoForWhatWent() {
        show(1100, mobile = false, reportCard, metadata = reports)
        var calls = 0
        server.route("POST /api/assistant/cards/dismiss-reports") {
            if (calls++ == 0) """{"count":500,"left":1,"batch":"b1"}""" else "not json"
        }
        waitFor { count("waiting-dismiss-reports") == 1 }
        tap("waiting-dismiss-reports")
        waitFor { toast("Could not dismiss all reports") != null && toast("Dismissed 500 reports") != null }
        composeRule.onNode(hasTestTag("waiting-dismiss-reports")).assertIsEnabled()
    }

    @Test
    fun anUndoThatFailsSaysSo() {
        show(1100, mobile = false, reportCard, metadata = reports)
        dismissScript("""{"count":1,"left":0,"batch":"b1"}""")
        server.forget("POST /api/assistant/cards/restore-reports")
        server.forget("POST /api/assistant/cards/")
        waitFor { count("waiting-dismiss-reports") == 1 }
        tap("waiting-dismiss-reports")
        waitFor { toast("Dismissed 1 reports") != null }
        toast("Dismissed 1 reports")!!.message.action!!.run()
        waitFor { toast("Could not restore reports") != null }
    }
}
