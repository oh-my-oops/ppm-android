package dev.ohmyoops.ppm.app.ui.learning

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.learning
import dev.ohmyoops.ppm.app.ui.assistant.AssistantCardView
import dev.ohmyoops.ppm.app.ui.assistant.ScriptedAssistantServer
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PHONE = "w400dp-h860dp-xxhdpi"

/**
 * The lesson cards (`lesson-card.tsx`, `retire-card.tsx`, `daily-lessons-card.tsx`), the digest's
 * Learning line, and the two lines under a chat (`run-outcome-line.tsx`, `lessons-line.tsx`). Each on
 * a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class LessonCardsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun has(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    /** A control outside any scrolling list. */
    private fun press(text: String) = composeRule.onNode(hasText(text), useUnmergedTree = true).performClick()

    private fun click(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick()

    private fun clickText(text: String) = composeRule.onNode(hasText(text), useUnmergedTree = true).performScrollTo().performClick()

    private fun waitAsked(line: String) = composeRule.waitUntil(5_000) { server.asked.any { it.startsWith(line) } }

    private fun parse(json: String) = AssistantCard.from(WireJson.parse(json))!!

    private fun cards(mobile: Boolean) {
        for ((k, v) in ScriptedAssistantServer.base()) server.route(k, v)
        server.route("GET /api/learn/room", """{"cap":12,"what":"rule lines","used":3,"full":false,"inForce":[]}""")
        server.route("POST /api/learn/", """{"said":"Saved 2 lessons."}""")
        val (model, _) = server.model()
        val lesson = ScriptedAssistantServer.card(
            "l1", "lesson",
            payload = """{"learnItem":"i1","learn":{"cue":"When tests fail","lesson":"Run the unit tests first","evidence":"3 retries","confidence":"high",
                "target":"memory","targets":["memory","skill","project_rules"],"status":"proposed","skill":"deploy"}}""",
        )
        val retire = ScriptedAssistantServer.card("r1", "lesson", payload = """{"learnItem":"i2","retire":{"verdict":"hurt","line":"Runs got worse since","lesson":"Old way","target":"agent_rules"}}""")
        val daily = ScriptedAssistantServer.card(
            "d1", "lesson",
            payload = """{"daily":{"day":"2026-12-16","waiting":[{"id":"w1","project":"web","lesson":"Waiting one","target":"memory","status":"proposed","cue":"deploying"}],
                "waitingCount":3,"saveable":1,"autoSaved":[{"ledgerId":4,"itemId":"a","project":"web","place":"memory","lesson":"Auto one","canUndo":true}],
                "unused":[{"id":"u1","project":"web","lesson":"Unused one","target":"memory"}],"unusedCount":1}}""",
        )
        val digest = ScriptedAssistantServer.card("g1", "digest", status = "info", payload = """{"items":["a"],"learning":{"waiting":2}}""")
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (c in listOf(lesson, retire, daily, digest)) AssistantCardView(model, parse(c))
                }
            }
        }
        composeRule.waitForIdle()
        // "PPM learned something": edit the sentence, keep it in the skill, Save sends both.
        assertTrue(has("PPM learned something"))
        assertTrue(has("Run the unit tests first"))
        click("lesson-card-target-project_rules")
        assertTrue(has("Saving opens a rules change for you to approve; it is not in force until then."))
        click("lesson-card-target-skill")
        assertEquals(1, count("lesson-card-skill-note"))
        clickText("Edit")
        composeRule.waitUntil(5_000) { count("lesson-card-text") == 1 }
        click("lesson-card-save")
        waitAsked("POST /api/learn/items/i1/save")
        assertEquals("""{"target":"skill"}""", server.bodyOf("POST /api/learn/items/i1/save"))
        // The retire card: Remove, Keep, Lock.
        assertTrue(has("Lesson check"))
        assertTrue(has("Kept in this agent's rules. Remove takes it out the way Learning → Remove does; Lock keeps it and stops these checks."))
        clickText("Keep")
        waitAsked("POST /api/learn/items/i2/keep")
        // "Lessons today": Save all, and Undo and Archive on its rows.
        assertTrue(has("…and 2 more"))
        clickText("Save all")
        waitAsked("POST /api/learn/daily/save-all")
        click("daily-undo")
        waitAsked("POST /api/learn/ledger/4/undo")
        click("daily-archive")
        waitAsked("POST /api/learn/items/u1/archive")
        // The digest says how many lessons wait.
        click("assistant-digest-fold")
        composeRule.waitUntil(5_000) { count("digest-learning") == 1 }
    }

    @Test fun `tablet - lesson, retire and daily cards act, and the digest counts lessons`() = cards(mobile = false)

    @Config(qualifiers = PHONE)
    @Test fun `phone - lesson, retire and daily cards act, and the digest counts lessons`() = cards(mobile = true)

    private fun lines(mobile: Boolean) {
        server.route("GET /api/learn/sessions/s1/lessons", """{"suggested":1,"learned":[{"ledgerId":9,"itemId":"i","lesson":"Run tests first","place":"memory","canUndo":true}]}""")
        server.route("POST /api/learn/", """{}""")
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = server.start()
        val rough = dev.ohmyoops.ppm.protocol.RunOutcome.from(
            WireJson.parse("""{"id":1,"sessionId":"s1","project":"web","startedAt":100,"endedAt":200,"grade":"failed","errors":1}"""),
        )
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column {
                    val chat = rememberChatLearning(model, "s1", "web", idle = true, outcome = rough, stop = null)
                    ChatLearningLines(model, chat, "web")
                    // A PPM Assistant chat shows neither.
                    val assistant = rememberChatLearning(model, "s2", dev.ohmyoops.ppm.protocol.ASSISTANT_PROJECT_NAME, idle = true, outcome = rough, stop = null)
                    ChatLearningLines(model, assistant, dev.ohmyoops.ppm.protocol.ASSISTANT_PROJECT_NAME)
                }
            }
        }
        composeRule.waitUntil(5_000) { count("lessons-line-learned") == 1 }
        assertEquals(1, count("run-outcome-line-failed"))
        assertTrue(has("Failed run · 1 error"))
        assertTrue(has("PPM learned: Run tests first"))
        assertFalse(server.asked.any { it.contains("/sessions/s2/") })
        press("Runs")
        assertEquals("web", model.learning.project)
        assertTrue("a phone follows to Learning once", model.learning.takePhoneVisit())
        assertFalse(model.learning.takePhoneVisit())
        press("Undo")
        waitAsked("POST /api/learn/ledger/9/undo")
    }

    @Test fun `tablet - a failed run and a learned lesson show under the chat`() = lines(mobile = false)

    @Config(qualifiers = PHONE)
    @Test fun `phone - a failed run and a learned lesson show under the chat`() = lines(mobile = true)
}
