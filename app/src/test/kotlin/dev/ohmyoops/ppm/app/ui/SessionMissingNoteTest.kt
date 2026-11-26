package dev.ohmyoops.ppm.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.SessionRecoveredNotice
import dev.ohmyoops.ppm.chat.TurnStopBar
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ChatEvent
import dev.ohmyoops.ppm.protocol.ResumeHandoffEntry
import dev.ohmyoops.ppm.protocol.TurnStop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A chat Claude Code lost (`turn-stop-bar.tsx`, `session-recovered-notice.tsx`), on a phone and a tablet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xxhdpi")
class SessionMissingNoteTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val missingOff = TurnStop(
        "Claude Code no longer has this chat's history.\nRecovery is off, so nothing was sent.",
        "error_session_missing",
        at = 5,
    )

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun showStop(mobile: Boolean, stop: TurnStop, calls: MutableList<String>) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                TurnStopBar(
                    stop,
                    onContinue = { calls += "continue" },
                    onNewChat = { calls += "new" },
                    onOpenAccounts = { calls += "accounts" },
                    onOpenRecoverySettings = { calls += "settings" },
                )
            }
        }
    }

    @Test
    fun `tablet - the note offers a fresh start, a new chat and the setting, never Continue`() {
        val calls = mutableListOf<String>()
        showStop(mobile = false, missingOff, calls)
        assertEquals(1, count("turn-stop-session-missing"))
        assertEquals(0, count("turn-stop-continue"))
        composeRule.onNodeWithText("Recover chats like this automatically", substring = true).assertExists()
        composeRule.onNodeWithTag("turn-stop-recovery-settings", useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag("turn-stop-new-chat", useUnmergedTree = true).performClick()
        assertEquals(listOf("settings", "new"), calls)
        composeRule.onNodeWithTag("turn-stop-start-fresh", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals("Start fresh only puts the note away", 0, count("turn-stop-session-missing"))
        assertEquals(listOf("settings", "new"), calls)
    }

    @Test
    fun `phone - two pills and no settings link`() {
        val calls = mutableListOf<String>()
        showStop(mobile = true, missingOff, calls)
        assertEquals(1, count("turn-stop-start-fresh"))
        assertEquals(1, count("turn-stop-new-chat"))
        assertEquals(0, count("turn-stop-recovery-settings"))
        composeRule.onNodeWithTag("turn-stop-new-chat", useUnmergedTree = true).performClick()
        assertEquals(listOf("new"), calls)
    }

    private val signedOut = TurnStop("Claude Code on this computer is signed out.\nSign in again.", null, at = 9)

    @Test
    fun `tablet - a signed-out CLI gets Accounts beside Continue`() {
        val calls = mutableListOf<String>()
        showStop(mobile = false, signedOut, calls)
        composeRule.onNodeWithTag("turn-stop-accounts", useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag("turn-stop-continue", useUnmergedTree = true).performClick()
        assertEquals(listOf("accounts", "continue"), calls)
        assertEquals(0, count("turn-stop-session-missing"))
    }

    @Test
    fun `phone - a signed-out CLI gets Accounts beside Continue`() {
        val calls = mutableListOf<String>()
        showStop(mobile = true, signedOut, calls)
        composeRule.onNodeWithTag("turn-stop-accounts", useUnmergedTree = true).performClick()
        composeRule.onNodeWithTag("turn-stop-continue", useUnmergedTree = true).performClick()
        assertEquals(listOf("accounts", "continue"), calls)
    }

    @Test
    fun `a recovered chat is one quiet line, with what was sent behind a toggle`() {
        val event = ChatEvent.SessionRecovered(
            turns = 4,
            omittedTurns = 2,
            entries = listOf(
                ResumeHandoffEntry(1, "start", "Started.", null),
                ResumeHandoffEntry(2, "go on", "Went on.", null),
                ResumeHandoffEntry(3, "fix the test", "Fixed it.", "Edit ×2"),
                ResumeHandoffEntry(4, "thanks", "Any time.", null),
            ),
        )
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { SessionRecoveredNotice(event) }
        }
        assertEquals(1, count("session-recovered-notice"))
        assertEquals(0, count("session-recovered-sent"))
        composeRule.onNodeWithTag("session-recovered-toggle", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertEquals(1, count("session-recovered-sent"))
        composeRule.onNodeWithText("fix the test", substring = true).assertExists()
        // The newest three show; the first waits behind "Show 1 earlier turn".
        composeRule.onNodeWithText("Show 1 earlier turn").assertExists()
        assertEquals(0, composeRule.onAllNodesWithText("start").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("session-recovered-show-all", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        assertTrue(composeRule.onAllNodesWithText("start", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `an idle lost chat's composer says the next message starts fresh`() {
        assertEquals("Message to start fresh…", composerPlaceholder(running = false, idle = idleComposerPlaceholder(missingOff)))
        assertEquals("Follow-up or Stop...", composerPlaceholder(running = true, idle = idleComposerPlaceholder(missingOff)))
        assertEquals("Will send when reconnected...", composerPlaceholder(running = false, offline = true, idle = idleComposerPlaceholder(missingOff)))
        assertNull(idleComposerPlaceholder(TurnStop("boom", null)))
        assertFalse(composerPlaceholder(running = false, idle = null).contains("fresh"))
    }
}
