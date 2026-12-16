package dev.ohmyoops.ppm.app.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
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
import dev.ohmyoops.ppm.chat.PendingApprovalCard
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ApprovalRequest
import dev.ohmyoops.ppm.protocol.prettyString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.ZoneId

/**
 * Long approval cards stay answerable (`approval-card-long-content.tsx`): a long block scrolls inside
 * its cap with Show all to read it whole, a short one has no button; and a chat's deferred cards sit
 * above its composer with when they were asked and how long they wait. Phone and tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class LongApprovalCardsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private val longInput = JsonObject(mapOf("files" to JsonArray((1..200).map { JsonPrimitive("src/file-$it.ts") })))
    private val longLines = longInput.prettyString.removeSuffix("\n").split("\n").size

    private fun cards(mobile: Boolean) {
        val long = ApprovalRequest("r1", "Edit", longInput)
        val short = ApprovalRequest("r2", "Read", JsonObject(mapOf("file_path" to JsonPrimitive("a.ts"))))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PendingApprovalCard(long, { _, _ -> })
                    PendingApprovalCard(short, { _, _ -> })
                }
            }
        }
        // The long input is capped and says how much there is; the short one has no button.
        assertEquals(2, count("approval-input-capped"))
        assertEquals(1, count("approval-input-toggle"))
        val showAll = "Show all " + String.format(java.util.Locale.US, "%,d", longLines) + " lines"
        composeRule.onNode(hasText(showAll), useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(1, count("approval-input-open"))
        composeRule.onNode(hasText("Collapse"), useUnmergedTree = true).performScrollTo().performClick()
        assertEquals(2, count("approval-input-capped"))
        // Allow stays on the long card.
        assertEquals(2, composeRule.onAllNodes(hasText("Allow"), useUnmergedTree = true).fetchSemanticsNodes().size)
    }

    @Test fun `tablet - a long input scrolls inside its cap and opens whole`() = cards(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - a long input scrolls inside its cap and opens whole`() = cards(mobile = true)

    private fun deferred(mobile: Boolean) {
        val script = (1..150).joinToString("\\n") { "console.log($it)" }
        val zone = ZoneId.systemDefault()
        server.route(
            "GET /api/sessions-collab/deferred",
            """{"cards":[{"id":"d1","sessionId":"s1","projectName":"web","createdAt":1765900000000,"expiresAt":1765986400000,
            "input":{"kind":"schedule","action":"propose_script","summary":{"headline":"Run nightly.ts every night","facts":[
              {"label":"Why","value":"""" + (1..12).joinToString("\\n") { "Reason line " + it } + """"}],
              "body":{"label":"Script","text":"$script","format":"code"}}}}]}""",
        )
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = server.start()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) { DeferredApprovalsBar(model, "s1") }
        }
        composeRule.waitUntil(5_000) { count("deferred-approval-d1") == 1 }
        composeRule.onNodeWithTag("deferred-approvals", useUnmergedTree = true).assertIsDisplayed()
        val header = "Asked at " + deferredTime(1765900000000, false, zone) + ", waits until " + deferredTime(1765986400000, true, zone) +
            ". The chat goes on meanwhile; PPM tells it your answer."
        composeRule.onNode(hasText(header), useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(hasText("Run nightly.ts every night"), useUnmergedTree = true).assertExists()
        // The 150-line script and the long fact each scroll inside their caps, with Show all.
        assertEquals(1, count("approval-summary-text-capped"))
        composeRule.onNode(hasText("Show all 150 lines"), useUnmergedTree = true).assertExists()
        assertEquals(1, count("approval-fact-capped"))
        assertEquals(1, count("approval-fact-toggle"))
        assertEquals(true, server.asked.any { it == "GET /api/sessions-collab/deferred?session=s1" })
    }

    @Test fun `tablet - a deferred card waits above the composer with its times`() = deferred(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - a deferred card waits above the composer with its times`() = deferred(mobile = true)

    @Test fun `a deferred card's deadline names the day`() {
        val utc = ZoneId.of("UTC")
        assertEquals("16:26", deferredTime(1765902360000, false, utc))
        assertEquals(true, Regex("^\\p{L}+\\.? 16:26$").matches(deferredTime(1765902360000, true, utc)))
    }
}
