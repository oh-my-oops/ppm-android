package dev.ohmyoops.ppm.app.ui.settings.overnight

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.ohmyoops.ppm.app.ui.assistant.AssistantCardView
import dev.ohmyoops.ppm.app.ui.assistant.ScriptedAssistantServer
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.ProjectInfo
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PHONE = "w400dp-h860dp-xxhdpi"

/**
 * Settings → Overnight (`overnight-settings-section.tsx`, ppm/162): the level cards and No limits'
 * typed confirmation, a dangerous category switched off, the pending card banner, Save, the recent
 * nights with Stop and Dismiss; and the Overnight report and evening cards. Each on a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w800dp-h1280dp")
class OvernightSettingsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun has(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun click(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick()

    /** A control in the dialog, outside the scrolling page. */
    private fun press(tag: String) = composeRule.onNodeWithTag(tag, useUnmergedTree = true).performClick()

    private fun waitAsked(line: String) = composeRule.waitUntil(5_000) { server.asked.any { it.startsWith(line) } }

    private val settings = """{"enabled":true,"autonomy":"off","planAt":"21:00","cardAt":"21:30","answerBy":"23:00","startAt":"23:30","wakeAt":"07:30",
        "maxItems":3,"maxChildren":2,"providers":["claude"],"weeklyCap":40,"morningReserve":15,"fiveHourStop":80,
        "dangerous":{"off":[],"extraCommands":[],"extraPaths":[],"managerCommands":[{"value":"make release","reason":"ships builds"}],"managerPaths":[]},
        "levelSet":{"by":"user","at":1765900000000,"via":"telegram"}}"""

    private fun show(mobile: Boolean, pendingCard: Boolean = false) {
        server.route(
            "GET /api/overnight/projects/web/settings",
            """{"project":"web","settings":$settings,"badge":"grey","latestWake":"08:00",
            "categories":[{"key":"push","label":"Push","on":true},{"key":"custom","label":"Your list","on":true}]""" +
                (if (pendingCard) ""","pendingCard":"c1"""" else "") + "}",
        )
        server.route(
            "PUT /api/overnight/projects/web/settings",
            """{"project":"web","settings":$settings,"categories":[],"latestWake":"08:00","pending":{"cardId":"c2"}}""",
        )
        server.route(
            "GET /api/overnight/nights",
            """[{"id":"n1","project":"web","night":"2026-12-15","state":"running","autonomy":"off","endReason":null,
              "items":[{"id":"i1","title":"Fix login","state":"running","branch":"night/fix-login"}],
              "waiting":[{"id":7,"at":1,"kind":"refused","detail":{"call":"git push origin main","branch":"night/fix-login"}}],
              "outbound":[{"id":8,"at":2,"kind":"outbound","detail":{"call":"curl https://hooks.slack.com"}}]}]""",
        )
        server.route("POST /api/overnight/", """{"stopped":true}""")
        val (model, _) = server.model()
        model.projects = listOf(ProjectInfo("web", "/repo/web"))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { OvernightSettingsSection(model) }
            }
        }
        composeRule.waitUntil(5_000) { count("overnight-level-off-chosen") == 1 && count("overnight-nights") == 1 }
    }

    private fun levels(mobile: Boolean) {
        show(mobile)
        assertTrue(has("set by you (on Telegram) on"))
        assertEquals(0, count("overnight-pending"))
        // Manager decides is a plain pick; No limits waits for the project's name.
        click("overnight-level-manager_decides")
        assertEquals(1, count("overnight-level-manager_decides-chosen"))
        click("overnight-level-no_limits")
        composeRule.waitUntil(5_000) { count("overnight-confirm") == 1 }
        assertTrue(has("Turn on No limits for web?"))
        press("overnight-confirm-ok")
        assertEquals("the confirm is dead until the name matches", 1, count("overnight-confirm"))
        composeRule.onNodeWithTag("overnight-confirm-name", useUnmergedTree = true).performTextReplacement("web")
        press("overnight-confirm-ok")
        composeRule.waitUntil(5_000) { count("overnight-confirm") == 0 }
        assertEquals(1, count("overnight-level-no_limits-chosen"))
        // The manager's own entry can be removed; Save sends the name typed and the card is waited for.
        click("overnight-remove-make release")
        click("overnight-save")
        waitAsked("PUT /api/overnight/projects/web/settings")
        val body = WireJson.parse(server.bodyOf("PUT /api/overnight/projects/web/settings")!!)
        assertEquals("no_limits", body["autonomy"].string)
        assertEquals("web", body["confirm"].string)
        assertEquals("[]", body["dangerous"]["managerCommands"].toString())
        assertEquals("""["claude"]""", body["providers"].toString())
    }

    @Test fun `tablet - levels, No limits' typed confirm and Save`() = levels(mobile = false)

    @Config(qualifiers = PHONE)
    @Test fun `phone - levels, No limits' typed confirm and Save`() = levels(mobile = true)

    private fun dangerousAndNights(mobile: Boolean) {
        show(mobile, pendingCard = true)
        assertEquals(1, count("overnight-pending"))
        assertTrue(has("git push, gh pr merge, and anything that sends commits to a remote"))
        // Switching a category off asks for the name too.
        click("overnight-category-switch-push")
        composeRule.waitUntil(5_000) { count("overnight-confirm") == 1 }
        assertTrue(has("Let night chats do \"Push\"?"))
        press("overnight-confirm-cancel")
        composeRule.waitUntil(5_000) { count("overnight-confirm") == 0 }
        // The user's own list cannot be switched off.
        click("overnight-category-switch-custom")
        composeRule.waitForIdle()
        assertEquals(0, count("overnight-confirm"))
        assertTrue(has("Recent nights"))
        assertTrue(has("Fix login — running · night/fix-login"))
        assertTrue(has("git push origin main"))
        assertTrue(has("Done outside the worktrees"))
        assertTrue(has("curl https://hooks.slack.com"))
        click("overnight-stop")
        waitAsked("POST /api/overnight/nights/n1/stop")
        click("overnight-dismiss")
        waitAsked("POST /api/overnight/waiting/7/dismiss")
    }

    @Test fun `tablet - the pending card, the dangerous list and the nights`() = dangerousAndNights(mobile = false)

    @Config(qualifiers = PHONE)
    @Test fun `phone - the pending card, the dangerous list and the nights`() = dangerousAndNights(mobile = true)

    private fun cards(mobile: Boolean) {
        for ((k, v) in ScriptedAssistantServer.base()) server.route(k, v)
        val (model, _) = server.model()
        val report = AssistantCard.from(WireJson.parse(ScriptedAssistantServer.card("o1", "done", status = "info", payload = """{"overnight":{"nightId":"n1","outcome":"partly"}}""")))!!
        val evening = AssistantCard.from(
            WireJson.parse(
                """{"id":"e1","kind":"needs_decision","projectName":"web","sessionId":null,"title":"Tonight's plan","body":"2 items",
                "payload":{"overnight":{"nightId":"n2"},"options":[{"id":"go","label":"Run tonight"},{"id":"skip","label":"Skip tonight"}]},
                "status":"open","okOffered":true,"createdAt":1000,"updatedAt":1000}""",
            ),
        )!!
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    AssistantCardView(model, report)
                    AssistantCardView(model, evening)
                }
            }
        }
        composeRule.waitForIdle()
        assertTrue(has("Partly done"))
        assertTrue(has("Written by PPM Overnight."))
        assertTrue("PPM's own question can be answered", !has("This project has no manager chat"))
        assertTrue(has("Run tonight"))
        assertTrue("it takes no words", composeRule.onAllNodes(hasText("Reply"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun `tablet - the Overnight report and evening cards`() = cards(mobile = false)

    @Config(qualifiers = PHONE)
    @Test fun `phone - the Overnight report and evening cards`() = cards(mobile = true)

    /** Project [name]'s settings, told apart by its own list of extra commands. */
    private fun settingsOf(command: String) = settings.replace("\"extraCommands\":[]", "\"extraCommands\":[\"$command\"]")

    /**
     * Two projects; web's save is held by the server until [release] opens, then answers with
     * web's saved settings (its command `web-saved`).
     */
    private val picked = androidx.compose.runtime.mutableStateOf("web")

    private fun showTwo(mobile: Boolean, release: CountDownLatch): dev.ohmyoops.ppm.app.AppModel {
        for (p in listOf("web", "api")) {
            server.route("GET /api/overnight/projects/$p/settings", """{"project":"$p","settings":${settingsOf("$p-cmd")},"badge":"grey","latestWake":"08:00","categories":[]}""")
        }
        server.route("PUT /api/overnight/projects/web/settings") { _ ->
            release.await(10, TimeUnit.SECONDS)
            """{"project":"web","settings":${settingsOf("web-saved")},"categories":[],"latestWake":"08:00"}"""
        }
        server.route("GET /api/overnight/nights", "[]")
        val (model, _) = server.model()
        model.projects = listOf(ProjectInfo("web", "/repo/web"), ProjectInfo("api", "/repo/api"))
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { OvernightSettingsSection(model, picked) }
            }
        }
        composeRule.waitUntil(5_000) { has("web-cmd") }
        return model
    }

    private fun lateSaveAfterSwitch(mobile: Boolean) {
        val release = CountDownLatch(1)
        val model = showTwo(mobile, release)
        composeRule.onNodeWithTag("overnight-commands", useUnmergedTree = true).performScrollTo().performTextReplacement("web-edit")
        click("overnight-save")
        waitAsked("PUT /api/overnight/projects/web/settings")
        // Switch to api while web's save is still out, and start editing api's list.
        composeRule.runOnIdle { picked.value = "api" }
        composeRule.waitUntil(5_000) { has("api-cmd") && has("Overnight for api") }
        composeRule.onNodeWithTag("overnight-commands", useUnmergedTree = true).performScrollTo().performTextReplacement("api-edit")
        // Now web's answer lands.
        release.countDown()
        composeRule.waitUntil(5_000) { model.toasts.any { it.message.title.startsWith("Overnight settings saved for web") } }
        composeRule.waitForIdle()
        assertTrue("api's form is untouched by web's answer", has("api-edit") && has("Overnight for api"))
        assertTrue(!has("web-saved") && !has("web-edit"))
        assertEquals("api's Save stays usable", 0, server.asked.count { it.startsWith("PUT /api/overnight/projects/api") })
        // api's own save goes to api.
        server.route("PUT /api/overnight/projects/api/settings", """{"project":"api","settings":${settingsOf("api-edit")},"categories":[],"latestWake":"08:00"}""")
        click("overnight-save")
        waitAsked("PUT /api/overnight/projects/api/settings")
        val body = WireJson.parse(server.bodyOf("PUT /api/overnight/projects/api/settings")!!)
        assertEquals("""["api-edit"]""", body["dangerous"]["extraCommands"].toString())
    }

    @Test fun `tablet - web's late save answer leaves api's form alone`() = lateSaveAfterSwitch(mobile = false)

    @Config(qualifiers = PHONE)
    @Test fun `phone - web's late save answer leaves api's form alone`() = lateSaveAfterSwitch(mobile = true)

    @Test fun `an edit typed while the save is out stays`() {
        val release = CountDownLatch(1)
        val model = showTwo(mobile = false, release)
        composeRule.onNodeWithTag("overnight-commands", useUnmergedTree = true).performScrollTo().performTextReplacement("first")
        click("overnight-save")
        waitAsked("PUT /api/overnight/projects/web/settings")
        composeRule.onNodeWithTag("overnight-commands", useUnmergedTree = true).performScrollTo().performTextReplacement("second")
        release.countDown()
        composeRule.waitUntil(5_000) { model.toasts.any { it.message.title.startsWith("Overnight settings saved for web") } }
        composeRule.waitForIdle()
        assertTrue("the newer edit is kept", has("second"))
        assertTrue(!has("web-saved"))
    }
}
