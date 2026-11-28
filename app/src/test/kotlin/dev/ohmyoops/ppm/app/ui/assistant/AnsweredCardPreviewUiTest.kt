package dev.ohmyoops.ppm.app.ui.assistant

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A folded answered card previews the reply and the manager's answer (`13272c7ef`), phone and tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h900dp-xhdpi")
class AnsweredCardPreviewUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private fun card(id: String, followUp: String) = AssistantCard.from(
        WireJson.parse(
            """{"id":"$id","kind":"needs_decision","projectName":"web","sessionId":"m1","title":"Ship tonight?","body":"b",
            "payload":{},"status":"answered","okOffered":true,"createdAt":1000,"updatedAt":1000,
            "answer":{"by":"user","channel":"ppm","at":2000,"reply":"x"}$followUp}""",
        ),
    )!!

    private fun check(mobile: Boolean) {
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        val withAnswer = card(
            "p1",
            ""","followUp":{"text":"**Không ạ** — chạy cái này *tốn quota*.\n- Còn lại 15%.","truncated":false,"at":3000,"reply":"Có tốn quota không?"}""",
        )
        val withNewCard = card("p2", ""","followUp":{"text":"","truncated":false,"at":3000,"newCards":[{"id":"n1","title":"Chạy lại?"}]}""")
        val plain = card("p3", "")
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                androidx.compose.foundation.layout.Column {
                    AnsweredCardFold(model, withAnswer)
                    AnsweredCardFold(model, withNewCard)
                    AnsweredCardFold(model, plain)
                }
            }
        }
        composeRule.onNode(hasText("You: Có tốn quota không?"), useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(hasText("Manager: Không ạ — chạy cái này tốn quota. Còn lại 15%."), useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNode(hasText("Manager: New card: “Chạy lại?”"), useUnmergedTree = true).assertIsDisplayed()
        // Two previews, none on the card nobody answered.
        assertEquals(2, composeRule.onAllNodesWithTag("assistant-answered-preview", useUnmergedTree = true).fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("assistant-answered-p3").assertIsDisplayed()
    }

    @Test fun `tablet - the folded card shows the reply and two lines of the answer`() = check(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - the folded card shows the reply and two lines of the answer`() = check(mobile = true)
}
