package dev.ohmyoops.ppm.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** session-collab-tool-call.test.ts: a wait the user or a message ended, a card answer awaited, a hand-off. */
class CollabWaitOutcomeTest {
    @Test
    fun `an interrupted wait names who ended it`() {
        val result = sessionCollabToolResult(
            """{"sessionId":"s-2","title":"Other","delivered":"inserted","reply":{"replied":false,"reason":"interrupted","by":{"kind":"session","sessionId":"s-9","title":"Reviewer"},"note":"n"}}""",
        )!!
        val reply = result.reply as CollabReply.Interrupted
        assertEquals(WaitInterruption("session", "s-9", "Reviewer"), reply.by)
        assertEquals(
            "Stopped waiting: “Reviewer” wrote to this chat. It keeps working: a reply comes in as a message, or open it to read its answer.",
            waitEndedText(reply),
        )
    }

    @Test
    fun `every interrupter has its own sentence`() {
        fun text(by: WaitInterruption) = waitEndedText(CollabReply.Interrupted(by, ""))!!.substringBefore(" It keeps working")
        assertEquals("You stopped waiting, so this chat went on.", text(WaitInterruption("user", stopped = true)))
        assertEquals("Stopped waiting: you wrote to this chat.", text(WaitInterruption("user")))
        assertEquals("Stopped waiting: “another chat” wrote to this chat.", text(WaitInterruption("session")))
        assertEquals("Stopped waiting: the PPM Assistant wrote to this chat.", text(WaitInterruption("assistant")))
        assertEquals("Stopped waiting so a message from PPM (a schedule or news) can go in once this turn ends.", text(WaitInterruption("ppm", queued = true)))
        assertEquals("Stopped waiting: PPM sent this chat a message.", text(WaitInterruption("ppm")))
    }

    @Test
    fun `a wait behind a card says which card, and malformed outcomes are dropped`() {
        val waiting = sessionCollabToolResult("""{"sessionId":"s","reply":{"replied":false,"reason":"waiting_for_user","card":{"kind":"question","title":"Which DB?"}}}""")!!.reply
        assertEquals(CollabReply.WaitingForUser("question", "Which DB?"), waiting)
        assertEquals("It is waiting for the user to answer a question: “Which DB?”. It goes on with the message once they have.", waitEndedText(waiting!!))
        assertEquals(
            "It is waiting for the user to answer an approval: “Run it”. It goes on with the message once they have.",
            waitEndedText(CollabReply.WaitingForUser("approval", "Run it")),
        )
        assertNull(sessionCollabToolResult("""{"sessionId":"s","reply":{"replied":false,"reason":"interrupted","by":{"kind":"robot"}}}""")!!.reply)
        assertNull(sessionCollabToolResult("""{"sessionId":"s","reply":{"replied":false,"reason":"waiting_for_user","card":{"kind":"other","title":"x"}}}""")!!.reply)
        assertEquals("No reply before the wait timed out.", waitEndedText(CollabReply.None("timeout")))
        assertNull(waitEndedText(CollabReply.Replied("hi", null)))
    }

    @Test
    fun `the target's project is read for the Assistant's calls`() {
        assertEquals("other", sessionCollabToolResult("""{"sessionId":"s","project":"other"}""")!!.project)
        assertNull(sessionCollabToolResult("""{"sessionId":"s","project":" "}""")!!.project)
    }

    @Test
    fun `a hand-off nobody waits on is sent and awaiting a reply`() {
        val send = SessionCollabToolCall.Send("s", "hi", wait = false)
        val create = SessionCollabToolCall.Create("T", "t", null, null, wait = false)
        assertTrue(sentAwaitingReply(send, SessionCollabToolResult(sessionId = "s", delivered = "queued")))
        assertFalse(sentAwaitingReply(send, SessionCollabToolResult(sessionId = "s")))
        assertTrue(sentAwaitingReply(create, SessionCollabToolResult(sessionId = "new")))
        assertFalse(sentAwaitingReply(create, null))
        assertFalse(sentAwaitingReply(send.copy(wait = true), SessionCollabToolResult(sessionId = "s", delivered = "queued")))
        assertFalse(sentAwaitingReply(send, SessionCollabToolResult(delivered = "queued", reply = CollabReply.None("timeout"))))
        assertFalse(sentAwaitingReply(SessionCollabToolCall.Status(listOf("s")), SessionCollabToolResult(sessionId = "s", delivered = "queued")))
    }
}
