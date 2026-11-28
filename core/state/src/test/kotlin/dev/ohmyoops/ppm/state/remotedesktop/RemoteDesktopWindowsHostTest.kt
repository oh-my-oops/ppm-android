package dev.ohmyoops.ppm.state.remotedesktop

import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteDesktopWindowsHostTest {
    private fun json(text: String) = WireJson.parseOrNull(text)

    @Test
    fun `a requirement keeps its steps warning safety and a continue action, and an older host's row still parses`() {
        val row = RemoteDesktopRequirement.from(
            json(
                """{"id":"win-fallback","ok":false,"gates":"choice","title":"Fallback screen","detail":"d",
                "steps":["One","","Two"],"warning":"careful","safety":"safe","actions":[
                {"kind":"host","label":"Turn on virtual display","action":"display-on"},
                {"kind":"continue","label":"Continue at 1024×768"},{"kind":"teleport","label":"?"}]}""",
            ),
        )!!
        assertEquals(listOf("One", "Two"), row.steps)
        assertEquals("careful", row.warning)
        assertEquals("safe", row.safety)
        assertEquals(
            listOf(RequirementAction.Host("Turn on virtual display", "display-on"), RequirementAction.Continue("Continue at 1024×768")),
            row.actions,
        )
        val old = RemoteDesktopRequirement.from(json("""{"id":"ffmpeg","ok":true,"gates":"video","title":"FFmpeg","detail":"x","actions":[]}"""))!!
        assertTrue(old.steps.isEmpty())
        assertNull(old.warning)
        assertNull(old.safety)
    }

    @Test
    fun `an open choice row stops the checklist and labels itself`() {
        val choice = RemoteDesktopRequirement("c", ok = false, gates = "choice", title = "t", detail = "", actions = emptyList())
        assertTrue(hasOpenChoice(RemoteDesktopCapabilities(requirements = listOf(choice))))
        assertFalse(hasOpenChoice(RemoteDesktopCapabilities(requirements = listOf(choice.copy(ok = true)))))
        assertEquals("choose one", requirementGateLabel("choice"))
        assertEquals("required", requirementGateLabel("video"))
        assertEquals("for mouse & keyboard", requirementGateLabel("input"))
    }

    @Test
    fun `host action results read ok pending and failed`() {
        assertEquals("ok", HostActionResult.from(json("""{"ok":true,"message":"Done"}""")).kind)
        val pending = HostActionResult.from(json("""{"ok":false,"pending":true,"message":"not known yet"}"""))
        assertEquals("pending", pending.kind)
        assertEquals("not known yet", pending.message)
        assertEquals("failed", HostActionResult.from(json("""{"ok":false,"message":"no"}""")).kind)
        assertEquals("an older host answers null", HostActionResult(ok = true), HostActionResult.from(null))
    }

    @Test
    fun `the rescue answer reads both shapes and drops anything else`() {
        val now = parseRescueAnswer(json("""{"armed":{"action":"reattach","armedMs":1000,"deadlineMs":301000},"notice":{"at":"2026-11-27T10:00:00Z","outcome":"display-on"}}"""))
        assertEquals(RescueState("reattach", 1000.0, 301000.0), now.armed)
        assertEquals(RescueNotice("2026-11-27T10:00:00Z", "display-on"), now.notice)
        val old = parseRescueAnswer(json("""{"action":"display-on","armedMs":5,"deadlineMs":10}"""))
        assertEquals("display-on", old.armed?.action)
        assertNull(old.notice)
        assertEquals(RescueAnswer(null, null), parseRescueAnswer(json("""{"armed":{"action":"x"},"notice":{"at":"t","outcome":"boom"}}""")))
        assertEquals(RescueAnswer(null, null), parseRescueAnswer(null))
    }

    @Test
    fun `the rescue notice says what the net did`() {
        assertEquals(
            "PPM turned the virtual display on because nobody could see this PC for 5 minutes.",
            rescueNoticeText(RescueNotice("t", "display-on")),
        )
        assertEquals(
            "Nobody could see this PC for 5 minutes, and it has no virtual display to turn on.",
            rescueNoticeText(RescueNotice("t", "no-driver")),
        )
    }

    @Test
    fun `a proven picture confirms once per armed record and again only after the retry wait`() {
        val gate = RescueConfirmGate()
        val armed = RescueState("reattach", 1.0, 2.0)
        assertFalse(gate.shouldConfirm(armed, pictureProven = false, nowMs = 0))
        assertFalse(gate.shouldConfirm(null, pictureProven = true, nowMs = 0))
        assertTrue(gate.shouldConfirm(armed, pictureProven = true, nowMs = 1_000))
        assertFalse(gate.shouldConfirm(armed, pictureProven = true, nowMs = 30_000))
        assertTrue(gate.shouldConfirm(armed, pictureProven = true, nowMs = 61_000))
        assertTrue("a newly armed record is confirmed at once", gate.shouldConfirm(armed.copy(armedMs = 9.0), true, 61_500))
    }

    @Test
    fun `the picture is proven after three seconds of frames and not by the first frame`() {
        var s = NO_PICTURE
        var count = 0
        var proven = false
        for (t in 0L..3_000L step SAMPLE_MS) {
            count += 15
            val r = samplePicture(s, streaming = true, frameCount = count, nowMs = t)
            s = r.state
            proven = r.proven
            if (t < 3_000L) assertFalse("not yet at $t ms", proven)
        }
        assertTrue(proven)
        // A gap longer than 1.5 s starts the clock again.
        s = samplePicture(s, true, count, 3_500).state
        s = samplePicture(s, true, count, 5_000).state
        val stalled = samplePicture(s, true, count, 5_100)
        assertFalse(stalled.proven)
        assertNull(stalled.state.runStartMs)
        // A reconnect resets the counter; not streaming proves nothing.
        val reset = samplePicture(PictureProofState(0, 2_900, 500), true, 10, 3_000)
        assertEquals(3_000L, reset.state.runStartMs)
        assertFalse(samplePicture(PictureProofState(0, 3_000, 90), streaming = false, frameCount = 120, nowMs = 3_100).proven)
    }

    @Test
    fun `input blocked reads only an elevated window`() {
        assertEquals(InputBlocked("WireGuard.exe"), parseInputBlocked(json("""{"reason":"elevated-window","app":"WireGuard.exe"}""")))
        assertEquals(InputBlocked(null), parseInputBlocked(json("""{"reason":"elevated-window","app":""}""")))
        assertNull(parseInputBlocked(json("null")))
        assertNull(parseInputBlocked(json("""{"reason":"other"}""")))
        assertEquals(
            "Windows is ignoring input: WireGuard.exe runs as administrator. Bring another window to the front on the PC.",
            inputBlockedText("WireGuard.exe"),
        )
        assertTrue(inputBlockedText(null).startsWith("Windows is ignoring input: the window in front runs"))
    }

    @Test
    fun `the headless helper status line follows the web`() {
        fun status(text: String) = HeadlessHelperStatus.from(json(text))!!
        val base = """"supported":true,"installed":true,"usable":true,"outdated":false,"otherUser":false,"virtualDisplay":false,"lastRun":null"""
        assertEquals("Set up. PPM can bring your session back from the Remote Desktop checklist.", describeHelper(status("{$base,\"job\":null}")))
        assertTrue(describeHelper(status("{$base,\"job\":{\"kind\":\"install\",\"state\":\"running\",\"message\":null}}")).startsWith("Waiting for the administrator prompt"))
        assertTrue(describeHelper(status("{$base,\"job\":{\"kind\":\"uninstall\",\"state\":\"running\",\"message\":null}}")).startsWith("Removing"))
        val withVdd = status("""{"supported":true,"installed":true,"usable":true,"outdated":true,"tooOld":false,"otherUser":false,"virtualDisplay":true}""")
        assertEquals(
            "Set up. From the Remote Desktop checklist PPM can bring your session back and turn on a virtual display. " +
                "A newer version is available: Reinstall to update it (optional).",
            describeHelper(withVdd),
        )
        // An older host has no tooOld: outdated and not usable means too old.
        assertTrue(describeHelper(status("""{"supported":true,"installed":true,"usable":false,"outdated":true}""")).startsWith("Installed by an older PPM"))
        assertTrue(describeHelper(status("""{"supported":true,"installed":true,"usable":false,"outdated":true,"tooOld":false}""")).startsWith("Installed, but its tasks are missing"))
        assertTrue(describeHelper(status("""{"supported":true,"installed":true,"usable":true,"otherUser":true}""")).startsWith("Installed for another Windows user"))
        assertEquals("Not set up.", describeHelper(status("""{"supported":true}""")))
        assertNull(HeadlessHelperStatus.from(json("[]")))
    }
}
