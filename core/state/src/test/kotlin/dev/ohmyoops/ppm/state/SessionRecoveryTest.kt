package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AiSettings
import dev.ohmyoops.ppm.protocol.ChatEvent
import dev.ohmyoops.ppm.protocol.ChatFrame
import dev.ohmyoops.ppm.protocol.TurnStop
import dev.ohmyoops.ppm.protocol.TurnStops
import dev.ohmyoops.ppm.state.settings.MemoryGuardSettings
import dev.ohmyoops.ppm.state.settings.recoversLostChats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A chat Claude Code lost (`turn-stop.ts`, `session-recovered-notice.tsx`) and the AI Provider settings that go with it. */
class SessionRecoveryTest {
    private val missing = "Claude Code no longer has this chat's history.\nRecovery is off, so nothing was sent."

    @Test
    fun `a recovered chat's note sits in the answer, with what was sent`() {
        val chat = ChatTranscript()
        chat.handle(frame("""{"type":"phase_changed","phase":"thinking"}"""))
        chat.handle(
            frame(
                """{"type":"session_recovered","turns":3,"omittedTurns":1,"entries":[
                {"n":2,"user":"fix it","answer":"done","tools":"Edit ×3"},{"n":3,"user":"thanks","answer":"ok"}]}""",
            ),
        )
        val block = chat.live?.blocks?.single() as ChatBlock.Recovered
        assertEquals(3, block.event.turns)
        assertEquals(1, block.event.omittedTurns)
        assertEquals(listOf(2, 3), block.event.entries.map { it.n })
        assertEquals("Edit ×3", block.event.entries[0].tools)
        assertNull(block.event.entries[1].tools)
    }

    @Test
    fun `a lost chat's error draws no line, the stop note says it`() {
        val chat = ChatTranscript()
        chat.handle(frame("""{"type":"error","message":${quoted(missing)}}"""))
        assertTrue(chat.items.isEmpty())
        // Any other error still shows.
        chat.handle(frame("""{"type":"error","message":"boom"}"""))
        assertEquals(listOf("boom"), chat.items.map { it.text })
    }

    @Test
    fun `the stop is read for its kind`() {
        val stopped = ChatFrame.from(json("""{"type":"turn_stop","stop":{"message":${quoted(missing)},"subtype":"error_session_missing","at":1700}}""")) as ChatFrame.TurnStopped
        val stop = stopped.stop!!
        assertTrue(TurnStops.isSessionMissing(stop))
        assertTrue(TurnStops.recoveryOff(stop))
        assertEquals(1700L, stop.at)
        assertFalse(TurnStops.isSessionMissing(TurnStop("Stopped", "error_max_turns")))
        assertTrue(TurnStops.isCliSignedOut(TurnStop("Claude Code on this computer is signed out.\nRun claude login.", null)))
        assertTrue(ChatEvent.from(json("""{"type":"session_recovered","turns":0,"omittedTurns":0,"entries":[]}""")) is ChatEvent.SessionRecovered)
    }

    @Test
    fun `recovery is on until switched off`() {
        val base = AiSettings.from(json("""{"providers":{}}"""))!!
        assertTrue(base.recoversLostChats())
        assertFalse(AiSettings.from(json("""{"providers":{},"resume_recovery":false}"""))!!.recoversLostChats())
    }

    @Test
    fun `memory guard numbers fall back, round and clamp as the web's fields do`() {
        val unset = AiSettings.from(json("""{"providers":{}}"""))!!
        assertEquals(15.0, MemoryGuardSettings.current(unset, MemoryGuardSettings.warn), 0.0)
        assertEquals(10.0, MemoryGuardSettings.current(unset, MemoryGuardSettings.block), 0.0)
        assertEquals("a quiet chat is released after 10 minutes by default", 10.0, MemoryGuardSettings.current(unset, MemoryGuardSettings.idleRelease), 0.0)
        val saved = AiSettings.from(json("""{"providers":{},"memory_warn_free_gb":7.5,"memory_block_free_gb":0.3,"idle_cli_release_minutes":0}"""))!!
        assertEquals(7.5, MemoryGuardSettings.current(saved, MemoryGuardSettings.warn), 0.0)
        // Not a half: invalid, so the default.
        assertEquals(10.0, MemoryGuardSettings.current(saved, MemoryGuardSettings.block), 0.0)
        assertEquals(0.0, MemoryGuardSettings.current(saved, MemoryGuardSettings.idleRelease), 0.0)

        assertEquals(7.5, MemoryGuardSettings.typed(" 7.4 ", MemoryGuardSettings.warn)!!, 0.0)
        assertEquals(8.0, MemoryGuardSettings.typed("7.75", MemoryGuardSettings.warn)!!, 0.0)
        assertEquals(512.0, MemoryGuardSettings.typed("9000", MemoryGuardSettings.block)!!, 0.0)
        assertEquals(0.0, MemoryGuardSettings.typed("-3", MemoryGuardSettings.block)!!, 0.0)
        assertEquals(10080.0, MemoryGuardSettings.typed("99999", MemoryGuardSettings.idleRelease)!!, 0.0)
        assertEquals(3.0, MemoryGuardSettings.typed("2.5", MemoryGuardSettings.idleRelease)!!, 0.0)
        assertNull(MemoryGuardSettings.typed("", MemoryGuardSettings.warn))
        assertNull(MemoryGuardSettings.typed("abc", MemoryGuardSettings.warn))

        assertEquals("15", MemoryGuardSettings.format(15.0))
        assertEquals("7.5", MemoryGuardSettings.format(7.5))
        assertEquals(60, MemoryGuardSettings.wire(MemoryGuardSettings.idleRelease, 60.0))
        assertEquals(7.5, MemoryGuardSettings.wire(MemoryGuardSettings.warn, 7.5))
    }

    private fun quoted(text: String) = kotlinx.serialization.json.JsonPrimitive(text).toString()
}
