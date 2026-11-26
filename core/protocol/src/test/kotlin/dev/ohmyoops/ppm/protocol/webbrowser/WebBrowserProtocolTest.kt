package dev.ohmyoops.ppm.protocol.webbrowser

import dev.ohmyoops.ppm.protocol.SESSION_COLLAB_APPROVAL
import dev.ohmyoops.ppm.protocol.SessionCollabAnswer
import dev.ohmyoops.ppm.protocol.SessionCollabApprovalInput
import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebBrowserProtocolTest {
    @Test
    fun `client messages encode as the server's parser reads them`() {
        assertEquals("""{"type":"auth","nonce":"n1"}""", WebBrowserClientMessage.Auth("n1").encode())
        assertEquals(
            """{"type":"viewport","cssWidth":390,"cssHeight":700,"dpr":2.625,"mobile":true}""",
            WebBrowserClientMessage.Viewport(390, 700, 2.625, true).encode(),
        )
        assertEquals("""{"type":"back"}""", WebBrowserClientMessage.BACK.encode())
        assertEquals("""{"type":"tab.open"}""", WebBrowserClientMessage.TabOpen().encode())
        assertEquals("""{"type":"tab.open","url":"https://a.b"}""", WebBrowserClientMessage.TabOpen("https://a.b").encode())
        assertEquals(
            """{"type":"pointer","xFrac":0.5,"yFrac":0.25,"button":"none","down":null}""",
            WebBrowserClientMessage.Pointer(0.5, 0.25, PointerButton.NONE, null).encode(),
        )
        assertEquals(
            """{"type":"pointer","xFrac":0.0,"yFrac":1.0,"button":"left","down":true,"clickCount":2}""",
            WebBrowserClientMessage.Pointer(0.0, 1.0, PointerButton.LEFT, true, 2).encode(),
        )
        assertEquals(
            """{"type":"key","down":true,"key":"Enter","code":"Enter","location":0,"modifiers":{"alt":false,"ctrl":true,"meta":false,"shift":false},"repeat":false}""",
            WebBrowserClientMessage.Key(true, "Enter", "Enter", modifiers = KeyModifiers(ctrl = true)).encode(),
        )
        assertEquals(
            """{"type":"touch","phase":"start","points":[{"id":1,"xFrac":0.1,"yFrac":0.2}]}""",
            WebBrowserClientMessage.Touch(TouchPhase.START, listOf(TouchPoint(1, 0.1, 0.2))).encode(),
        )
        assertEquals("""{"type":"frame.ack","seq":4294967295}""", WebBrowserClientMessage.FrameAck(4294967295L).encode())
        assertEquals("""{"type":"dialog.answer","id":"d","accept":false}""", WebBrowserClientMessage.DialogAnswer("d", false).encode())
        assertEquals("""{"type":"dialog.answer","id":"d","accept":true,"text":"x"}""", WebBrowserClientMessage.DialogAnswer("d", true, "x").encode())
        assertEquals("""{"type":"file.choose","chooserId":"c","uploadIds":["u1","u2"]}""", WebBrowserClientMessage.FileChoose("c", listOf("u1", "u2")).encode())
        assertEquals("""{"type":"compose","text":"vie","selStart":3,"selEnd":3}""", WebBrowserClientMessage.Compose("vie", 3, 3).encode())
    }

    @Test
    fun `input messages are the ones the round trip is timed by`() {
        assertTrue(WebBrowserClientMessage.Text("a").isInput)
        assertTrue(WebBrowserClientMessage.Wheel(0.0, 0.0, 0.0, 10.0).isInput)
        assertEquals(false, WebBrowserClientMessage.FrameAck(1).isInput)
        assertEquals(false, WebBrowserClientMessage.Navigate("x").isInput)
    }

    @Test
    fun `server messages parse field by field and an unknown type is kept as unknown`() {
        val hello = WebBrowserServerMessage.parse(
            """{"type":"hello","tabs":[{"id":"t1","url":"https://x.y/","title":"X","loading":false,"canBack":true,"canForward":false,"ai":true,"extra":1}],"activeTabId":"t1","limits":{"maxTabs":6,"idleStopMinutes":10,"fpsCap":30,"audio":true}}""",
        ) as WebBrowserServerMessage.Hello
        assertEquals("t1", hello.activeTabId)
        assertEquals(WebBrowserTabInfo("t1", "https://x.y/", "X", false, true, false, true), hello.tabs.single())
        assertEquals(WebBrowserLimits(6, 10, 30, true), hello.limits)

        val status = WebBrowserServerMessage.parse("""{"type":"status","state":"running","ramMB":812,"tabCount":2,"idleStopAt":null}""") as WebBrowserServerMessage.Status
        assertEquals(WebBrowserServerMessage.Status("running", 812, 2, null, null), status)

        assertEquals(
            WebBrowserServerMessage.Dialog("d1", "prompt", "https://a.b", "Name?", "bob"),
            WebBrowserServerMessage.parse("""{"type":"dialog","id":"d1","kind":"prompt","origin":"https://a.b","message":"Name?","defaultText":"bob"}"""),
        )
        assertEquals(
            WebBrowserServerMessage.Download("x", "a.zip", null, 100, "progress"),
            WebBrowserServerMessage.parse("""{"type":"download","id":"x","name":"a.zip","sizeBytes":null,"receivedBytes":100,"state":"progress"}"""),
        )
        assertEquals(WebBrowserServerMessage.Ai(true, "Fix login", false), WebBrowserServerMessage.parse("""{"type":"ai","active":true,"sessionTitle":"Fix login","heldByUser":false}"""))
        assertEquals(WebBrowserServerMessage.Unknown("future"), WebBrowserServerMessage.parse("""{"type":"future","x":1}"""))
        assertEquals(WebBrowserServerMessage.Unknown("dialog"), WebBrowserServerMessage.parse("""{"type":"dialog"}"""))
        assertNull(WebBrowserServerMessage.parse("not json"))
    }

    @Test
    fun `binary frames round trip and a short or unknown one is dropped`() {
        val jpeg = byteArrayOf(-1, -40, 1, 2, 3)
        val bytes = encodeWebBrowserPicture(0xfffffffeL, 1280, 800, jpeg)
        assertEquals(WEB_BROWSER_FRAME_HEADER_BYTES + jpeg.size, bytes.size)
        val pic = decodeWebBrowserFrame(bytes) as WebBrowserFrame.Picture
        assertEquals(0xfffffffeL, pic.seq)
        assertEquals(1280, pic.cssWidth)
        assertEquals(800, pic.cssHeight)
        assertArrayEquals(jpeg, pic.payload.copyOfRange(pic.offset, pic.offset + pic.length))

        val sound = decodeWebBrowserFrame(encodeWebBrowserSound(7, 24000, 1, byteArrayOf(1, 0, 2, 0))) as WebBrowserFrame.Sound
        assertEquals(7, sound.seq)
        assertEquals(24000, sound.sampleRate)
        assertEquals(1, sound.channels)
        assertEquals(4, sound.length)

        assertNull(decodeWebBrowserFrame(ByteArray(11)))
        assertNull(decodeWebBrowserFrame(ByteArray(12).also { it[0] = 9 }))
    }

    @Test
    fun `settings clamp every number, keep enabled undecided, and pick presets`() {
        val s = WebBrowserSettings.parse(WireJson.parse("""{"maxTabs":99,"idleStopMinutes":1,"fpsCap":12,"jpegQuality":55,"browserPath":"","junk":true}"""))
        assertEquals(8, s.maxTabs)
        assertEquals(2, s.idleStopMinutes)
        assertNull(s.enabled)
        assertNull(s.browserPath)
        assertTrue(s.autoFps)
        assertEquals("auto", s.qualityPreset)
        val saver = s.withQualityPreset("saver")
        assertEquals("saver", saver.qualityPreset)
        assertEquals(8, saver.fpsCap)
        assertEquals("custom", saver.copy(fpsCap = 15).qualityPreset)
        assertEquals(true, WebBrowserSettings.parse(WireJson.parse("""{"enabled":true}""")).enabled)
        assertEquals(WebBrowserSettings(), WebBrowserSettings.parse(WireJson.parse("[]")))
        // What goes back out is what comes back in.
        val round = WebBrowserSettings(enabled = false, maxTabs = 3, browserPath = "/usr/bin/chromium")
        assertEquals(round, WebBrowserSettings.parse(round.json()))
    }

    @Test
    fun `capabilities offer the browser only when available and turned on`() {
        val caps = WebBrowserCapabilities.parse(
            WireJson.parse("""{"available":true,"enabled":null,"browsers":[{"path":"/c","name":"Chrome","version":"131"}],"installHint":null,"publicRequest":false,"state":"stopped","settings":{}}"""),
        )
        assertEquals(false, caps.offered)
        assertEquals(listOf(WebBrowserBinary("/c", "Chrome", "131")), caps.browsers)
        assertEquals(true, caps.copy(enabled = true).offered)
        assertEquals(false, WebBrowserCapabilities.parse(WireJson.parse("""{"available":false,"reason":"disabled-by-env"}""")).offered)
    }

    @Test
    fun `the browser approval card is read with all three answers`() {
        val input = SessionCollabApprovalInput.from(SESSION_COLLAB_APPROVAL, WireJson.parse("""{"kind":"browser","url":"https://a.b"}"""))
        assertEquals(SessionCollabApprovalInput.Browser("https://a.b"), input)
        assertEquals(SessionCollabAnswer.entries, input!!.answers)
        assertEquals(SessionCollabApprovalInput.Browser(null), SessionCollabApprovalInput.from(SESSION_COLLAB_APPROVAL, WireJson.parse("""{"kind":"browser","url":null}""")))
    }

    @Test
    fun `browser tools are the nine the server serves`() {
        assertEquals(9, BROWSER_TOOLS.size)
        assertTrue(isBrowserTool("browser_snapshot"))
        assertEquals(false, isBrowserTool("browser_eval"))
    }
}
