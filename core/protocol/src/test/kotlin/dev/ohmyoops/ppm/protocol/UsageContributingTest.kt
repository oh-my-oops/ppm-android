package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UsageContributingTest {
    @Test
    fun `parses GET api usage contributing payload into UsageContributing`() {
        val json = WireJson.parse(
            """
            {
              "range": "week",
              "turns": 18,
              "unknownAccountTurns": 2,
              "contextThresholdTokens": 150000,
              "causes": [
                {"key": "context", "share": 0.42},
                {"key": "idle", "share": 0.15},
                {"key": "", "share": 0.5}
              ],
              "mcp": [
                {"server": "slack-relia-mcp", "share": 0.21},
                {"server": "ppm-tabs", "share": 0.08}
              ]
            }
            """.trimIndent(),
        )
        val parsed = UsageContributing.from(json)!!
        assertEquals(ContributingRange.WEEK, parsed.range)
        assertEquals(18, parsed.turns)
        assertEquals(2, parsed.unknownAccountTurns)
        assertEquals(150_000L, parsed.contextThresholdTokens)
        assertEquals(
            listOf(ContributingCause("context", 0.42), ContributingCause("idle", 0.15)),
            parsed.causes,
        )
        assertEquals(
            listOf(ContributingMcp("slack-relia-mcp", 0.21), ContributingMcp("ppm-tabs", 0.08)),
            parsed.mcp,
        )
    }

    @Test
    fun `returns null for non-object and falls back to defaults for omitted fields`() {
        assertNull(UsageContributing.from(null))
        assertNull(UsageContributing.from(WireJson.parse("[]")))
        val minimal = UsageContributing.from(WireJson.parse("{}"))!!
        assertEquals(ContributingRange.DAY, minimal.range)
        assertEquals(0, minimal.turns)
        assertEquals(0, minimal.unknownAccountTurns)
        assertEquals(150_000L, minimal.contextThresholdTokens)
        assertEquals(emptyList<ContributingCause>(), minimal.causes)
        assertEquals(emptyList<ContributingMcp>(), minimal.mcp)
    }

    @Test
    fun `AccountInfo parses profile email and organization plan metadata`() {
        val json = WireJson.parse(
            """
            {
              "id": "acc-1",
              "label": "Work",
              "email": null,
              "status": "active",
              "hasRefreshToken": true,
              "profileData": {
                "account": {
                  "email": "dev@nxsys.io",
                  "has_claude_max": false,
                  "has_claude_pro": false
                },
                "organization": {
                  "organization_type": "claude_team",
                  "name": "Nxsys"
                }
              }
            }
            """.trimIndent(),
        )
        val info = AccountInfo.from(json)!!
        assertEquals("dev@nxsys.io", info.profileEmail)
        assertEquals("claude_team", info.organizationType)
        assertEquals("Nxsys", info.organizationName)
    }
}
