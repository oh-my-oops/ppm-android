package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.LocalSettingsToolActions
import dev.ohmyoops.ppm.chat.SettingsToolActions
import dev.ohmyoops.ppm.chat.ToolCardView
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.SettingsInstallProgress
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.ToolBlock
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PHONE = "w411dp-h891dp-xxhdpi"
private const val TABLET = "w1280dp-h900dp-xhdpi"

/**
 * The PPM Assistant's settings tool card (`settings-tool-card.tsx`): before → after per change, how
 * it was allowed, Undo per change with its failure said on the card, an install's progress, and a
 * declined card's sentence. On a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class SettingsToolCardTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private class Actions(val fail: String? = null, val progress: SettingsInstallProgress? = null) : SettingsToolActions {
        val undone = mutableListOf<Long>()

        override suspend fun undo(changeId: Long) {
            undone += changeId
            if (fail != null) throw PpmError.Server(409, fail)
        }

        override suspend fun installProgress(component: String) = progress
    }

    private fun show(mobile: Boolean, actions: SettingsToolActions?, tool: ToolBlock) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalSettingsToolActions provides actions) { ToolCardView(tool, completed = true) }
            }
        }
    }

    private val changed = ToolBlock(
        toolUseId = "t1",
        name = "mcp__ppm-assistant__settings_set",
        input = WireJson.parse("""{"changes":[{"key":"theme","value":"light"},{"key":"voice.cleanup_enabled","value":false}]}"""),
        result = ToolOutcome(
            """[{"type":"text","text":"{\"outcome\":\"changed\",\"approval\":\"full\",\"changes\":[{\"changeId\":7,\"key\":\"theme\",\"label\":\"Theme\",\"before\":\"Dark\",\"after\":\"Light\"},{\"changeId\":8,\"key\":\"voice.cleanup_enabled\",\"label\":\"Voice Input → Haiku clean-up\",\"before\":\"On\",\"after\":\"Off\"}]}"}]""",
            isError = false,
        ),
    )

    private fun undoesOneChange(mobile: Boolean) {
        val actions = Actions()
        show(mobile, actions, changed)
        composeRule.onNodeWithText("2 settings changed", substring = true).assertExists()
        composeRule.onNodeWithText("Full mode, no card", substring = true).assertExists()
        composeRule.onNodeWithText("Dark → Light").assertExists()
        composeRule.onNodeWithTag("undo-change-7").assertHeightIsEqualTo(if (mobile) 26.dp else 28.dp)
        composeRule.onNodeWithTag("undo-change-7").performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithText("Undone").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(listOf(7L), actions.undone)
        // The other change keeps its Undo.
        composeRule.onNodeWithTag("undo-change-8").assertExists()
    }

    @Test
    fun `Undo puts one change back on a tablet`() = undoesOneChange(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `Undo puts one change back on a phone`() = undoesOneChange(mobile = true)

    @Test
    fun `an Undo the server refuses says why on the card`() {
        val actions = Actions(fail = "Changed again since (now Dark) — can't undo.")
        show(mobile = false, actions, changed)
        composeRule.onNodeWithTag("undo-change-7").performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("settings-undo-error").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Not undone:", substring = true).assertExists()
        composeRule.onNodeWithTag("undo-change-7").assertExists()
    }

    @Test
    fun `with nothing to undo through, the card offers no Undo`() {
        show(mobile = false, actions = null, tool = changed)
        composeRule.onNodeWithText("Dark → Light").assertExists()
        assertEquals(0, composeRule.onAllNodesWithTag("undo-change-7").fetchSemanticsNodes().size)
    }

    @Config(qualifiers = PHONE)
    @Test
    fun `a declined card says so in a person's words`() {
        val tool = ToolBlock(
            toolUseId = "t2",
            name = "ppm_assistant:settings_set",
            input = WireJson.parse("""{"server":"ppm_assistant","tool":"settings_set","arguments":{"changes":[{"key":"theme"}]}}"""),
            result = ToolOutcome("""{"outcome":"declined"}""", isError = true),
        )
        show(mobile = true, Actions(), tool)
        composeRule.onNodeWithText("Change theme").assertExists()
        composeRule.onNodeWithText("Not changed: declined on the card.").assertExists()
    }

    private fun installProgress(mobile: Boolean) {
        val tool = ToolBlock(
            toolUseId = "t3",
            name = "mcp__ppm-assistant__settings_install",
            input = WireJson.parse("""{"component":"whisper","option":"base"}"""),
            result = ToolOutcome("""{"outcome":"installing","approval":"card","changes":[],"install":{"component":"whisper","option":"base"}}""", isError = false),
        )
        show(mobile, Actions(progress = SettingsInstallProgress(40_000_000, 150_000_000, idle = false, error = null, phase = "Downloading", installed = false)), tool)
        composeRule.onNodeWithText("Installing whisper (base)", substring = true).assertExists()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("install-state-running").fetchSemanticsNodes().isNotEmpty() }
        composeRule.onNodeWithText("Downloading · 40 MB of 150 MB").assertExists()
        composeRule.onNodeWithText("You can close this; Telegram and Settings follow it too.").assertExists()
    }

    @Test
    fun `an install shows its progress on a tablet`() = installProgress(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `an install shows its progress on a phone`() = installProgress(mobile = true)
}
