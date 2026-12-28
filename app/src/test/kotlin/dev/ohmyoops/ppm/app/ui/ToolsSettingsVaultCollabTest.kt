package dev.ohmyoops.ppm.app.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import dev.ohmyoops.ppm.app.ui.settings.SessionCollabPairLimitsList
import dev.ohmyoops.ppm.protocol.SessionCollabPairLimits
import dev.ohmyoops.ppm.protocol.WireJson
import androidx.compose.ui.Modifier
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.settings.SessionCollabSettings
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings → Tools: the Tasks and Vault switches, design screenshots and the session-collaboration limits. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class ToolsSettingsVaultCollabTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private fun show(
        mobile: Boolean,
        toggles: MutableList<Pair<String, Boolean>>,
        collab: MutableList<Pair<String, JsonElement>>,
        pairLimits: (@Composable () -> Unit)? = null,
    ) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ToolsSettingsContent(
                        ppmTools = mapOf("create_session" to true),
                        onToggleTool = { id, on -> toggles += id to on },
                        sessionCollab = SessionCollabSettings(maxDepth = 2),
                        onSessionCollab = { k, v -> collab += k to v },
                        sessionPairLimits = pairLimits,
                    )
                }
            }
        }
    }

    @Test
    fun `vault tools start off and a limit is clamped before it is saved (phone)`() {
        val toggles = mutableListOf<Pair<String, Boolean>>()
        val collab = mutableListOf<Pair<String, JsonElement>>()
        show(mobile = true, toggles, collab)
        composeRule.onNodeWithTag("ppm-tool-toggle-vault_read").performScrollTo()
        composeRule.onNodeWithText("Read vault items (vault_read)").assertExists()
        composeRule.onNodeWithTag("ppm-tool-toggle-vault_read").performClick()
        assertEquals(listOf("vault_read" to true), toggles)
        composeRule.onNodeWithTag("session-collab-maxRunningSpawned").performScrollTo().performTextReplacement("99")
        composeRule.onNodeWithTag("session-collab-maxRunningSpawned").performImeAction()
        assertEquals(listOf<Pair<String, JsonElement>>("maxRunningSpawned" to JsonPrimitive(20)), collab)
    }

    @Test
    fun `tasks, branch review and design screenshots are listed with the ask switch (tablet)`() {
        val toggles = mutableListOf<Pair<String, Boolean>>()
        val collab = mutableListOf<Pair<String, JsonElement>>()
        show(mobile = false, toggles, collab)
        composeRule.onNodeWithText("Open Branch Review (open_branch_review)").assertExists()
        composeRule.onNodeWithText("Screenshot designs (design_screenshot)").assertExists()
        composeRule.onNodeWithText("Tell the manager now (ppm_task_notify_manager)").assertExists()
        composeRule.onNodeWithText("How deep").assertExists()
        composeRule.onNodeWithText("How long a session waits for a reply before going on. 1–60 min.").assertExists()
        composeRule.onNodeWithTag("session-collab-ask").performScrollTo().performClick()
        assertEquals(listOf<Pair<String, JsonElement>>("askBeforeCreate" to JsonPrimitive(false)), collab)
    }

    private val limits = SessionCollabPairLimits.from(
        WireJson.parse(
            """{"windowMinutes":90,"global":20,"pairLimitOn":false,
               "projects":[{"name":"ppm","limit":5},{"name":"other","limit":null}],
               "pairs":[{"key":"a|b","project":"ppm","titles":["Manager",""],"limit":null,"used":3}]}""",
        ),
    )

    private fun limitsScreen(mobile: Boolean, saved: MutableList<Triple<String, String, Int?>>) {
        show(mobile, mutableListOf(), mutableListOf()) {
            SessionCollabPairLimitsList(limits, null, 1) { map, id, limit -> saved += Triple(map, id, limit) }
        }
    }

    private fun limitsRoundTrip(mobile: Boolean) {
        val saved = mutableListOf<Triple<String, String, Int?>>()
        limitsScreen(mobile, saved)
        composeRule.onNodeWithText(
            "Automatic messages in 90 minutes, in place of the 20 above. 0–200; 0 means no limit. Empty uses the limit above." +
                " Automatic messages between chats are not limited right now.",
        ).assertExists()
        composeRule.onNodeWithText("Manager ↔ Untitled chat").assertExists()
        composeRule.onNodeWithText("ppm · 3 used in this window").assertExists()
        composeRule.onNodeWithTag("pair-limit-project-other").assertDoesNotExist()

        composeRule.onNodeWithTag("pair-limit-pair-a|b").performScrollTo().performTextReplacement("999")
        composeRule.onNodeWithTag("pair-limit-pair-a|b").performImeAction()
        assertEquals(Triple("pairLimits", "a|b", 200), saved.first())

        saved.clear()
        composeRule.onNodeWithTag("pair-limit-project-ppm-clear").performScrollTo().performClick()
        assertEquals(Triple<String, String, Int?>("projectPairLimits", "ppm", null), saved.first())

        composeRule.onNodeWithTag("pair-limit-add-project").performScrollTo().performClick()
        composeRule.onNodeWithText("other").performClick()
        composeRule.onNodeWithTag("pair-limit-project-other").assertExists()
    }

    @Test
    fun `limits for one project or pair are listed, clamped, removed and added (phone)`() = limitsRoundTrip(mobile = true)

    @Test
    fun `limits for one project or pair are listed, clamped, removed and added (tablet)`() = limitsRoundTrip(mobile = false)

    @Test
    fun `the manager switch is saved`() {
        val collab = mutableListOf<Pair<String, JsonElement>>()
        show(mobile = false, mutableListOf(), collab)
        composeRule.onNodeWithTag("session-collab-ask-manager").performScrollTo().performClick()
        assertEquals(listOf<Pair<String, JsonElement>>("askBeforeManagerCreate" to JsonPrimitive(false)), collab)
    }

    @Test
    fun `an unread limit list says so`() {
        show(mobile = true, mutableListOf(), mutableListOf()) { SessionCollabPairLimitsList(null, "HTTP 500", 0) { _, _, _ -> } }
        composeRule.onNodeWithText("Could not read the limits: HTTP 500").assertExists()
    }
}
