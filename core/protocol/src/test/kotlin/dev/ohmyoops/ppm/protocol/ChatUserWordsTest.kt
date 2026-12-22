package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The user's words forwarded from a PPM Assistant card, and the card's own block. The fixtures
 * (`user-words-blocks.json`, made-up content) are what the web's encoders wrote
 * (`src/shared/user-words-block.ts`, `chat-card-context.ts`), each beside what the web's
 * `decodeMessageBlocks` reads back.
 */
class ChatUserWordsTest {
    private val fixtures = WireJson.parse(checkNotNull(javaClass.getResource("/user-words-blocks.json")).readText()) as JsonObject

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
    fun `every field of both blocks reads as the web reads it`() {
        for ((name, case) in cases) {
            val decoded = ChatMessageBlocks.decode(stored(case))
            val words = case["userWords"].obj
            assertEquals(name, words == null, decoded.userWords == null)
            decoded.userWords?.let {
                assertEquals(name, words!!["cardId"].string, it.cardId)
                assertEquals(name, words["channel"].string, it.channel)
                assertEquals(name, words["at"].string, it.at)
                assertEquals(name, words["draftSha256"].string, it.draftSha256)
                assertEquals(name, words["draftTo"].string, it.draftTo)
                assertEquals(name, words["ok"].bool == true, it.ok)
                assertEquals(name, words["choice"]?.get("id").string, it.choice?.id)
                assertEquals(name, words["choice"]?.get("label").string, it.choice?.label)
            }
            val card = case["cardContext"].obj
            assertEquals(name, card == null, decoded.cardContext == null)
            decoded.cardContext?.let { read ->
                assertEquals(name, card!!["cardId"].string, read.cardId)
                assertEquals(name, card["kind"].string, read.kind)
                assertEquals(name, card["title"].string, read.title)
                assertEquals(name, card["body"].string, read.body)
                assertEquals(name, card["filedBy"].string == "chat", read.filedByChat)
                val tasks = card["tasks"].array.orEmpty()
                assertEquals(name, tasks.map { it["taskId"].string }, read.tasks.map { it.taskId })
                assertEquals(name, tasks.map { it["ref"].string }, read.tasks.map { it.ref })
                assertEquals(name, tasks.map { it["sessionId"].string }, read.tasks.map { it.sessionId })
                assertEquals(name, tasks.map { it["title"].string }, read.tasks.map { it.title })
            }
            assertEquals(name, case["voiceHints"].bool, decoded.voiceHints != null)
            // Forwarded words are never a schedule's run, a command record included.
            assertEquals(name, case["run"].bool, ParsedUserMessage.parse(stored(case)).scheduleRun != null)
        }
    }
}
