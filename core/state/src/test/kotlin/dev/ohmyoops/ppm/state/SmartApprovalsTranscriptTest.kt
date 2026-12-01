package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AiApprovedMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Smart approvals in a chat's transcript (cf3e1959f, 78b676397): the judge's "AI-approved" marks, from
 * live events and from the greeting, and a mode changed outside the tab.
 */
class SmartApprovalsTranscriptTest {
    private fun tools(chat: ChatTranscript) = chat.live?.blocks.orEmpty().filterIsInstance<ChatBlock.Tool>().map { it.tool }

    @Test
    fun `the judge's approval marks the call it names, and is kept by tool call id`() {
        val chat = ChatTranscript()
        chat.handle(frame("""{"type":"phase_changed","phase":"thinking"}"""))
        chat.handle(frame("""{"type":"tool_use","tool":"Bash","toolUseId":"tu-1","input":{"command":"bun test"},"streamSeq":1}"""))
        chat.handle(frame("""{"type":"tool_use","tool":"Bash","toolUseId":"tu-2","input":{"command":"ls"},"streamSeq":2}"""))
        chat.handle(
            frame("""{"type":"auto_approved","requestId":"q1","tool":"Bash","ruleId":"","label":"Smart","source":"judge","reason":"Runs tests","toolUseId":"tu-1","streamSeq":3}"""),
        )
        val mark = AiApprovedMark("tu-1", "Bash", "Runs tests", "q1")
        assertEquals(listOf(mark, null), tools(chat).map { it.aiApproved })
        // No notice line: the mark is the whole of it.
        assertTrue(chat.live?.blocks.orEmpty().none { it is ChatBlock.AutoApproved })
        assertEquals(mapOf("tu-1" to mark), chat.aiApproved)
    }

    @Test
    fun `without a call id the newest unmarked card of that tool is marked, and with none at all it is a line`() {
        val chat = ChatTranscript()
        chat.handle(frame("""{"type":"phase_changed","phase":"thinking"}"""))
        chat.handle(frame("""{"type":"tool_use","tool":"Edit","toolUseId":"e1","input":{},"streamSeq":1}"""))
        chat.handle(frame("""{"type":"tool_use","tool":"Edit","toolUseId":"e2","input":{},"streamSeq":2}"""))
        chat.handle(frame("""{"type":"auto_approved","requestId":"q1","tool":"Edit","ruleId":"","label":"Smart","source":"judge","reason":"In the project","streamSeq":3}"""))
        assertEquals(listOf(null, "In the project"), tools(chat).map { it.aiApproved?.reason })
        // Not kept by id: the event named no call.
        assertEquals(emptyMap<String, AiApprovedMark>(), chat.aiApproved)
        chat.handle(frame("""{"type":"auto_approved","requestId":"q2","tool":"WebFetch","ruleId":"","label":"Smart approved","source":"judge","reason":"r","streamSeq":4}"""))
        assertEquals(ChatBlock.AutoApproved("Smart approved", ""), chat.live?.blocks?.last())
    }

    @Test
    fun `a rule's approval stays a line and marks no card`() {
        val chat = ChatTranscript()
        chat.handle(frame("""{"type":"phase_changed","phase":"thinking"}"""))
        chat.handle(frame("""{"type":"tool_use","tool":"Bash","toolUseId":"tu-1","input":{},"streamSeq":1}"""))
        chat.handle(frame("""{"type":"auto_approved","requestId":"q","tool":"Bash","ruleId":"r1","label":"Run `ls`","toolUseId":"tu-1","streamSeq":2}"""))
        assertNull(tools(chat).single().aiApproved)
        assertEquals(ChatBlock.AutoApproved("Run `ls`", "r1"), chat.live?.blocks?.last())
        assertEquals(emptyMap<String, AiApprovedMark>(), chat.aiApproved)
    }

    @Test
    fun `the greeting's marks replace the chat's, and a greeting without them keeps them`() {
        val chat = ChatTranscript()
        chat.handle(frame("""{"type":"session_state","sessionId":"s1","phase":"idle","aiApproved":[{"toolUseId":"tu-9","tool":"Bash","reason":"Read-only","requestId":"q9"}]}"""))
        assertEquals(mapOf("tu-9" to AiApprovedMark("tu-9", "Bash", "Read-only", "q9")), chat.aiApproved)
        chat.handle(frame("""{"type":"session_state","sessionId":"s1","phase":"idle"}"""))
        assertEquals(setOf("tu-9"), chat.aiApproved.keys)
        chat.handle(frame("""{"type":"session_state","sessionId":"s1","phase":"idle","aiApproved":[]}"""))
        assertEquals(emptyMap<String, AiApprovedMark>(), chat.aiApproved)
    }

    @Test
    fun `a mode changed outside the tab becomes an effect for the tab`() {
        val chat = ChatTranscript()
        assertEquals(listOf(ChatEffect.PermissionModeChanged("bypassPermissions")), chat.handle(frame("""{"type":"permission_mode_changed","sessionId":"s1","mode":"bypassPermissions"}""")))
    }
}
