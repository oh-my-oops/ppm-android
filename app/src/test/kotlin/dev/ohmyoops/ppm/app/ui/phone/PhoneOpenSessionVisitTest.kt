package dev.ohmyoops.ppm.app.ui.phone

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A tab opened from inside a chat (a session card's Open session, a turn chip) is shown on the phone.
 * The phone's screen follows its own history, so the tab used to open behind the chat that asked for it
 * and Open session looked dead (anh, 2026-12-08).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
class PhoneOpenSessionVisitTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test
    fun aTabOpenedFromInsideAChat_isShownOnThePhone() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = PrefsStore(context).apply { put("onboarding.dismissed", "1") }
        val model = AppModel(context).apply { selectedProject = "ppm" }
        val here = WorkspaceTab(
            id = "editor:src/Main.kt",
            type = "editor",
            title = "Main.kt",
            projectId = "ppm",
            metadata = buildJsonObject {
                put("filePath", "src/Main.kt")
                put("inlineContent", "fun main() {}\n")
            },
        )
        val opened = WorkspaceTab(
            id = "git-diff:src/Main.kt",
            type = "git-diff",
            title = "Main.kt",
            projectId = "ppm",
            metadata = buildJsonObject {
                put("filePath", "src/Main.kt")
                put("diff", "@@ -1,1 +1,2 @@\n-old\n+new\n")
            },
        )
        val nav = PhoneNav(initialTabId = here.id)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneShell(model = model, nav = nav, prefs = prefs, overrideOpenTabs = listOf(here, opened))
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("phone-editor-screen").assertExists()

        // What openLinkedSession does once the session's tab is open.
        composeRule.runOnIdle { model.requestPhoneVisit(opened.id) }
        composeRule.waitForIdle()
        assertEquals(opened.id, nav.currentTabId)
        composeRule.onNodeWithTag("phone-diff-screen").assertExists()

        // The visit is followed once: going elsewhere afterwards is not pulled back to it.
        composeRule.runOnIdle { nav.visitTab(here.id) }
        composeRule.waitForIdle()
        assertEquals(here.id, nav.currentTabId)
    }
}
