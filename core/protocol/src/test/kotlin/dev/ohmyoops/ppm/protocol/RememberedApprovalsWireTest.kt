package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Remembered approvals on the wire (`remembered-approvals.ts`, `auto_approved` in `types/chat.ts`):
 * what a card offers to remember, the line a rule leaves, the answer that asks to remember, and
 * Settings → Approvals' list.
 */
class RememberedApprovalsWireTest {
    @Test
    fun `a card reads what it would remember, and whether it suggests it`() {
        val request = ApprovalRequest.from(WireJson.parse("""{"requestId":"r","tool":"Bash","input":{},"remember":{"label":"Run `git status`","suggest":true}}"""))
        assertEquals(ApprovalRemember("Run `git status`", suggest = true), request?.remember)
        val quiet = ApprovalRequest.from(WireJson.parse("""{"requestId":"r","tool":"Bash","input":{},"remember":{"label":"Edit src/"}}"""))
        assertEquals(ApprovalRemember("Edit src/", suggest = false), quiet?.remember)
    }

    @Test
    fun `no offer, an empty label or a wrong shape offers nothing`() {
        assertNull(ApprovalRequest.from(WireJson.parse("""{"requestId":"r","tool":"Bash","input":{}}"""))?.remember)
        assertNull(ApprovalRequest.from(WireJson.parse("""{"requestId":"r","tool":"Bash","input":{},"remember":{"label":""}}"""))?.remember)
        assertNull(ApprovalRequest.from(WireJson.parse("""{"requestId":"r","tool":"Bash","input":{},"remember":"yes"}"""))?.remember)
    }

    @Test
    fun `auto_approved is the line a rule leaves`() {
        val event = ChatEvent.from(WireJson.parse("""{"type":"auto_approved","requestId":"q","tool":"Bash","ruleId":"r1","label":"Run `git status`"}"""))
        assertEquals(ChatEvent.AutoApproved("q", "Bash", "r1", "Run `git status`"), event)
        // One with nothing to say is nothing the chat shows.
        assertEquals(ChatEvent.Other("auto_approved"), ChatEvent.from(WireJson.parse("""{"type":"auto_approved","requestId":"q"}""")))
    }

    @Test
    fun `an answer asks to remember only when it allows`() {
        val allow = ChatClientMessage.ApprovalResponse("r", approved = true, data = null, remember = true).json
        assertEquals(JsonPrimitive(true), allow["remember"])
        assertFalse("data" in allow.jsonObject)
        val deny = ChatClientMessage.ApprovalResponse("r", approved = false, data = null, remember = true).json
        assertFalse("remember" in deny.jsonObject)
        assertFalse("remember" in ChatClientMessage.ApprovalResponse("r", true, null).json.jsonObject)
    }

    @Test
    fun `Settings - Approvals reads its rules field by field`() {
        val state = RememberedApprovalsState.from(
            WireJson.parse(
                """{"enabled":true,"rules":[{"id":"a","projectName":"web","kind":"bash","pattern":"git status","label":"Run `git status`",""" +
                    """"createdAt":5,"createdVia":"chat","lastUsedAt":null,"useCount":0,"future":1},{"noId":true}]}""",
            ),
        )
        assertEquals(true, state.enabled)
        assertEquals(listOf(RememberedApprovalRule("a", "web", "bash", "Run `git status`", 5, "chat", null, 0)), state.rules)
        assertEquals(RememberedApprovalsState(false, emptyList()), RememberedApprovalsState.from(null))
    }
}
