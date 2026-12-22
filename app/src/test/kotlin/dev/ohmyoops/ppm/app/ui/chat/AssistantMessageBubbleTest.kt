package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatMessageView
import dev.ohmyoops.ppm.chat.ChatSessionOpener
import dev.ohmyoops.ppm.chat.ChatSessionTarget
import dev.ohmyoops.ppm.chat.LocalAssistantName
import dev.ohmyoops.ppm.chat.LocalChatSessionOpener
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

/**
 * A message the PPM Assistant sent into a chat (`from-session-bubble.tsx`): headed with the
 * Assistant's name, a line saying how its turn started, and never the blocks. The messages are the
 * web encoder's own (`assistant-blocks.json`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class AssistantMessageBubbleTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val fixtures = WireJson.parse(checkNotNull(javaClass.getResource("/assistant-blocks.json")).readText()) as JsonObject
    private val opened = mutableListOf<ChatSessionTarget>()

    private fun bubble(mobile: Boolean, case: String) {
        val stored = (fixtures.getValue(case) as JsonObject).getValue("stored").jsonPrimitive.content
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalAssistantName provides "Jarvis", LocalChatSessionOpener provides ChatSessionOpener { opened += it }) {
                    ChatMessageView(ChatItem("u1", ChatItem.Role.USER, listOf(ChatBlock.Text(stored)), Instant.parse("2026-12-20T07:08:09Z")), actions = null)
                }
            }
        }
    }

    private fun shows(text: String) = composeRule.drawnText().let { assertTrue("not shown: $text in\n$it", text in it) }

    private fun hides(text: String) = composeRule.drawnText().let { assertFalse("shown: $text in\n$it", text in it) }

    private fun asked(mobile: Boolean) {
        bubble(mobile, "askedInPpm")
        shows("Jarvis")
        shows("How far is the banner?")
        shows("Asked by Jarvis · started by you in PPM")
        hides("other text in that turn")
        hides("<ppm-")
        hides("Its turn was started")
        composeRule.onNodeWithContentDescription("Open the PPM Assistant").performClick()
        assertEquals(listOf("__assistant__" to "assistant-session-1"), opened.map { it.projectName to it.sessionId })
    }

    @Test
    fun `on a phone the Assistant's message is headed with its name and how the turn started`() = asked(mobile = true)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-xhdpi")
    fun `on a tablet it shows the same`() = asked(mobile = false)

    @Test
    fun `a turn from Telegram that other text reached says both`() {
        bubble(mobile = true, "telegramUntrusted")
        shows("Asked by Jarvis · started by you on Telegram · other text in that turn")
        hides("<ppm-")
    }

    @Test
    fun `a turn PPM started says so`() {
        bubble(mobile = true, "afterRestart")
        shows("Asked by Jarvis · started by PPM on a report · other text in that turn")
        hides("<ppm-")
    }

    @Test
    fun `a provenance block on another session's message stays text`() {
        bubble(mobile = true, "provenanceOnOrdinarySender")
        shows("Helper <chat>")
        hides("Asked by")
    }
}
