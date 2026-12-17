package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.ContributingCause
import dev.ohmyoops.ppm.protocol.ContributingMcp
import dev.ohmyoops.ppm.protocol.ContributingRange
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test

/** MockWebServer contract tests for read-only `GET /api/usage/contributing` (ppm/180). */
class UsageContributingApiTest {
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
    fun `fetches usage contributing for day with account id and for week without account id`() = withServer(
        MockResponse.Builder().body(
            """
            {"ok":true,"data":{
              "range":"day",
              "turns":12,
              "unknownAccountTurns":1,
              "contextThresholdTokens":150000,
              "causes":[{"key":"context","share":0.35},{"key":"idle","share":0.12}],
              "mcp":[{"server":"slack-relia-mcp","share":0.22}]
            }}
            """.trimIndent(),
        ).build(),
        MockResponse.Builder().body(
            """
            {"ok":true,"data":{
              "range":"week",
              "turns":0,
              "unknownAccountTurns":0,
              "contextThresholdTokens":150000,
              "causes":[],
              "mcp":[]
            }}
            """.trimIndent(),
        ).build(),
    ) { server, api ->
        val day = api.usageContributing(ContributingRange.DAY, "acc-1")
        val dayReq = server.takeRequest()
        assertEquals("GET /api/usage/contributing?range=day&account=acc-1", "${dayReq.method} ${dayReq.target}")
        assertEquals(ContributingRange.DAY, day.range)
        assertEquals(12, day.turns)
        assertEquals(1, day.unknownAccountTurns)
        assertEquals(listOf(ContributingCause("context", 0.35), ContributingCause("idle", 0.12)), day.causes)
        assertEquals(listOf(ContributingMcp("slack-relia-mcp", 0.22)), day.mcp)

        val week = api.usageContributing(ContributingRange.WEEK, null)
        val weekReq = server.takeRequest()
        assertEquals("GET /api/usage/contributing?range=week", "${weekReq.method} ${weekReq.target}")
        assertEquals(ContributingRange.WEEK, week.range)
        assertEquals(0, week.turns)
    }
}
