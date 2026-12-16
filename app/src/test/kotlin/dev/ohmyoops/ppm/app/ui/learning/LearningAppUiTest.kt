package dev.ohmyoops.ppm.app.ui.learning

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.assistant.ScriptedAssistantServer
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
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

/**
 * The Learning window (`learning-app.tsx`, ppm/154): Runs with its totals, period and grading switch;
 * Proposals with Save (and the pick when the place is full), Not useful, Dismiss and a held change;
 * Learned with effect lines, Lock, Remove, Restore and the unused offers; Changes with Undo; and
 * Settings. Each on a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class LearningAppUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun has(text: String) = composeRule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun click(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick()

    /** A control in the fixed bars above the scrolling list. */
    private fun press(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).performClick()

    private fun clickText(text: String) = composeRule.onNode(hasText(text), useUnmergedTree = true).performScrollTo().performClick()

    private fun waitAsked(line: String) = composeRule.waitUntil(5_000) { server.asked.any { it.startsWith(line) } }

    private fun item(id: String, status: String, extra: String = "") =
        """{"id":"$id","project":"web","target":"memory","status":"$status","cue":"cue $id","lesson":"Lesson $id","evidence":"ev $id"$extra}"""

    private val items = listOf(
        item("p1", "proposed"),
        item("b1", "blocked", ""","lint":[{"code":"secret","reason":"names a secret"}]"""),
        item("h1", "proposed", ""","target":"project_rules","baseRevision":"r1""""),
        item("a1", "adopted", ""","effect":{"verdict":"hurt","line":"Runs got worse since"}"""),
        item("a2", "adopted", ""","locked":true"""),
        item("r1", "retired"),
    )

    private fun show(mobile: Boolean, room: String = """{"cap":30,"what":"memories","used":2,"full":false,"inForce":[]}""") {
        server.route(
            "GET /api/learn/runs",
            """{"enabled":true,"totals":{"runs":4,"clean":2,"rough":1,"failed":1,"cancelled":0,"corrections":1},"costPerClosedTask":null,
            "runs":[{"id":1,"sessionId":"s1","project":"web","startedAt":1,"endedAt":2,"grade":"rough","toolErrors":2,"title":"Fix login"},
              {"id":2,"sessionId":"s2","project":"api","startedAt":1,"endedAt":2,"grade":"failed","endKind":"run_failed"}],"projects":["web","api"]}""",
        )
        server.route(
            "GET /api/learn/items",
            """{"items":[""" + items.joinToString(",") + """],"spend":{"usd":0.04,"calls":2,"capUsd":0.5,"maxCalls":25},
            "settings":{"scorecard":true,"reflector":false,"daily_usd":0.5,"model":"claude-haiku","effects":true}}""",
        )
        server.route("GET /api/learn/room", room)
        server.route("GET /api/learn/ledger", """{"entries":[{"id":9,"itemId":"a1","project":"web","at":1,"by":"person","action":"saved","place":"memory",
            "after":{"text":"Lesson a1"},"cue":"cue a1","canUndo":true}]}""")
        server.route("GET /api/learn/unused", """{"items":[""" + item("u1", "adopted") + "]}")
        server.route("POST /api/learn/", """{}""")
        server.route("PUT /api/settings/learn", """{}""")
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = server.start()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { LearningApp(model, phone = mobile) }
        }
        composeRule.waitUntil(5_000) { count("learning-totals") == 1 }
    }

    private fun runs(mobile: Boolean) {
        show(mobile)
        assertTrue(has("Clean 50%"))
        assertTrue(has("Rough and failed · 2".uppercase()))
        assertEquals(1, count("learning-run-rough"))
        assertEquals(1, count("learning-run-failed"))
        assertTrue(has("Rough run · 2 tool errors"))
        assertTrue("all projects name each run's project", has("api"))
        press("learning-days-30")
        waitAsked("GET /api/learn/runs?days=30")
        press("learning-scorecard-switch")
        waitAsked("PUT /api/settings/learn")
        assertEquals("""{"scorecard":false}""", server.bodyOf("PUT /api/settings/learn"))
    }

    @Test fun `tablet - runs show totals and switch the period and grading`() = runs(mobile = false)

    @Config(qualifiers = PHONE)
    @Test fun `phone - runs show totals and switch the period and grading`() = runs(mobile = true)

    private fun proposals(mobile: Boolean) {
        show(
            mobile,
            room = """{"cap":30,"what":"memories","used":30,"full":true,"inForce":[""" +
                item("k1", "adopted", ""","effect":{"verdict":"none","line":"Used 3 times"}""") + "," + item("k2", "adopted", ""","locked":true""") + "]}",
        )
        press("learning-tab-proposals")
        composeRule.waitUntil(5_000) { count("learning-proposal-proposed") == 1 }
        assertEquals(1, count("learning-proposal-blocked"))
        assertEquals(1, count("learning-proposal-held"))
        assertTrue(has("Blocked: names a secret"))
        assertTrue(has("Saved to project rules: waiting for you to approve the rules change."))
        // The place is full: Save waits for a lesson to retire, and only unlocked ones are offered.
        composeRule.waitUntil(5_000) { count("lesson-room-picker") == 1 }
        assertTrue(has("PPM already keeps 30 learned memories here. Tick one to remove so this one fits."))
        assertEquals(1, count("lesson-room-choice-k1"))
        assertEquals(0, count("lesson-room-choice-k2"))
        click("learning-save")
        composeRule.waitForIdle()
        assertTrue("Save is dead until one is ticked", server.asked.none { it.startsWith("POST /api/learn/items/p1/save") })
        click("lesson-room-choice-k1")
        click("learning-save")
        waitAsked("POST /api/learn/items/p1/save")
        assertEquals("""{"target":"memory","retire":"k1"}""", server.bodyOf("POST /api/learn/items/p1/save"))
        clickText("Dismiss")
        waitAsked("POST /api/learn/items/b1/reject")
    }

    @Test fun `tablet - proposals save, pick a lesson to retire and dismiss`() = proposals(mobile = false)

    @Config(qualifiers = PHONE)
    @Test fun `phone - proposals save, pick a lesson to retire and dismiss`() = proposals(mobile = true)

    private fun learned(mobile: Boolean) {
        show(mobile)
        press("learning-tab-learned")
        composeRule.waitUntil(5_000) { count("learning-learned") == 2 && count("learning-unused") == 1 }
        assertEquals(1, count("learning-removed"))
        assertEquals(1, count("learning-effect-hurt"))
        assertTrue(has("Not measured yet: PPM measures lessons once a day."))
        click("learning-lock-a1")
        waitAsked("POST /api/learn/items/a1/lock")
        assertEquals("""{"locked":true}""", server.bodyOf("POST /api/learn/items/a1/lock"))
        click("learning-remove-a2")
        composeRule.waitForIdle()
        assertTrue("a locked lesson cannot be removed", server.asked.none { it.startsWith("POST /api/learn/items/a2/retire") })
        click("learning-restore-r1")
        waitAsked("POST /api/learn/items/r1/restore")
        click("learning-archive")
        waitAsked("POST /api/learn/items/u1/archive")
        click("learning-measure")
        waitAsked("POST /api/learn/effects/run")

        press("learning-tab-changes")
        composeRule.waitUntil(5_000) { count("learning-change-saved") == 1 }
        assertTrue(has("Saved to Memory"))
        click("learning-undo")
        waitAsked("POST /api/learn/ledger/9/undo")

        press("learning-tab-settings")
        composeRule.waitUntil(5_000) { count("learning-settings") == 1 }
        composeRule.onNodeWithTag("learning-spend", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        assertTrue(has("Today: $0.04 of $0.50, 2 of 25 reviews. Model: claude-haiku."))
        click("learning-reflector-switch")
        composeRule.waitUntil(5_000) { server.bodyOf("PUT /api/settings/learn") == """{"reflector":true}""" }
    }

    @Test fun `tablet - learned, changes and settings act on lessons`() = learned(mobile = false)

    @Config(qualifiers = PHONE)
    @Test fun `phone - learned, changes and settings act on lessons`() = learned(mobile = true)
}
