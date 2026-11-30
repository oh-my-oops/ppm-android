package dev.ohmyoops.ppm.state.remotedesktop

import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteDesktopTouchGesturesTest {

    private class FakeTimers : RdTimers {
        var now = 1_000L
        private val pending = mutableListOf<Pair<Long, () -> Unit>>()

        override fun schedule(delayMs: Long, block: () -> Unit): () -> Unit {
            val entry = (now + delayMs) to block
            pending += entry
            return { pending.remove(entry) }
        }

        fun advance(ms: Long) {
            val until = now + ms
            while (true) {
                val next = pending.filter { it.first <= until }.minByOrNull { it.first } ?: break
                pending.remove(next)
                now = next.first
                next.second()
            }
            now = until
        }
    }

    private class Host(
        override var mode: String = "mouse",
        override var transform: ZoomPanTransform = IDENTITY_TRANSFORM,
        override var cursor: RdFraction = RdFraction(0.5, 0.5),
        override var rightClickArmed: Boolean = false,
        override val densityScale: Double = 1.0,
    ) : RdTouchHost {
        val rightClicks = mutableListOf<Pair<RdFraction, Boolean>>()
        var buzzes = 0
        override fun applyTransform(transform: ZoomPanTransform) { this.transform = transform }
        override fun applyCursor(cursor: RdFraction) { this.cursor = cursor }
        override fun onRightClick(at: RdFraction, usedArmed: Boolean) {
            rightClicks += at to usedArmed
            if (usedArmed) rightClickArmed = false
        }
        override fun onLongPress() { buzzes++ }
    }

    private val video = RdRect(0.0, 0.0, 1000.0, 500.0)
    private val box = RdRect(0.0, 0.0, 1000.0, 500.0)

    private class Rig(val host: Host) {
        val timers = FakeTimers()
        val sent = mutableListOf<JsonElement>()
        val moves = mutableListOf<RdFraction>()
        val engine = RdTouchEngine(
            host = host,
            send = { sent += it },
            enqueueMove = { x, y -> moves += RdFraction(x, y) },
            timers = timers,
            clock = { timers.now },
        )
    }

    private fun JsonElement.button() = this["button"].string
    private fun JsonElement.down() = this["down"].bool
    private fun JsonElement.x() = this["xFrac"].double!!
    private fun JsonElement.y() = this["yFrac"].double!!

    @Test
    fun `holding one finger still right-clicks at the cursor in mouse mode, buzzes, and lifting does not click again`() {
        val rig = Rig(Host(mode = "mouse", cursor = RdFraction(0.3, 0.7)))
        rig.engine.down(500.0, 250.0, video, box)
        rig.timers.advance(LONG_PRESS_MS - 1)
        assertTrue(rig.sent.isEmpty())
        rig.timers.advance(1)
        assertEquals(2, rig.sent.size)
        assertEquals("right", rig.sent[0].button())
        assertEquals(true, rig.sent[0].down())
        assertEquals(false, rig.sent[1].down())
        assertEquals(0.3, rig.sent[0].x(), 1e-9)
        assertEquals(0.7, rig.sent[0].y(), 1e-9)
        assertEquals(1, rig.host.buzzes)
        assertEquals(listOf(RdFraction(0.3, 0.7) to false), rig.host.rightClicks)
        rig.engine.upOne(500.0, 250.0)
        assertEquals(2, rig.sent.size)
    }

    @Test
    fun `holding a finger in touch mode right-clicks where the finger went down, through zoom and pan`() {
        val rig = Rig(Host(mode = "touch", transform = ZoomPanTransform(2.0, 0.0, 0.0)))
        // At 2x about the centre, screen (750, 375) is base (625, 312.5).
        rig.engine.down(750.0, 375.0, video, box)
        rig.timers.advance(LONG_PRESS_MS)
        assertEquals("right", rig.sent[0].button())
        assertEquals(0.625, rig.sent[0].x(), 1e-9)
        assertEquals(0.625, rig.sent[0].y(), 1e-9)
        // Moving after the hold must not start a drag
        rig.engine.moveOne(900.0, 375.0)
        rig.engine.upOne(900.0, 375.0)
        assertEquals(2, rig.sent.size)
    }

    @Test
    fun `a hold is cancelled by a drag, a second finger, the touch ending or a cancel`() {
        for (end in listOf("drag", "second", "up", "cancel")) {
            val rig = Rig(Host(mode = "mouse"))
            rig.engine.down(500.0, 250.0, video, box)
            when (end) {
                "drag" -> rig.engine.moveOne(540.0, 250.0)
                "second" -> rig.engine.secondFinger(RdPoint(500.0, 250.0), RdPoint(600.0, 250.0))
                "up" -> rig.engine.upOne(500.0, 250.0)
                "cancel" -> rig.engine.cancel()
            }
            val before = rig.sent.size
            rig.timers.advance(LONG_PRESS_MS * 2)
            assertTrue("$end must not right-click", rig.sent.drop(before).none { it.button() == "right" })
            assertEquals(0, rig.host.buzzes)
        }
    }

    @Test
    fun `the armed Right click turns the next tap into a right click and is used up`() {
        val rig = Rig(Host(mode = "touch", rightClickArmed = true))
        rig.engine.down(250.0, 125.0, video, box)
        rig.timers.advance(50)
        rig.engine.upOne(250.0, 125.0)
        assertEquals(listOf("right", "right"), rig.sent.map { it.button() })
        assertEquals(0.25, rig.sent[0].x(), 1e-9)
        assertEquals(listOf(RdFraction(0.25, 0.25) to true), rig.host.rightClicks)
        assertFalse(rig.host.rightClickArmed)
        // A drag while armed never clicks, so the armed button stays on
        val rig2 = Rig(Host(mode = "touch", rightClickArmed = true))
        rig2.engine.down(100.0, 100.0, video, box)
        rig2.engine.moveOne(200.0, 100.0)
        rig2.engine.upOne(200.0, 100.0)
        assertTrue(rig2.host.rightClicks.isEmpty())
        assertTrue(rig2.host.rightClickArmed)
    }

    @Test
    fun `a two-finger tap right-clicks at the cursor in mouse mode and between the fingers in touch mode`() {
        val mouse = Rig(Host(mode = "mouse", cursor = RdFraction(0.1, 0.9)))
        mouse.engine.down(400.0, 250.0, video, box)
        mouse.engine.secondFinger(RdPoint(400.0, 250.0), RdPoint(600.0, 250.0))
        mouse.timers.advance(100)
        mouse.engine.upTwo(video)
        assertEquals(listOf("right", "right"), mouse.sent.map { it.button() })
        assertEquals(0.1, mouse.sent[0].x(), 1e-9)
        assertEquals(0.9, mouse.sent[0].y(), 1e-9)

        val touch = Rig(Host(mode = "touch", cursor = RdFraction(0.1, 0.9)))
        touch.engine.down(400.0, 250.0, video, box)
        touch.engine.secondFinger(RdPoint(400.0, 250.0), RdPoint(600.0, 250.0))
        touch.timers.advance(100)
        touch.engine.upTwo(video)
        assertEquals(0.5, touch.sent[0].x(), 1e-9)
        assertEquals(0.5, touch.sent[0].y(), 1e-9)

        // A slow two-finger touch is no tap
        val slow = Rig(Host(mode = "mouse"))
        slow.engine.secondFinger(RdPoint(400.0, 250.0), RdPoint(600.0, 250.0))
        slow.timers.advance(TAP_MAX_DURATION_MS + 1)
        slow.engine.upTwo(video)
        assertTrue(slow.sent.isEmpty())
    }

    @Test
    fun `tap then drag in mouse mode presses the left button at the start after the double-click guard and releases at the end`() {
        val rig = Rig(Host(mode = "mouse", cursor = RdFraction(0.5, 0.5)))
        // The tap: a left click at the cursor
        rig.engine.down(500.0, 250.0, video, box)
        rig.timers.advance(80)
        rig.engine.upOne(500.0, 250.0)
        val tapEnd = rig.timers.now
        assertEquals(listOf("left", "left"), rig.sent.map { it.button() })
        rig.sent.clear()

        // Finger back down within the window, then drag
        rig.timers.advance(150)
        rig.engine.down(500.0, 250.0, video, box)
        rig.engine.moveOne(600.0, 250.0)
        // No press yet (it waits for the guard), and the host cursor stays put meanwhile
        assertTrue(rig.sent.isEmpty())
        assertTrue(rig.moves.isEmpty())
        assertEquals(0.6, rig.host.cursor.xFrac, 1e-9)
        // No long press for a drag waiting to happen
        rig.timers.advance(tapEnd + DOUBLE_CLICK_GUARD_MS - rig.timers.now - 1)
        assertTrue(rig.sent.isEmpty())
        rig.timers.advance(1)
        assertEquals(2, rig.sent.size)
        assertEquals("left", rig.sent[0].button())
        assertEquals(true, rig.sent[0].down())
        assertEquals(0.5, rig.sent[0].x(), 1e-9) // pressed where the drag started
        assertNull(rig.sent[1].button()) // host cursor catches up
        assertEquals(0.6, rig.sent[1].x(), 1e-9)

        // Now moves go to the host, and lifting releases at the cursor
        rig.engine.moveOne(700.0, 250.0)
        assertEquals(0.7, rig.moves.last().xFrac, 1e-9)
        rig.engine.upOne(700.0, 250.0)
        val last = rig.sent.last()
        assertEquals("left", last.button())
        assertEquals(false, last.down())
        assertEquals(0.7, last.x(), 1e-9)
    }

    @Test
    fun `a drag that ends before the guard still presses then releases, and a late second touch only moves the cursor`() {
        val rig = Rig(Host(mode = "mouse"))
        rig.engine.down(500.0, 250.0, video, box)
        rig.engine.upOne(500.0, 250.0)
        rig.sent.clear()
        rig.timers.advance(100)
        rig.engine.down(500.0, 250.0, video, box)
        rig.engine.moveOne(600.0, 250.0)
        rig.engine.upOne(600.0, 250.0)
        assertEquals(listOf(true, null, false), rig.sent.map { it.down() })
        rig.timers.advance(DOUBLE_CLICK_GUARD_MS)
        assertEquals(3, rig.sent.size) // the cancelled timer never presses twice

        val late = Rig(Host(mode = "mouse"))
        late.engine.down(500.0, 250.0, video, box)
        late.engine.upOne(500.0, 250.0)
        late.sent.clear()
        late.timers.advance(DOUBLE_TAP_WINDOW_MS + 1)
        late.engine.down(500.0, 250.0, video, box)
        late.engine.moveOne(600.0, 250.0)
        late.engine.upOne(600.0, 250.0)
        assertTrue(late.sent.isEmpty())
        assertEquals(0.6, late.moves.last().xFrac, 1e-9)
    }

    @Test
    fun `a second finger during a pressed drag lets the left button go`() {
        val rig = Rig(Host(mode = "mouse"))
        rig.engine.down(500.0, 250.0, video, box)
        rig.engine.upOne(500.0, 250.0)
        rig.timers.advance(DOUBLE_CLICK_GUARD_MS) // past the guard, so the press goes at once
        // (outside the 300 ms window, so start a fresh tap first)
        rig.engine.down(500.0, 250.0, video, box)
        rig.engine.upOne(500.0, 250.0)
        rig.timers.advance(10)
        rig.sent.clear()
        rig.engine.down(500.0, 250.0, video, box)
        rig.engine.moveOne(600.0, 250.0)
        rig.timers.advance(DOUBLE_CLICK_GUARD_MS)
        assertEquals(true, rig.sent.first().down())
        rig.engine.secondFinger(RdPoint(600.0, 250.0), RdPoint(700.0, 250.0))
        val last = rig.sent.last()
        assertEquals("left", last.button())
        assertEquals(false, last.down())
    }

    @Test
    fun `the second tap of a double click does not open a drag window, and taps keep their order`() {
        val rig = Rig(Host(mode = "mouse"))
        rig.engine.down(500.0, 250.0, video, box)
        rig.engine.upOne(500.0, 250.0)
        rig.timers.advance(100)
        rig.engine.down(500.0, 250.0, video, box)
        rig.engine.upOne(500.0, 250.0)
        rig.timers.advance(100)
        rig.engine.down(500.0, 250.0, video, box)
        rig.engine.upOne(500.0, 250.0)
        // Three clicks: down/up ×3, all left, in order
        assertEquals(6, rig.sent.size)
        assertEquals(listOf(true, false, true, false, true, false), rig.sent.map { it.down() })
    }

    @Test
    fun `the zoomed picture follows the cursor near an edge and never past the picture's edge`() {
        val t = ZoomPanTransform(2.0, 0.0, 0.0)
        // Cursor in the middle: nothing moves, same instance back
        assertSame(t, followCursor(t, RdFraction(0.5, 0.5), video, box, 48.0))
        // At 2x the visible base is x∈[250,750]. Cursor at 0.72 → base 720 → screen 940 > 952? no: 940 < 952
        assertSame(t, followCursor(t, RdFraction(0.72, 0.5), video, box, 48.0))
        // Cursor at 0.8 → base 800 → screen 1100, must come to 952: pan -148
        val f = followCursor(t, RdFraction(0.8, 0.5), video, box, 48.0)
        assertEquals(-148.0, f.panX, 1e-9)
        assertEquals(0.0, f.panY, 1e-9)
        // At the desktop's own edge the pan stops at the picture's edge (overflow = 500)
        val edge = followCursor(t, RdFraction(1.0, 0.5), video, box, 48.0)
        assertEquals(-500.0, edge.panX, 1e-9)
        // The left edge the same way
        val left = followCursor(t, RdFraction(0.0, 0.5), video, box, 48.0)
        assertEquals(500.0, left.panX, 1e-9)
        // Not zoomed: never moves
        assertSame(IDENTITY_TRANSFORM, followCursor(IDENTITY_TRANSFORM, RdFraction(1.0, 1.0), video, box))
        // A pan the user already took further than the edge is not undone
        val far = ZoomPanTransform(2.0, -700.0, 0.0)
        assertEquals(-700.0, followCursor(far, RdFraction(1.0, 0.5), video, box, 48.0).panX, 1e-9)
    }

    @Test
    fun `mouse-mode drag while zoomed pans the picture with the cursor`() {
        val rig = Rig(Host(mode = "mouse", transform = ZoomPanTransform(2.0, 0.0, 0.0), cursor = RdFraction(0.7, 0.5)))
        rig.engine.down(500.0, 250.0, video, box)
        // 2x zoom: 200 px of finger = 100 px of base = 0.1 of the width → cursor 0.8
        rig.engine.moveOne(700.0, 250.0)
        assertEquals(0.8, rig.host.cursor.xFrac, 1e-9)
        assertEquals(-148.0, rig.host.transform.panX, 1e-9)
        // The coalesced move carries the cursor, not the pan
        assertEquals(0.8, rig.moves.last().xFrac, 1e-9)
    }

    @Test
    fun `key bar keys are exactly the web's, with F1 to F12 and the new combos`() {
        assertEquals((1..12).map { "F$it" }, RD_F_KEYS.map { it.code })
        val combos = RD_COMBOS.associate { it.label to it.codes }
        assertEquals(listOf("AltLeft", "F4"), combos["Alt+F4"])
        assertEquals(listOf("PrintScreen"), combos["PrtSc"])
        assertEquals(listOf("ControlLeft", "ShiftLeft", "Escape"), combos["Ctrl+Shift+Esc"])
        assertEquals(
            listOf("Ctrl+C", "Ctrl+V", "Ctrl+Z", "Ctrl+A", "Alt+Tab", "Alt+F4", "PrtSc", "Ctrl+Shift+Esc", "Ctrl+Alt+Del"),
            RD_COMBOS.map { it.label },
        )
        // A chord goes down in order and up in reverse
        val msgs = comboMessages(listOf("ControlLeft", "ShiftLeft", "Escape"))
        assertEquals(
            listOf("ControlLeft" to true, "ShiftLeft" to true, "Escape" to true, "Escape" to false, "ShiftLeft" to false, "ControlLeft" to false),
            msgs.map { it["code"].string to it["down"].bool },
        )
        assertEquals(listOf("F5" to true, "F5" to false), keyTapMessages("F5").map { it["code"].string to it["down"].bool })
    }

    @Test
    fun `pointer size parses untrusted values to Small and has the web's sizes`() {
        assertEquals("small", parseCursorSize(null))
        assertEquals("small", parseCursorSize("huge"))
        assertEquals("medium", parseCursorSize("medium"))
        assertEquals("large", parseCursorSize("large"))
        assertEquals(mapOf("small" to 14, "medium" to 22, "large" to 32), RD_CURSOR_SIZE_DP)
        assertEquals(listOf("Small", "Medium", "Large"), RD_CURSOR_SIZES.map { it.second })
    }
}
