package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.ApprovalRequest
import dev.ohmyoops.ppm.protocol.ChatClientMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "Allow & remember" through a chat's socket, and the line a remembered rule leaves in the turn. */
class RememberedApprovalsTranscriptTest {
    @Test
    fun `Allow and remember answers with remember and no data`() {
        val chat = ChatTranscript()
        chat.handle(frame("""{"type":"approval_request","requestId":"r1","tool":"Bash","input":{"command":"git status"},"remember":{"label":"Run `git status`"}}"""))
        val answer = chat.respond(ApprovalRequest("r1", "Bash", json("""{"command":"git status"}""")), approved = true, data = ChatClientMessage.ApprovalResponse.REMEMBER)
        assertEquals(ChatClientMessage.ApprovalResponse("r1", approved = true, data = null, remember = true), answer)
        assertNull(chat.pendingApproval)
    }

    @Test
    fun `the line a rule leaves sits in the turn where it approved`() {
        val chat = ChatTranscript()
        chat.handle(frame("""{"type":"phase_changed","phase":"thinking"}"""))
        chat.handle(frame("""{"type":"text","content":"Checking","streamSeq":1}"""))
        chat.handle(frame("""{"type":"auto_approved","requestId":"q","tool":"Bash","ruleId":"r1","label":"Run `git status`","streamSeq":2}"""))
        assertEquals(listOf(ChatBlock.Text("Checking"), ChatBlock.AutoApproved("Run `git status`", "r1")), chat.live?.blocks)
    }
}
