package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.schedules.NO_OWNER
import dev.ohmyoops.ppm.app.ui.schedules.ScheduleOwnerChoice
import dev.ohmyoops.ppm.app.ui.schedules.ScheduleOwnerField
import dev.ohmyoops.ppm.app.ui.schedules.scheduleOwnerOptions
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.schedules.parseScheduleOverview
import dev.ohmyoops.ppm.state.settings.ScheduleRowState
import dev.ohmyoops.ppm.state.settings.parseSchedulesList
import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A chat's footer chip listing the schedules its AI created (69d55090f), and "Owned by chat"
 * (`schedule-owner-field.tsx`, 9078491a3 / 3d7702165), on a tablet and a phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xxhdpi")
class ChatSchedulesOwnerUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val session = ScheduleRowState(id = 4, name = "Morning check", kind = "session", cronExpr = "0 8 * * *", targetSessionId = "abcdef12", nextFireAt = "2099-01-02T08:00:00.000Z")
    private val script = ScheduleRowState(id = 7, name = "Watch CI", kind = "script", mode = "always-on", createdBySessionId = "abcdef12")
    private val prompt = ScheduleRowState(id = 8, name = "Digest", kind = "prompt", cronExpr = "0 9 * * *", createdBySessionId = "abcdef12")

    private val noActions = object : SessionScheduleActions {
        override suspend fun setEnabled(id: Int, enabled: Boolean) = Unit
        override suspend fun delete(id: Int) = Unit
    }

    private fun showChip(mobile: Boolean, rows: List<ScheduleRowState>, opened: MutableList<Int>) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    Column {
                        SessionSchedulesChip(rows, narrow = mobile, actions = noActions, onRefresh = {}, onError = {}, onOpen = { opened += it })
                    }
                }
            }
        }
        composeRule.onNodeWithTag("session-schedules-chip").performClick()
        composeRule.waitForIdle()
    }

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun checkChip(mobile: Boolean) {
        val opened = mutableListOf<Int>()
        showChip(mobile, listOf(session, script, prompt), opened)
        composeRule.onNodeWithText("Script").assertExists()
        composeRule.onNodeWithText("Prompt").assertExists()
        assertEquals("the chat's own session schedule has no kind mark", 2, count("session-schedule-kind"))
        composeRule.onNodeWithText("Always on").assertExists()
        composeRule.onNodeWithText("Runs all the time").assertExists()
        composeRule.onNodeWithText("Schedules this chat set up", substring = true).assertExists()
        composeRule.onNode(hasTestTag("session-schedule-open") and hasAnyAncestor(hasTestTag("session-schedule-7"))).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(7), opened)
        // Open puts the popover away first.
        assertEquals(0, count("session-schedule-7"))
    }

    @Test
    fun `tablet - the chip lists the script and prompt schedules the chat created and opens one in Schedules`() = checkChip(mobile = false)

    @Test
    fun `phone - the chip lists the script and prompt schedules the chat created and opens one in Schedules`() = checkChip(mobile = true)

    @Test
    fun `only session schedules keep the older note`() {
        showChip(mobile = false, rows = listOf(session), opened = mutableListOf())
        composeRule.onNodeWithText("A schedule sends its prompt into this chat on its own", substring = true).assertExists()
        assertEquals(0, count("session-schedule-kind"))
        assertEquals("cadence lines as before", "Daily at 08:00 · Repeats", scheduleItemLines(session, on = true) { "x" }.first)
        assertEquals("Not running", scheduleItemLines(script, on = false) { "x" }.second)
    }

    @Test
    fun `the owner and its title are read from both schedule answers`() {
        val json = WireJson.parse("""[{"id":7,"name":"Watch CI","kind":"script","created_by_session_id":"abcdef12","owner_title":"Fix CI"}]""")
        val row = parseSchedulesList(json).single()
        assertEquals("abcdef12", row.createdBySessionId)
        assertEquals("Fix CI", row.ownerTitle)
        val overview = parseScheduleOverview(WireJson.parse("""{"id":7,"name":"Watch CI","kind":"script","created_by_session_id":null}"""))!!
        assertNull(overview.createdBySessionId)
    }

    @Test
    fun `the owner list keeps an owner that is no longer a recent chat`() {
        val chats = listOf(ScheduleChatOption("c1", "Chat one"))
        assertEquals(listOf(NO_OWNER, "c1"), scheduleOwnerOptions(NO_OWNER, null, chats).map { it.value })
        assertEquals(listOf("No chat", "Fix CI", "Chat one"), scheduleOwnerOptions("gone", "Fix CI", chats).map { it.label })
        assertEquals("Its current chat", scheduleOwnerOptions("gone", null, chats)[1].label)
    }

    private fun showOwner(mobile: Boolean) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                ScheduleOwnerField(
                    scheduleId = 7,
                    projectName = "p",
                    ownerId = "gone",
                    ownerTitle = "Fix CI",
                    loadChats = { listOf(ScheduleChatOption("c1", "Chat one")) },
                    save = {},
                    onResult = {},
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun fieldHeight() = with(composeRule.density) { composeRule.onNodeWithTag("schedule-owner-7").fetchSemanticsNode().size.height.toDp() }

    @Test
    fun `tablet - the field is 28 dp, labelled, and shows an owner no longer among the recent chats`() {
        showOwner(mobile = false)
        composeRule.onNodeWithText("Owned by chat").assertExists()
        composeRule.onNodeWithText("That chat's footer lists this schedule. It changes nothing else, and is saved at once.").assertExists()
        composeRule.onNodeWithText("Fix CI").assertExists()
        assertEquals(28.dp, fieldHeight())
    }

    @Test
    fun `phone - the field is 26 dp`() {
        showOwner(mobile = true)
        composeRule.onNodeWithText("Fix CI").assertExists()
        assertEquals(26.dp, fieldHeight())
    }

    @Test
    fun `a pick is saved at once, and a refused one goes back with the server's sentence`() = runBlocking {
        val choice = ScheduleOwnerChoice(null)
        val saves = mutableListOf<String?>()
        val toasts = mutableListOf<ErrorToastMessage>()
        choice.change("c2", { saves += it }, { toasts += it })
        assertEquals("c2", choice.value)
        assertEquals("Its chat lists this schedule now", toasts.last().title)
        assertEquals(ErrorToastMessage.Kind.SUCCESS, toasts.last().kind)
        choice.change(NO_OWNER, { saves += it }, { toasts += it })
        assertEquals("No chat lists this schedule now", toasts.last().title)
        choice.change("c1", { saves += it; error("That chat is in another project") }, { toasts += it })
        assertEquals(NO_OWNER, choice.value)
        assertEquals("That chat is in another project", toasts.last().title)
        assertEquals(ErrorToastMessage.Kind.ERROR, toasts.last().kind)
        assertEquals(listOf("c2", null, "c1"), saves)
        // The same choice again saves nothing.
        choice.change(NO_OWNER, { saves += it }, { toasts += it })
        assertEquals(3, saves.size)
        // Another device moved it: followed.
        choice.follow("c9")
        assertEquals("c9", choice.value)
    }
}
