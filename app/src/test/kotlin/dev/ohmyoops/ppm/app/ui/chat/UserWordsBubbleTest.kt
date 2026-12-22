package dev.ohmyoops.ppm.app.ui.chat

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatMessageView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

/** Every text on screen, without the invisible marks the bubble breaks its lines with. */
internal fun ComposeTestRule.drawnText(): String {
    waitForIdle()
    return onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .flatMap { it.config[SemanticsProperties.Text] }
        .joinToString("\n") { it.text }
        .filterNot { it == '\u200B' || it == '\uFEFF' }
}

/**
 * Words forwarded from a PPM Assistant card (`message-user-bubble.tsx`): the text, a line saying
 * where they came from and the card's title, never the blocks. The messages are the web
 * encoder's own (`user-words-blocks.json`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class UserWordsBubbleTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val fixtures = WireJson.parse(checkNotNull(javaClass.getResource("/user-words-blocks.json")).readText()) as JsonObject
    private val title = "Pick a colour for the <demo> banner & its \"border\" – xanh hay đỏ"

    private fun bubble(mobile: Boolean, case: String) {
        val stored = (fixtures.getValue(case) as JsonObject).getValue("stored").jsonPrimitive.content
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                ChatMessageView(ChatItem("u1", ChatItem.Role.USER, listOf(ChatBlock.Text(stored)), Instant.parse("2026-12-20T07:08:09Z")), actions = null)
            }
        }
    }

    private fun copies() {
        composeRule.onNodeWithText("Copy").performClick()
        composeRule.waitForIdle()
        val clip = ApplicationProvider.getApplicationContext<Context>().getSystemService(ClipboardManager::class.java)
        assertEquals("Blue", clip.primaryClip!!.getItemAt(0).text.toString())
    }

    private fun shows(text: String) = composeRule.drawnText().let { assertTrue("not shown: $text in\n$it", text in it) }

    private fun hides(text: String) = composeRule.drawnText().let { assertFalse("shown: $text in\n$it", text in it) }

    private fun cardChoice(mobile: Boolean) {
        bubble(mobile, "card")
        shows("Blue")
        shows("Your choice, forwarded from a PPM Assistant card in PPM")
        composeRule.onNodeWithTag("user-words-card-title", useUnmergedTree = true).assertExists()
        shows(title)
        hides("ppm-user-words-v1")
        hides("ppm-card-context-v1")
        hides("Typed by the user")
        hides("<ppm-")
        copies()
    }

    @Test
    fun `on a phone a choice shows the text, where it came from and the card's title`() = cardChoice(mobile = true)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `on a tablet a choice shows the same`() = cardChoice(mobile = false)

    @Test
    fun `an OK says so`() {
        bubble(mobile = true, "cardFiledByChat")
        shows("Your OK, forwarded from a PPM Assistant card in PPM")
        shows("Banner is painted")
        hides("ppm-card-context-v1")
    }

    @Test
    fun `typed words from Telegram with no card block show no title`() {
        bubble(mobile = true, "telegramNoCard")
        shows("Ship it tomorrow")
        shows("Your words, forwarded from a PPM Assistant card on Telegram")
        composeRule.onNodeWithTag("user-words-card-title", useUnmergedTree = true).assertDoesNotExist()
        hides("ppm-user-words-v1")
    }

    @Test
    fun `a block of a version the app does not know stays as text`() {
        bubble(mobile = true, "wordsVersion2")
        shows("Use blue please")
        // The text is two lines until "Show more".
        composeRule.onNodeWithText("Show more", useUnmergedTree = true).performClick()
        shows("ppm-user-words-v2")
        hides("forwarded from a PPM Assistant card in PPM")
    }
}
