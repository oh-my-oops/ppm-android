package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.ChatFrame
import dev.ohmyoops.ppm.protocol.HistoryPage
import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `idle-greeting-refetch.ts` and `server-clock.ts`, and how the transcript uses them. */
class ChatGreetingClockTest {
    private val reload = listOf(ChatEffect.ReloadHistory)
    private val none = emptyList<ChatEffect>()

    private fun emptyPage() = HistoryPage.from(buildJsonObject { put("messages", JsonArray(emptyList())); put("start", 0); put("total", 0) })!!

    @Test
    fun `the rule names what needs history`() {
        assertTrue(idleGreetingNeedsHistory(replayWasTruncated = true, wasIdle = true, historyFresh = true, serverSeq = 4, clientSeq = 4))
        assertTrue(idleGreetingNeedsHistory(false, wasIdle = false, historyFresh = true, serverSeq = 4, clientSeq = 4))
        assertFalse(idleGreetingNeedsHistory(false, true, historyFresh = true, serverSeq = 9, clientSeq = 4))
        assertFalse(idleGreetingNeedsHistory(false, true, false, serverSeq = 4, clientSeq = 4))
        assertTrue(idleGreetingNeedsHistory(false, true, false, serverSeq = 5, clientSeq = 4))
        // A restarted server counts from 0 again.
        assertTrue(idleGreetingNeedsHistory(false, true, false, serverSeq = 0, clientSeq = 4))
        // An older server sends no number: the older rule.
        assertTrue(idleGreetingNeedsHistory(false, true, false, serverSeq = null, clientSeq = 4))
    }

    @Test
    fun `a reconnect that missed nothing keeps the rows, one that missed an event reloads`() {
        val chat = ChatTranscript()
        val opened = 1_000_000L
        chat.applyHistory(emptyPage(), chat.activity, opened)
        chat.socketOpened()
        // Long after the history loaded: only the number decides.
        assertEquals(none, chat.handle(frame("""{"type":"session_state","phase":"idle","streamSeq":0}"""), opened + 60_000))
        chat.handle(frame("""{"type":"phase_changed","phase":"thinking"}"""), opened + 61_000)
        chat.handle(frame("""{"type":"text","content":"hi","streamSeq":1}"""), opened + 61_000)
        chat.handle(frame("""{"type":"done","streamSeq":2}"""), opened + 62_000)
        chat.handle(frame("""{"type":"phase_changed","phase":"idle"}"""), opened + 62_000)
        // The socket dropped and came back with nothing new.
        chat.socketOpened()
        assertEquals(none, chat.handle(frame("""{"type":"session_state","phase":"idle","streamSeq":2}"""), opened + 120_000))
        // ... and once more after a turn ran on another device while it was down.
        chat.socketOpened()
        assertEquals(reload, chat.handle(frame("""{"type":"session_state","phase":"idle","streamSeq":7}"""), opened + 180_000))
    }

    @Test
    fun `the greeting's number is taken, so the next ping asks for no resync`() {
        val chat = ChatTranscript()
        chat.applyHistory(emptyPage(), chat.activity, 0)
        chat.socketOpened()
        chat.handle(frame("""{"type":"session_state","phase":"idle","streamSeq":40}"""), 60_000)
        assertEquals(40, chat.streamSeq)
        assertEquals(none, chat.handle(frame("""{"type":"ping","streamSeq":40}"""), 61_000))
        assertEquals(none, chat.handle(frame("""{"type":"text","content":"x","streamSeq":41}"""), 61_000))
    }

    @Test
    fun `a chat is greeted once the server's session_state is in, on each socket`() {
        val chat = ChatTranscript()
        assertFalse(chat.greeted)
        chat.socketOpened()
        assertFalse(chat.greeted)
        chat.handle(frame("""{"type":"session_state","phase":"idle","streamSeq":0}"""), 1_000)
        assertTrue(chat.greeted)
        chat.socketOpened()
        assertFalse(chat.greeted)
    }

    @Test
    fun `a first message sent after the greeting stays on screen`() {
        val chat = ChatTranscript()
        chat.applyHistory(emptyPage(), chat.activity, 0)
        chat.socketOpened()
        // Within the history's 5 s, as a new chat's first send is; the greeting asks for nothing.
        assertEquals(none, chat.handle(frame("""{"type":"session_state","phase":"idle","streamSeq":0}"""), 1_000))
        chat.send("hello", now = 2_000)
        chat.handle(frame("""{"type":"session_state","phase":"idle","streamSeq":0}"""), 3_000)
        assertEquals(listOf("hello"), chat.shown.map { it.text })
    }

    @Test
    fun `a greeting from an older server keeps the older rule`() {
        val chat = ChatTranscript()
        chat.applyHistory(emptyPage(), chat.activity, 0)
        chat.socketOpened()
        assertEquals(none, chat.handle(frame("""{"type":"session_state","phase":"idle"}"""), 1_000))
        chat.socketOpened()
        assertEquals(reload, chat.handle(frame("""{"type":"session_state","phase":"idle"}"""), 60_000))
    }

    @Test
    fun `the clock keeps the smallest recent offset and starts over after a jump`() {
        var device = 100_000L
        val clock = ServerClock { device }
        assertEquals(100_000L, clock.now())
        // 15 s fast, plus 300 ms and then 40 ms of latency.
        clock.note(85_000 - 300)
        clock.note(85_000 - 40)
        assertEquals(15_040L, clock.offsetMs)
        assertEquals(84_960L, clock.now())
        clock.note(null)
        clock.note(0)
        assertEquals(15_040L, clock.offsetMs)
        // The device clock was set right: far from the rest, a fresh start.
        device = 200_000L
        clock.note(199_990L)
        assertEquals(10L, clock.offsetMs)
    }

    @Test
    fun `a sent message takes the time the server accepted it`() {
        val chat = ChatTranscript()
        val message = chat.send("hello", now = 5_000)
        chat.handle(frame("""{"type":"message_accepted","clientMessageId":"${message.clientMessageId}","content":"hello","serverTime":4200}"""))
        assertEquals(Instant.ofEpochMilli(4_200), chat.items.single().timestamp)
        // One with no time changes nothing.
        chat.handle(frame("""{"type":"message_accepted","clientMessageId":"${message.clientMessageId}"}"""))
        assertEquals(Instant.ofEpochMilli(4_200), chat.items.single().timestamp)
        assertTrue(ChatFrame.from(json("""{"type":"message_accepted","clientMessageId":"x","serverTime":9}""")) is ChatFrame.MessageAccepted)
    }
}
