package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A message the PPM Assistant sent into a chat: a from-session block of `kind: assistant`, and the
 * provenance block that only counts on such a message. The fixtures (`assistant-blocks.json`,
 * made-up content) are what the web's encoders wrote (`src/shared/chat-from-session.ts`,
 * `assistant-provenance.ts`), each beside what the web's `decodeMessageBlocks` reads back.
 */
class ChatAssistantMessageTest {
    private val fixtures = WireJson.parse(checkNotNull(javaClass.getResource("/assistant-blocks.json")).readText()) as JsonObject

    /** Every case; `_encoder` names the sources that wrote them. */
    private val cases = fixtures.filterKeys { !it.startsWith("_") }.mapValues { it.value as JsonObject }

    private fun stored(case: JsonObject) = case.getValue("stored").jsonPrimitive.content

    @Test
    fun `every stored message leaves the text the web leaves`() {
        for ((name, case) in cases) {
            assertEquals(name, case.getValue("content").jsonPrimitive.content, ChatMessageBlocks.decode(stored(case)).content)
        }
    }

    @Test
    fun `the sender and the provenance read as the web reads them`() {
        for ((name, case) in cases) {
            val decoded = ChatMessageBlocks.decode(stored(case))
            val from = case["fromSession"].obj
            assertEquals(name, from == null, decoded.fromSession == null)
            decoded.fromSession?.let {
                assertEquals(name, from!!["sessionId"].string, it.sessionId)
                assertEquals(name, from["projectName"].string, it.projectName)
                assertEquals(name, from["title"].string, it.title)
                assertEquals(name, from["turnId"].string, it.turnId)
                assertEquals(name, from["sentAt"].string, it.sentAt)
                assertEquals(name, from["kind"].string, it.kind)
                assertEquals(name, from["replyVia"].string, it.replyVia)
                // What the app writes for a reference is what it reads.
                assertEquals(name, it, ChatFromSession.decode(ChatFromSession.encode("x", it)).fromSession)
            }
            val provenance = case["provenance"].obj
            assertEquals(name, provenance == null, decoded.provenance == null)
            decoded.provenance?.let { read ->
                assertEquals(name, provenance!!["startedBy"].string, read.startedBy)
                assertEquals(name, provenance["opening"].string, read.opening)
                assertEquals(name, provenance["untrusted"].bool, read.untrusted)
                assertEquals(name, provenance["reason"].string, read.reason)
                assertEquals(name, provenance["restartChats"].array.orEmpty().map { it.string }, read.restartChats)
            }
            assertEquals(name, case["userWords"].bool, decoded.userWords != null)
            assertEquals(name, decoded.provenance, ParsedUserMessage.parse(stored(case)).provenance)
        }
    }
}
