package dev.ohmyoops.ppm.app.ui.assistant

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
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A card's rounds of reply and answer (`card-followup-thread.tsx`) and the chat it is about (`card-working-chat.tsx`), phone and tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class CardFollowUpThreadUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private val rounds = ""","followUps":[
        {"id":"card-a","text":"**Đã chạy** xong.","truncated":false,"at":3000,"newCards":[],"reply":"Chạy lại test giúp anh"},
        {"id":"card-b","text":"","truncated":false,"at":0,"newCards":[],"reply":"Còn lỗi nào không?","state":"stopped"},
        {"id":"card-c","text":"","truncated":false,"at":0,"newCards":[],"reply":"Xong chưa em?","state":"waiting"}],
        "openChat":{"sessionId":"s9","providerId":"codex","title":"Fix login","via":"task","taskRef":"ppm/12"}"""

    private fun show(mobile: Boolean): AppModel {
        for ((k, v) in ScriptedAssistantServer.base()) server.route(k, v)
        val (model, _) = server.model()
        val card = AssistantCard.from(WireJson.parse(ScriptedAssistantServer.card("f1", "needs_decision", rounds)))!!
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { AssistantCardView(model, card) }
            }
        }
        composeRule.waitForIdle()
        return model
    }

    private fun node(text: String) = composeRule.onNode(hasText(text), useUnmergedTree = true)

    private fun check(mobile: Boolean) {
        val model = show(mobile)
        // Each round in order: the reply over its answer, a stopped round says so, the last still waits.
        node("Chạy lại test giúp anh").performScrollTo().assertIsDisplayed()
        node("Đã chạy xong.").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("assistant-followup-round-0-answered", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("assistant-followup-round-1-stopped", useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("assistant-followup-round-2-waiting", useUnmergedTree = true).assertExists()
        node(FOLLOWUP_STOPPED_NOTE).performScrollTo().assertIsDisplayed()
        node(FOLLOWUP_WAITING_NOTE).performScrollTo().assertIsDisplayed()
        assertEquals(1, composeRule.onAllNodesWithTag("assistant-followup-waiting", useUnmergedTree = true).fetchSemanticsNodes().size)

        // The chat working on the card's task, opened from the card.
        composeRule.onNodeWithTag("assistant-card-working-chat", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        node("Working on ppm/12").assertIsDisplayed()
        node("Fix login").assertIsDisplayed()
        composeRule.onNodeWithTag("assistant-card-open-working-chat", useUnmergedTree = true).performScrollTo().performClick()
        // This scripted PPM has no project "web": the open says so rather than opening nothing.
        composeRule.waitUntil(5_000) { model.toasts.isNotEmpty() }
        assertEquals("web is not a project in this PPM any more.", model.toasts.last().message.title)
    }

    @Test fun `tablet - every round shows, and the working chat opens from the card`() = check(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - every round shows, and the working chat opens from the card`() = check(mobile = true)
}
