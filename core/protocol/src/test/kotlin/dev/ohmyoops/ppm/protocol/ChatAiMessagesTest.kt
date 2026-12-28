package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatAiMessagesTest {
    private fun block(json: String, header: String = "AI messages follow.\n") =
        "PPM woke you.\n\n<ppm-ai-messages-v1>\n$header$json\n</ppm-ai-messages-v1>"

    @Test
    fun `reads the rows and keeps the text before the block`() {
        val decoded = ChatAiMessages.decode(
            block(
                """{"version":1,"messages":[{"id":"m1","fromTitle":"Manager A","urgent":true,"via":"blocked_card","text":"Need a key"},""" +
                    """{"fromTitle":"Manager B","urgent":"yes","text":"Done"}]}""",
            ),
        )
        assertEquals("PPM woke you.", decoded.content)
        assertEquals(
            listOf(
                AiMessageRow("m1", "Manager A", urgent = true, blockedCard = true, text = "Need a key"),
                AiMessageRow("", "Manager B", urgent = false, blockedCard = false, text = "Done"),
            ),
            decoded.rows,
        )
    }

    @Test
    fun `leaves as text what the server would not have written`() {
        val ok = """{"version":1,"messages":[{"fromTitle":"A","text":"x"}]}"""
        for (content in listOf(
            "plain words",
            block(ok) + " trailing",
            block("""{"version":2,"messages":[{"fromTitle":"A","text":"x"}]}"""),
            block("""{"version":1,"messages":{}}"""),
            block("""{"version":1,"messages":[{"text":"no title"},{"fromTitle":1,"text":"x"}]}"""),
            block("not json"),
        )) {
            val decoded = ChatAiMessages.decode(content)
            assertNull(content, decoded.rows)
            assertEquals(content, decoded.content)
        }
    }

    @Test
    fun `takes at most 50 messages`() {
        val many = (1..60).joinToString(",") { """{"id":"m$it","fromTitle":"A","text":"x"}""" }
        assertEquals(50, ChatAiMessages.decode(block("""{"version":1,"messages":[$many]}""", header = "")).rows?.size)
    }

    @Test
    fun `the first line is the first non-blank one, cut with an ellipsis`() {
        assertEquals("Hello", ChatAiMessages.firstLine("\n   \n  Hello  \nworld"))
        assertEquals("abc…", ChatAiMessages.firstLine("abcdef", max = 4))
        assertEquals("", ChatAiMessages.firstLine("  \n "))
    }
}
