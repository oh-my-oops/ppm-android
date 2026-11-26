package dev.ohmyoops.ppm.state.webbrowser

import dev.ohmyoops.ppm.protocol.webbrowser.KeyModifiers
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserClientMessage
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserFrame
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserServerMessage
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserTabInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class WebBrowserStateTest {
    private fun tab(id: String, url: String = "https://example.com/a", title: String = "") =
        WebBrowserTabInfo(id, url, title, loading = false, canBack = false, canForward = false, ai = false)

    @Test
    fun `server messages update the view as the web's onMessage does`() {
        var s = WebBrowserViewState()
        s = s.reduce(WebBrowserServerMessage.Error("start-failed", "boom")).first
        s = s.reduce(WebBrowserServerMessage.Status("starting", null, 0, null, null)).first
        assertEquals("boom", s.error?.message)
        s = s.reduce(WebBrowserServerMessage.Status("running", 900, 1, 123L, null)).first
        assertNull(s.error)
        s = s.reduce(WebBrowserServerMessage.Dialog("d1", "alert", "o", "m", "")).first
        s = s.reduce(WebBrowserServerMessage.DialogClosed("other")).first
        assertEquals("d1", s.dialog?.id)
        s = s.reduce(WebBrowserServerMessage.DialogClosed("d1")).first
        assertNull(s.dialog)
        repeat(25) { s = s.reduce(WebBrowserServerMessage.Download("x$it", "f", 10, 10, "done")).first }
        s = s.reduce(WebBrowserServerMessage.Download("x24", "f", 10, 10, "canceled")).first
        assertEquals(20, s.downloads.size)
        assertEquals("canceled", s.downloads.first().state)
        assertEquals(19, s.doneDownloads)
        val (same, copied) = s.reduce(WebBrowserServerMessage.ClipboardCopy("hello"))
        assertEquals(s, same)
        assertEquals("hello", copied)
    }

    @Test
    fun `the covering screen follows the web's order`() {
        val base = WebBrowserViewState(conn = WebBrowserConn.OPEN, browser = "running")
        assertNull(webBrowserScreen(base))
        assertEquals(WebBrowserScreen.ElsewhereInUse, webBrowserScreen(base.copy(isController = false)))
        assertEquals(WebBrowserScreen.Starting, webBrowserScreen(base.copy(browser = null)))
        assertEquals(WebBrowserScreen.Starting, webBrowserScreen(base.copy(conn = WebBrowserConn.CONNECTING)))
        assertEquals(WebBrowserScreen.Disconnected("bye"), webBrowserScreen(base.copy(conn = WebBrowserConn.CLOSED, connError = "bye")))
        assertEquals(
            WebBrowserScreen.Stopped(true, "It stops by itself after a while unused, to give its memory back."),
            webBrowserScreen(base.copy(browser = "crashed")),
        )
        val failed = webBrowserScreen(base.copy(browser = "stopped", error = WebBrowserError("not-decided", "Turn it on first"))) as WebBrowserScreen.Failed
        assertEquals("The web browser is not turned on", failed.title)
        assertTrue(failed.offerSettings)
        val other = webBrowserScreen(base.copy(browser = "stopped", error = WebBrowserError("weird", "x"))) as WebBrowserScreen.Failed
        assertEquals("The browser could not start", other.title)
        assertEquals(false, other.offerSettings)
        // An error while the browser runs does not cover the page.
        assertNull(webBrowserScreen(base.copy(error = WebBrowserError("no-browser", "x"))))
    }

    @Test
    fun `words for the status line, tabs, downloads and blocks`() {
        assertEquals("RAM 1.5 GB · 2 tabs · stops after 10 min unused", webBrowserStatusLine(1536, 2, 600_000L, now = 0))
        assertEquals("RAM 512 MB · 1 tab", webBrowserStatusLine(512, 1, null))
        assertEquals("0 tabs · stops after 1 min unused", webBrowserStatusLine(null, 0, 10L, now = 0))
        assertEquals("New tab", webBrowserTabLabel(tab("a", "about:blank")))
        assertEquals("example.com", webBrowserTabLabel(tab("a")))
        assertEquals("localhost:5173", webBrowserTabLabel(tab("a", "http://localhost:5173/x")))
        assertEquals("Title", webBrowserTabLabel(tab("a", title = "Title")))
        assertEquals("1.5 MB", webBrowserBytes(1_572_864))
        assertEquals("2 KB", webBrowserBytes(2048))
        assertEquals("300 KB…", webBrowserDownloadLine(WebBrowserServerMessage.Download("d", "n", null, 307_200, "progress")))
        assertEquals("that is PPM itself", blockedReasonText("own-port"))
        assertEquals("AI is using the browser (Fix login).", webBrowserAiLine(WebBrowserServerMessage.Ai(true, "Fix login", false)))
        assertEquals("You took the browser back from the AI.", webBrowserAiLine(WebBrowserServerMessage.Ai(false, null, true)))
        assertNull(webBrowserAiLine(WebBrowserServerMessage.Ai(false, null, false)))
        assertEquals("", webBrowserAddressText(tab("a", "about:blank")))
    }

    @Test
    fun `keys with no character travel as keys, characters as text, Ctrl+V pastes`() {
        fun act(code: Int, down: Boolean = true, char: Int = 0, base: Int = 0, ctrl: Boolean = false, shift: Boolean = false) =
            webBrowserKeyAction(code, down, char, base, ctrl, alt = false, meta = false, shift = shift, repeat = false)

        assertEquals(WebBrowserKeyAction.Send(WebBrowserClientMessage.Key(true, "Enter", "Enter")), act(66))
        assertEquals(WebBrowserKeyAction.Send(WebBrowserClientMessage.Key(false, "Backspace", "Backspace")), act(67, down = false))
        assertEquals(WebBrowserKeyAction.Type("a"), act(29, char = 'a'.code))
        assertNull(act(29, down = false, char = 'a'.code))
        assertEquals(WebBrowserKeyAction.Paste, act(50, ctrl = true))
        assertNull(act(50, down = false, ctrl = true))
        val copy = act(31, char = 0, base = 'c'.code, ctrl = true) as WebBrowserKeyAction.Send
        assertEquals("c", copy.message.key)
        assertEquals("KeyC", copy.message.code)
        assertEquals(KeyModifiers(ctrl = true), copy.message.modifiers)
        assertTrue(copy.copies)
        val selectAll = act(29, base = 'A'.code, ctrl = true, shift = true) as WebBrowserKeyAction.Send
        assertEquals("A", selectAll.message.key)
        assertEquals(false, selectAll.copies)
        assertEquals("F5", (act(135) as WebBrowserKeyAction.Send).message.key)
        assertEquals(1, (act(59) as WebBrowserKeyAction.Send).message.location)
    }

    @Test
    fun `the keyboard's editor composes, commits and deletes as the web's text field`() {
        val sent = mutableListOf<WebBrowserClientMessage>()
        val ime = WebBrowserIme { sent += it }
        ime.setComposing("vie")
        ime.setComposing("việ")
        ime.commit("việt")
        assertEquals(
            listOf(WebBrowserClientMessage.Compose("vie", 3, 3), WebBrowserClientMessage.Compose("việ", 3, 3), WebBrowserClientMessage.Text("việt")),
            sent,
        )
        sent.clear()
        ime.setComposing("ab")
        ime.finish()
        assertEquals(WebBrowserClientMessage.Text("ab"), sent.last())
        sent.clear()
        ime.commit("\n")
        assertEquals(webBrowserKeyTap("Enter"), sent)
        sent.clear()
        ime.delete(2, 0)
        assertEquals(webBrowserKeyTap("Backspace") + webBrowserKeyTap("Backspace"), sent)
        sent.clear()
        ime.setComposing("x")
        ime.commit("")
        assertEquals(WebBrowserClientMessage.Compose("", 0, 0), sent.last())
        sent.clear()
        ime.blur()
        assertEquals(listOf<WebBrowserClientMessage>(WebBrowserClientMessage.RELEASE_ALL), sent)
    }

    @Test
    fun `pictures are decoded newest first off the delivering thread and each one is acked`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val acks = CopyOnWriteArrayList<Long>()
        val shown = CopyOnWriteArrayList<Long>()
        val gate = CountDownLatch(1)
        val started = CountDownLatch(1)
        val done = CountDownLatch(1)
        val decodeThreads = CopyOnWriteArrayList<String>()
        val decoder = LatestFrameDecoder(
            scope,
            decode = { f ->
                decodeThreads += Thread.currentThread().name
                if (f.seq == 1L) {
                    started.countDown()
                    gate.await(2, TimeUnit.SECONDS)
                }
                if (f.seq == 3L) null else f.seq
            },
            show = { v, _ -> shown += v },
            ack = { seq -> acks += seq; if (acks.size == 4) done.countDown() },
        )
        fun pic(seq: Long) = WebBrowserFrame.Picture(seq, 10, 10, ByteArray(0), 0, 0)
        decoder.push(pic(1))
        assertTrue(started.await(2, TimeUnit.SECONDS))
        decoder.push(pic(2))
        decoder.push(pic(3)) // replaces 2, which is acked as skipped
        decoder.push(pic(4)) // replaces 3
        gate.countDown()
        assertTrue(done.await(2, TimeUnit.SECONDS))
        assertEquals(listOf(2L, 3L, 1L, 4L), acks.toList())
        assertEquals(listOf(1L, 4L), shown.toList())
        assertEquals(2, decoder.drawn)
        assertTrue(decodeThreads.none { it == Thread.currentThread().name })
        scope.cancel()
    }
}
