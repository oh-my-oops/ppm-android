package dev.ohmyoops.ppm.client

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Daily guard switch and reading of ppm/232 (contract P2.7): the same PATCH body for Claude,
 * Codex and Antigravity, and `dailyGuard` in each provider's usage answer.
 */
class AccountDailyGuardApiTest {
    private fun <T> withServer(vararg responses: MockResponse, block: suspend (MockWebServer, ApiClient) -> T): T = runBlocking {
        val server = MockWebServer()
        responses.forEach(server::enqueue)
        server.start()
        try {
            block(server, ApiClient(server.url("/"), "t"))
        } finally {
            server.close()
        }
    }

    @Test
    fun `the switch is one PATCH of dailyGuardEnabled on each provider's route`() = withServer(
        MockResponse.Builder().body("""{"ok":true,"data":{"id":"c/1","dailyGuardEnabled":true}}""").build(),
        MockResponse.Builder().body("""{"ok":true,"data":{"id":"x/1","dailyGuardEnabled":false}}""").build(),
        MockResponse.Builder().body(
            """{"ok":true,"data":{"id":"a/1","label":"Ann","email":null,"planType":null,"home":"/h","status":"active","addedAt":"now","dailyGuardEnabled":true}}""",
        ).build(),
    ) { server, api ->
        api.setAccountDailyGuard("c/1", true)
        val claude = server.takeRequest()
        assertEquals("PATCH /api/accounts/c%2F1", "${claude.method} ${claude.target}")
        assertEquals("""{"dailyGuardEnabled":true}""", claude.body?.utf8())

        api.setCodexDailyGuard("x/1", false)
        val codex = server.takeRequest()
        assertEquals("PATCH /api/codex-accounts/x%2F1", "${codex.method} ${codex.target}")
        assertEquals("""{"dailyGuardEnabled":false}""", codex.body?.utf8())

        assertEquals("a/1", api.setAntigravityDailyGuard("a/1", true)?.id)
        val agy = server.takeRequest()
        assertEquals("PATCH /api/antigravity-accounts/a%2F1", "${agy.method} ${agy.target}")
        assertEquals("""{"dailyGuardEnabled":true}""", agy.body?.utf8())
    }

    @Test
    fun `each usage answer carries dailyGuard only for an account with a weekly window`() = withServer(
        // claude_accounts.rs test: usages[..].usage.dailyGuard, absent for the account with no weekly window.
        MockResponse.Builder().body(
            """{"ok":true,"data":[{"accountId":"paced","accountStatus":"active","isOAuth":true,"usage":{"dailyGuard":{"enabled":true,"day":2,"cap":0.4,"used":0.1,"blocked":false,"message":"m"}}},
                {"accountId":"plain","accountStatus":"active","isOAuth":true,"usage":{}}]}""",
        ).build(),
        // accounts.rs codex test: usage[id].dailyGuard, none for the plan without a weekly window.
        MockResponse.Builder().body(
            """{"ok":true,"data":{"c0":{"dailyGuard":{"enabled":true,"day":1,"cap":0.2,"used":0.9,"blocked":true,"message":"m"}},"c1":{}}}""",
        ).build(),
    ) { _, api ->
        val claude = api.accountUsages().associateBy { it.accountId }
        assertEquals(2, claude.getValue("paced").usage.dailyGuard!!.day)
        assertNull(claude.getValue("plain").usage.dailyGuard)

        val codex = api.codexUsages()
        assertTrue(codex.getValue("c0").dailyGuard!!.held)
        assertNull(codex.getValue("c1").dailyGuard)
    }
}
