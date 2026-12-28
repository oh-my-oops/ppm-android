package dev.ohmyoops.ppm.state.settings

import dev.ohmyoops.ppm.protocol.AiSettingsPatch
import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings → Tools: the switches the web added (`ppm-tools.ts`) and `session-collab-settings.ts`. */
class ToolSwitchesTest {
    private fun group(title: String) = PPM_TOOL_GROUPS.first { it.title == title }.tools.map { it.id }

    @Test
    fun `the groups list every tool the web shows, in its order`() {
        assertEquals(listOf("open_file", "open_preview", "open_url", "open_branch_review", "list_tabs", "close_tabs"), group("Tabs"))
        assertEquals(listOf("create_session", "send_to_session", "session_status", "design_screenshot"), group("Session collaboration"))
        assertEquals(
            listOf(
                "ppm_task_list", "ppm_task_get", "ppm_task_project", "ppm_task_create", "ppm_task_update", "ppm_task_close",
                "ppm_task_reorder", "ppm_task_undo", "ppm_task_project_update", "ppm_task_notify_manager",
            ),
            group("Tasks"),
        )
        assertEquals(VAULT_TOOLS, group("Vault"))
        // Card withdrawal: on from the start, with no feature question (web 40bddac8d).
        assertEquals(listOf("report_withdraw"), group("Cards"))
        assertTrue(isPpmToolEnabled(emptyMap(), "report_withdraw"))
        assertEquals(listOf("session_set_mode"), group("Chat modes"))
        // Introduced by `chat-mode-tool-2026-11`: off until the install answers.
        assertFalse(isPpmToolEnabled(emptyMap(), "session_set_mode"))
        assertTrue(isPpmToolEnabled(mapOf("session_set_mode" to true), "session_set_mode"))
        // Waiting for memory: on from the start too, in a group of its own (web 68778abce).
        assertEquals(listOf("memory_wait"), group("Waiting for memory"))
        assertTrue(isPpmToolEnabled(emptyMap(), "memory_wait"))
        // ppm-rs's own groups (ppm/171): opening for the user, the logs search and the next-step box.
        assertEquals(listOf("open_for_user"), group("Opening for you"))
        assertEquals(listOf("ppm_logs_search"), group("Logs"))
        assertEquals(listOf("next_step"), group("Next step"))
        assertEquals(
            listOf("Tabs", "Terminal", "Session history", "Database", "Session collaboration", "Schedules", "Tasks", "Vault", "Cards", "Chat modes", "Opening for you", "Waiting for memory", "Spec mode", "Journal", "Memory", "Logs", "Next step"),
            PPM_TOOL_GROUPS.map { it.title },
        )
    }

    @Test
    fun `the vault's tools are off until turned on, and design screenshots follow the session tools' answer`() {
        assertFalse(isPpmToolEnabled(emptyMap(), "vault_read"))
        assertTrue(isPpmToolEnabled(mapOf("vault_read" to true), "vault_read"))
        assertTrue(isPpmToolEnabled(emptyMap(), "ppm_task_list"))
        assertFalse(isPpmToolEnabled(emptyMap(), "design_screenshot"))
        assertTrue(isPpmToolEnabled(mapOf("create_session" to true), "design_screenshot"))
        // Flipping one introduced tool keeps its siblings where they show.
        assertEquals(false, patchPpmToolSwitches(emptyMap(), "create_session", true)["design_screenshot"])
    }

    @Test
    fun `the manager switch and the count window resolve and clamp as the server does`() {
        assertEquals(true, SessionCollabSettings().askBeforeManagerCreate)
        assertEquals(60, SessionCollabSettings().pairLimitWindowMinutes)
        val off = SessionCollabSettings.resolve(WireJson.parse("""{"askBeforeManagerCreate":false,"pairLimitWindowMinutes":2}"""))
        assertEquals(false, off.askBeforeManagerCreate)
        assertEquals(5, off.number("pairLimitWindowMinutes"))
        assertEquals(1440, commitSessionCollabNumber("pairLimitWindowMinutes", "9999", 60))
        assertEquals(60, commitSessionCollabNumber("pairLimitWindowMinutes", "", 60))
    }

    @Test
    fun `a project or pair limit is empty, a number in 0 to 200, or left as it was`() {
        assertEquals(LimitOverrideDraft.Save(null), parseLimitOverrideDraft("  "))
        assertEquals(LimitOverrideDraft.Save(0), parseLimitOverrideDraft("-3"))
        assertEquals(LimitOverrideDraft.Save(200), parseLimitOverrideDraft("201"))
        assertEquals(LimitOverrideDraft.Save(3), parseLimitOverrideDraft("2.5"))
        assertEquals(LimitOverrideDraft.Revert, parseLimitOverrideDraft("1.2.3"))
    }

    @Test
    fun `session collaboration settings resolve to defaults and clamp`() {
        assertEquals(SessionCollabSettings(), SessionCollabSettings.resolve(null))
        val stored = WireJson.parse("""{"askBeforeCreate":false,"maxDepth":9,"maxAutoMessagesPerPair":"x","maxRunningSpawned":2.5,"waitTimeoutMinutes":0}""")
        assertEquals(SessionCollabSettings(askBeforeCreate = false, maxDepth = 5, maxAutoMessagesPerPair = 20, maxRunningSpawned = 3, waitTimeoutMinutes = 1), SessionCollabSettings.resolve(stored))
        assertEquals(200, commitSessionCollabNumber("maxAutoMessagesPerPair", "500", 20))
        assertEquals(7, commitSessionCollabNumber("maxRunningSpawned", "abc", 7))
        assertEquals(7, commitSessionCollabNumber("maxRunningSpawned", " ", 7))
        assertEquals("""{"session_collab":{"maxDepth":4}}""", AiSettingsPatch.sessionCollab("maxDepth", JsonPrimitive(4)).toString())
    }
}
