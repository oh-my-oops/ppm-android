package dev.ohmyoops.ppm.state.settings

import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsAiStateTest {

    @Test
    fun `isPpmToolEnabled defaults to true and respects explicit false`() {
        val map = mapOf("open_file" to true, "db_execute" to false)
        assertTrue(isPpmToolEnabled(map, "open_file"))
        assertFalse(isPpmToolEnabled(map, "db_execute"))
        assertTrue(isPpmToolEnabled(map, "read_terminal"))
    }

    @Test
    fun `the tool groups are the web's Settings - Tools groups, in its order`() {
        assertEquals(
            listOf("Tabs", "Terminal", "Session history", "Database", "Session collaboration", "Schedules", "Tasks", "Vault", "Cards", "Chat modes", "Opening for you", "Waiting for memory", "Spec mode", "Journal", "Memory", "Logs", "Next step"),
            PPM_TOOL_GROUPS.map { it.title },
        )
        assertEquals(
            listOf(
                "open_file", "open_preview", "open_url", "open_branch_review", "list_tabs", "close_tabs", "read_terminal", "run_in_terminal",
                "search_sessions", "list_session_turns", "read_session_turns", "db_query", "open_query", "db_execute",
                "create_session", "send_to_session", "session_status", "design_screenshot",
                "session_schedule_create", "session_schedule_list", "session_schedule_delete",
                "session_schedule_set_enabled", "session_schedule_propose_script", "session_schedule_claim",
                "ppm_task_list", "ppm_task_get", "ppm_task_project", "ppm_task_create", "ppm_task_update", "ppm_task_close",
                "ppm_task_reorder", "ppm_task_undo", "ppm_task_project_update", "ppm_task_notify_manager",
                "vault_list", "vault_read", "vault_propose", "report_withdraw", "session_set_mode", "open_for_user", "memory_wait",
                "spec_status", "spec_create", "spec_submit", "spec_open_design", "task_start", "task_done", "task_red", "task_green", "suite_check", "spec_run_sessions",
                "journal_append", "journal_read", "journal_write_section", "work_stats",
                "memory_search", "memory_read", "memory_write", "memory_forget",
                "ppm_logs_search", "next_step",
            ),
            PPM_TOOL_GROUPS.flatMap { group -> group.tools.map { it.id } },
        )
    }

    @Test
    fun `an introduced feature's tools are off until decided, then follow the switches set`() {
        // Nothing set: the session tools wait for the tour's answer; spec and database tools are on.
        assertFalse(isPpmToolEnabled(emptyMap(), "search_sessions"))
        assertFalse(isPpmToolEnabled(emptyMap(), "create_session"))
        assertTrue(isPpmToolEnabled(emptyMap(), "spec_submit"))
        assertTrue(isPpmToolEnabled(emptyMap(), "db_query"))
        // A setting saved before the feature: the missing ones follow the set ones, on if any is on.
        assertTrue(isPpmToolEnabled(mapOf("send_to_session" to true, "create_session" to false), "read_session_turns"))
        assertFalse(isPpmToolEnabled(mapOf("send_to_session" to false), "read_session_turns"))
        assertFalse(isPpmToolEnabled(mapOf("send_to_session" to true, "create_session" to false), "create_session"))
        // Memory is introduced the same way, as a feature of its own: its switches never follow the session tools'.
        assertFalse(isPpmToolEnabled(mapOf("search_sessions" to true), "memory_search"))
        assertTrue(isPpmToolEnabled(mapOf("memory_write" to true), "memory_read"))
        // So are a chat's scheduled prompts: turning the session tools on does not turn them on.
        assertFalse(isPpmToolEnabled(emptyMap(), "session_schedule_create"))
        assertFalse(isPpmToolEnabled(mapOf("create_session" to true), "session_schedule_create"))
        assertTrue(isPpmToolEnabled(mapOf("session_schedule_list" to true), "session_schedule_delete"))
        assertTrue(isPpmToolEnabled(mapOf("session_schedule_list" to true), "session_schedule_set_enabled"))
        // Claiming came in with the other schedule tools' question.
        assertTrue(isPpmToolEnabled(mapOf("session_schedule_list" to true), "session_schedule_claim"))
        assertFalse(isPpmToolEnabled(emptyMap(), "session_schedule_claim"))
        // Script proposals ask a question of their own: turning scheduled prompts on never turns them on.
        assertFalse(isPpmToolEnabled(emptyMap(), "session_schedule_propose_script"))
        assertFalse(isPpmToolEnabled(mapOf("session_schedule_create" to true, "session_schedule_list" to true), "session_schedule_propose_script"))
        assertTrue(isPpmToolEnabled(mapOf("session_schedule_propose_script" to true), "session_schedule_propose_script"))
        assertEquals(
            mapOf("memory_search" to false, "memory_read" to true, "memory_write" to false, "memory_forget" to false),
            patchPpmToolSwitches(emptyMap(), "memory_read", true),
        )
    }

    @Test
    fun `flipping one tool of a feature writes its siblings as they showed`() {
        val next = patchPpmToolSwitches(mapOf("db_query" to false), "create_session", true)
        assertEquals(
            mapOf(
                "db_query" to false, "create_session" to true, "send_to_session" to false, "session_status" to false,
                "search_sessions" to false, "list_session_turns" to false, "read_session_turns" to false, "design_screenshot" to false,
            ),
            next,
        )
        assertEquals(mapOf("spec_create" to false), patchPpmToolSwitches(emptyMap(), "spec_create", false))
    }

    @Test
    fun `looksLikeAnthropicOAuthCode and looksLikeCodexLoopbackUrl detect clipboard formats`() {
        assertTrue(looksLikeAnthropicOAuthCode("abcDEF1234567890_xyz#state987654321"))
        assertTrue(looksLikeAnthropicOAuthCode("abcDEF1234567890_xyz"))
        assertFalse(looksLikeAnthropicOAuthCode("https://claude.ai/oauth"))
        assertFalse(looksLikeAnthropicOAuthCode("short"))

        assertTrue(looksLikeCodexLoopbackUrl("http://localhost:1455/auth/callback?code=abc123&state=xyz"))
        assertTrue(looksLikeCodexLoopbackUrl("http://127.0.0.1:1455/callback?code=abc123"))
        assertFalse(looksLikeCodexLoopbackUrl("https://chatgpt.com/auth"))
    }

    @Test
    fun `validateMcpName and validateMcpConfig match server validation rules`() {
        assertNull(validateMcpName("playwright-mcp_1"))
        assertNotNull(validateMcpName(""))
        assertNotNull(validateMcpName("-invalid"))
        assertNotNull(validateMcpName("a".repeat(51)))

        assertTrue(validateMcpConfig("stdio", "npx", "").isEmpty())
        assertEquals(listOf("command is required for stdio"), validateMcpConfig("stdio", "   ", ""))
        assertTrue(validateMcpConfig("http", "", "https://mcp.example.com").isEmpty())
        assertEquals(listOf("url must be HTTP(S)"), validateMcpConfig("sse", "", "ftp://bad"))

        val built = buildMcpConfigJson(
            transport = "stdio",
            command = "npx",
            argsText = "-y @playwright/mcp@latest",
            url = "",
            kvPairs = listOf(McpKeyValuePair("API_KEY", "secret"), McpKeyValuePair("  ", "ignored")),
        )
        assertEquals("stdio", built["type"].string)
        assertEquals("npx", built["command"].string)
        assertEquals(2, built["args"].array?.size)
        assertEquals("secret", built["env"].obj?.get("API_KEY").string)
    }

    @Test
    fun `parseAiResources and filterAiResources filter by chip and search query`() {
        val raw = WireJson.parseOrNull(
            """
            {
              "groups": [
                {
                  "type": "skill",
                  "items": [
                    {
                      "type": "skill",
                      "name": "ui-ux-pro-max",
                      "description": "Design system skill",
                      "scope": "user",
                      "source": "claude",
                      "filePath": "/home/user/.claude/skills/ui-ux-pro-max/SKILL.md",
                      "readOnly": false,
                      "shadowed": false
                    }
                  ]
                },
                {
                  "type": "command",
                  "items": [
                    {
                      "type": "command",
                      "name": "review-pr",
                      "description": "Review pull request",
                      "scope": "project",
                      "source": "ppm",
                      "filePath": "/repo/.claude/commands/review-pr.md",
                      "readOnly": true,
                      "shadowed": true
                    }
                  ]
                }
              ],
              "stats": { "active": 1, "project": 1, "user": 1, "bundled": 0, "shadowed": 1 }
            }
            """.trimIndent(),
        )
        val parsed = parseAiResources(raw)
        assertEquals(2, parsed.items.size)
        assertEquals(1, parsed.stats.active)
        assertEquals(1, parsed.stats.shadowed)

        val skillsOnly = filterAiResources(parsed.items, AiResourceFilter.SKILL, "")
        assertEquals(1, skillsOnly.size)
        assertEquals("ui-ux-pro-max", skillsOnly[0].name)

        val queried = filterAiResources(parsed.items, AiResourceFilter.ALL, "pull request")
        assertEquals(1, queried.size)
        assertEquals("review-pr", queried[0].name)

        assertNull(validateAiResourceName("my-skill_1.0"))
        assertNotNull(validateAiResourceName("../escape"))
    }

    @Test
    fun `utf8ByteCount and extractDesignSkillMentions handle multibyte text and deduplicate skills`() {
        assertEquals(3, utf8ByteCount("ăa"))
        val text = "Use /ui-ux-pro-max and /frontend-design then /ui-ux-pro-max again"
        assertEquals(listOf("ui-ux-pro-max", "frontend-design"), extractDesignSkillMentions(text))
    }

    @Test
    fun `12b blocker - parseCodexLoginPollStatus parses server DeviceLoginStatus and applies to device and browser flows`() {
        val startedDevice = parseCodexDeviceLogin(
            WireJson.parseOrNull(
                """
                {
                  "id": "dev-login-1",
                  "userCode": "ABCD-1234",
                  "verificationUrl": "https://auth.openai.com/codex/device",
                  "authUrl": "https://auth.openai.com/codex/device?user_code=ABCD-1234"
                }
                """.trimIndent(),
            ),
        )
        assertNotNull(startedDevice)
        assertEquals("pending", startedDevice!!.status)

        val pendingPoll = WireJson.parseOrNull("""{ "state": "pending" }""")
        val afterPending = applyCodexDeviceLoginPoll(startedDevice, pendingPoll)
        assertEquals("pending", afterPending.status)
        assertEquals("dev-login-1", afterPending.id)

        val donePoll = WireJson.parseOrNull(
            """
            {
              "state": "done",
              "account": {
                "id": "codex-acc-1",
                "label": "user@example.com",
                "type": "chatgpt",
                "status": "active",
                "planType": "plus"
              }
            }
            """.trimIndent(),
        )
        val parsedDone = parseCodexLoginPollStatus(donePoll)
        assertNotNull(parsedDone)
        assertTrue(parsedDone!!.isDone)
        assertEquals("codex-acc-1", parsedDone.accountId)

        val afterDone = applyCodexDeviceLoginPoll(afterPending, donePoll)
        assertEquals("done", afterDone.status)

        val startedBrowser = parseCodexBrowserLogin(
            WireJson.parseOrNull(
                """
                {
                  "id": "browser-login-1",
                  "authUrl": "https://auth.openai.com/oauth/authorize?client_id=test"
                }
                """.trimIndent(),
            ),
        )
        assertNotNull(startedBrowser)
        val errorPoll = WireJson.parseOrNull("""{ "state": "error", "error": "OAuth state mismatch" }""")
        val afterBrowserErr = applyCodexBrowserLoginPoll(startedBrowser!!, errorPoll)
        assertEquals("error", afterBrowserErr.status)
        assertEquals("OAuth state mismatch", afterBrowserErr.error)
    }

    @Test
    fun `12b blocker - effectiveClaudeBackupPassword falls back to DEFAULT_PASSWORD when blank`() {
        assertEquals("ppm-hienlh", effectiveClaudeBackupPassword(""))
        assertEquals("ppm-hienlh", effectiveClaudeBackupPassword("   "))
        assertEquals("my-secret", effectiveClaudeBackupPassword("  my-secret  "))
    }

    @Test
    fun `12b blocker - parseUsageHistory parses server LimitSnapshotRow fields recorded_at five_hour_util weekly_util`() {
        val raw = WireJson.parseOrNull(
            """
            [
              {
                "id": 42,
                "account_id": "acc-1",
                "provider": "claude",
                "five_hour_util": 0.45,
                "five_hour_resets_at": "2026-11-08T09:00:00Z",
                "weekly_util": 0.72,
                "weekly_resets_at": "2026-11-12T00:00:00Z",
                "weekly_opus_util": null,
                "weekly_opus_resets_at": null,
                "weekly_sonnet_util": 0.72,
                "weekly_sonnet_resets_at": "2026-11-12T00:00:00Z",
                "recorded_at": "2026-11-08 04:15:30"
              }
            ]
            """.trimIndent(),
        )
        val points = parseUsageHistory(raw)
        assertEquals(1, points.size)
        assertEquals("2026-11-08 04:15:30", points[0].recordedAt)
        assertEquals(0.45, points[0].fiveHour, 0.0001)
        assertEquals(0.72, points[0].sevenDay, 0.0001)
        assertTrue(points[0].timestamp > 0L)
    }

    @Test
    fun `12b blocker - parseClawbotTelegram and parseTelegramConnectLink handle server connect status and link`() {
        val connectReply = WireJson.parseOrNull(
            """
            {
              "url": "https://t.me/my_ppm_bot?start=tok_1234567890abcdef",
              "expiresAt": 1762575000000
            }
            """.trimIndent(),
        )
        val link = parseTelegramConnectLink(connectReply)
        assertNotNull(link)
        assertEquals("https://t.me/my_ppm_bot?start=tok_1234567890abcdef", link!!.url)
        assertEquals(1762575000000L, link.expiresAt)

        val statusWhileWaiting = WireJson.parseOrNull(
            """
            {
              "configured": true,
              "botUsername": "my_ppm_bot",
              "sharedWithNotifications": false,
              "enabled": true,
              "running": true,
              "chats": [
                { "chatId": "1001", "name": "Alice (@alice)" }
              ],
              "connect": {
                "active": true,
                "expiresAt": 1762575000000,
                "error": null
              }
            }
            """.trimIndent(),
        )
        val parsedWaiting = parseClawbotTelegram(
            statusWhileWaiting,
            previousConnectUrl = link.url,
            previousChatIds = setOf("1001"),
        )
        assertTrue(parsedWaiting.configured)
        assertTrue(parsedWaiting.connectActive)
        assertEquals(link.url, parsedWaiting.connectUrl)
        assertEquals(1762575000000L, parsedWaiting.connectExpiresAt)

        // Once a new chat connects and active becomes false, connectUrl clears
        val statusAfterConnected = WireJson.parseOrNull(
            """
            {
              "configured": true,
              "botUsername": "my_ppm_bot",
              "sharedWithNotifications": false,
              "enabled": true,
              "running": true,
              "chats": [
                { "chatId": "1001", "name": "Alice (@alice)" },
                { "chatId": "1002", "name": "Bob (@bob)" }
              ],
              "connect": {
                "active": false,
                "expiresAt": null,
                "error": null
              }
            }
            """.trimIndent(),
        )
        val parsedAfter = parseClawbotTelegram(
            statusAfterConnected,
            previousConnectUrl = link.url,
            previousChatIds = setOf("1001"),
        )
        assertFalse(parsedAfter.connectActive)
        assertNull(parsedAfter.connectUrl)
        assertEquals(2, parsedAfter.chats.size)
    }

    @Test
    fun `12b duplicateAiResourceTargetScope maps bundled scope to project or user`() {
        assertEquals("project", duplicateAiResourceTargetScope("bundled", "/home/thawngho/Projects/ppm"))
        assertEquals("user", duplicateAiResourceTargetScope("bundled", ""))
        assertEquals("project", duplicateAiResourceTargetScope("project", ""))
        assertEquals("user", duplicateAiResourceTargetScope("user", "/home/thawngho/Projects/ppm"))
    }
}
