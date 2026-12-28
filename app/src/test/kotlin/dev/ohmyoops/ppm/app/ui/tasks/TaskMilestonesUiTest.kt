package dev.ohmyoops.ppm.app.ui.tasks

import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.app.ui.LocalReducedMotion
import dev.ohmyoops.ppm.design.PpmThemeProvider
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.MockWebServer
import org.robolectric.annotation.Config
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xxhdpi")
class TaskMilestonesUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private val tasks = TaskServer()

    @After
    fun stop() {
        server.close()
    }

    private fun model(): AppModel {
        server.dispatcher = tasks
        server.start()
        return AppModel(ApplicationProvider.getApplicationContext<Application>()).apply {
            api = ApiClient(server.url("/"), "secret")
            selectedProject = "ppm"
        }
    }

    private fun show(mobile: Boolean) {
        val model = model()
        val tab = WorkspaceTab(
            id = "task:$TASK_A",
            type = "task",
            title = "Task",
            metadata = buildJsonObject {
                put("taskId", TASK_A)
                put("projectName", "ppm")
            },
        )
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalReducedMotion provides true) { Column { TaskTabBody(model, tab) } }
            }
        }
        waitForTag("task-due-time")
    }

    private fun milestones(json: String) {
        tasks.tasks[TASK_A] = tasks.tasks.getValue(TASK_A).replace("\"dueDate\":null", "\"dueDate\":null,\"milestones\":$json")
    }

    private val draft =
        """{"id":"m1","label":"Draft to Jim","at":"2030-12-20T09:30","timezone":"Europe/London","atMs":1924594200000,"scheduleId":7}"""

    private fun count(tag: String) = composeRule.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun shown(text: String) = composeRule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size

    private fun waitForTag(tag: String) = composeRule.waitUntil(5_000L) { count(tag) > 0 }

    private fun waitForText(text: String) = composeRule.waitUntil(5_000L) { shown(text) > 0 }

    private fun waitForRequest(line: String): String {
        composeRule.waitUntil(5_000L) { tasks.request(line) != null }
        return tasks.request(line)!!
    }

    private fun click(tag: String) {
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).performScrollTo().performClick()
        composeRule.waitForIdle()
    }

    private fun confirmLatestDialog(set: (android.app.Dialog) -> Unit) {
        composeRule.runOnUiThread {
            val dialog = checkNotNull(ShadowDialog.getLatestDialog()) as android.app.AlertDialog
            set(dialog)
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick()
            ShadowLooper.idleMainLooper()
        }
        composeRule.waitForIdle()
    }

    private fun fillForm(name: String) {
        click("task-milestone-add")
        composeRule.onNode(hasSetTextAction() and (hasTestTag("task-milestone-label") or hasAnyAncestor(hasTestTag("task-milestone-label"))), useUnmergedTree = true)
            .performTextInput(name)
        click("task-milestone-time")
        confirmLatestDialog { (it as android.app.DatePickerDialog).updateDate(2030, 11, 24) }
        confirmLatestDialog { (it as android.app.TimePickerDialog).updateTime(10, 0) }
    }

    @Test
    fun `a server without milestones shows neither the card nor a warning`() {
        show(mobile = false)
        assertEquals(0, count("task-card-milestones"))
        assertEquals(0, count("task-wake-warnings"))
    }

    @Test
    fun `adding sends the whole list, then closes the form`() {
        milestones("[$draft]")
        show(mobile = false)
        waitForText("Draft to Jim")
        fillForm("Send it")
        click("task-milestone-submit")
        val body = WireJson.parse(waitForRequest("PATCH /api/tasks/$TASK_A")).toString()
        val sent = Regex("\"label\":\"([^\"]+)\"").findAll(body).map { it.groupValues[1] }.toList()
        assertEquals(listOf("Draft to Jim", "Send it"), sent)
        composeRule.waitUntil(5_000L) { count("task-milestone-label") == 0 }
    }

    @Test
    fun `a refused change keeps the form and what was typed`() {
        milestones("[]")
        tasks.refusePatch = true
        show(mobile = true)
        fillForm("Send it")
        click("task-milestone-submit")
        waitForRequest("PATCH /api/tasks/$TASK_A")
        composeRule.waitForIdle()
        assertEquals(1, shown("Send it"))
        assertEquals(1, count("task-milestone-submit"))
    }

    @Test
    fun `removing sends what is left`() {
        milestones("[$draft]")
        show(mobile = false)
        waitForText("Draft to Jim")
        composeRule.onNodeWithContentDescription("Remove Draft to Jim", useUnmergedTree = true).performScrollTo().performClick()
        val body = WireJson.parse(waitForRequest("PATCH /api/tasks/$TASK_A")).toString()
        assertEquals("""{"milestones":[],"revision":1}""", body)
    }

    @Test
    fun `a milestone's own schedule is not listed again as a reminder`() {
        milestones("[$draft]")
        tasks.schedules = """[{"id":7,"name":"a","target_title":"Milestone chat"},{"id":8,"name":"b","target_title":"Own chat"}]"""
        show(mobile = false)
        waitForTag("task-reminders")
        assertEquals(1, shown("to Own chat"))
        assertEquals(0, shown("to Milestone chat"))
    }

    @Test
    fun `one wake warning has the singular title`() {
        tasks.wakeWarnings = """[{"label":"Due","atMs":1,"message":"No chat is working on <b>this</b>."}]"""
        show(mobile = true)
        waitForTag("task-wake-warnings")
        assertEquals(1, shown("Nothing will wake a chat for this time"))
        assertEquals(1, shown("No chat is working on <b>this</b>."))
    }

    @Test
    fun `two wake warnings have the plural title`() {
        tasks.wakeWarnings = """[{"label":"Due","atMs":1,"message":"First."},{"label":"Draft","atMs":2,"message":"Second."}]"""
        show(mobile = false)
        waitForTag("task-wake-warnings")
        assertEquals(1, shown("Nothing will wake a chat for these times"))
        assertEquals(1, shown("First."))
        assertEquals(1, shown("Second."))
    }
}
