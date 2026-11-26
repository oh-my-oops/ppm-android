package dev.ohmyoops.ppm.state.webbrowser

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.webbrowser.PointerButton
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserClientMessage
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserFrame
import dev.ohmyoops.ppm.protocol.webbrowser.encodeWebBrowserPicture
import dev.ohmyoops.ppm.protocol.webbrowser.encodeWebBrowserSound
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The viewer's connection against a fake `/api/web-browser/session` + `/ws/web-browser`. */
class WebBrowserSessionTest {
    private lateinit var server: MockWebServer
    private lateinit var scope: CoroutineScope
    private val received = LinkedBlockingQueue<String>()
    private var serverSocket: WebSocket? = null

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun nonce(value: String) = MockResponse.Builder()
        .addHeader("Content-Type", "application/json")
        .body("""{"ok":true,"data":{"nonce":"$value","wsPath":"/ws/web-browser"}}""")
        .build()

    /** A host that answers the nonce with hello, a status and one picture, and records everything else. */
    private fun host(onAuth: (WebSocket) -> Unit) = MockResponse.Builder().webSocketUpgrade(
        object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                serverSocket = webSocket
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                received += text
                if (text.contains("\"auth\"")) onAuth(webSocket)
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
            }
        },
    ).build()

    private fun take(): String = received.poll(3, TimeUnit.SECONDS) ?: error("nothing received")

    @Test
    fun `presents the nonce first, then reduces state and hands pictures and sound on`() = runBlocking {
        server.enqueue(nonce("n-1"))
        server.enqueue(
            host { ws ->
                ws.send("""{"type":"hello","tabs":[{"id":"t1","url":"about:blank","title":"","loading":false,"canBack":false,"canForward":false,"ai":false}],"activeTabId":"t1","limits":{"maxTabs":4,"idleStopMinutes":10,"fpsCap":30,"audio":true}}""")
                ws.send("""{"type":"status","state":"running","ramMB":700,"tabCount":1,"idleStopAt":null}""")
                ws.send("""{"type":"clipboard.copy","text":"copied"}""")
                ws.send(encodeWebBrowserPicture(5, 390, 700, byteArrayOf(1, 2, 3)).toByteString())
                ws.send(encodeWebBrowserSound(6, 24000, 1, byteArrayOf(0, 0)).toByteString())
            },
        )
        val pictures = LinkedBlockingQueue<WebBrowserFrame.Picture>()
        val sounds = LinkedBlockingQueue<WebBrowserFrame.Sound>()
        val clips = LinkedBlockingQueue<String>()
        val session = WebBrowserSession(
            ApiClient(server.url("/"), "tok"),
            scope,
            onPicture = { pictures += it },
            onSound = { sounds += it },
            onClipboard = { clips += it },
        )
        session.connect()

        val mint = server.takeRequest()
        assertEquals("POST", mint.method)
        assertEquals("/api/web-browser/session", mint.target)
        val upgrade = server.takeRequest()
        assertTrue(upgrade.target.startsWith("/ws/web-browser?token=tok"))
        assertEquals("""{"type":"auth","nonce":"n-1"}""", take())

        val running = withTimeout(3000) { session.state.first { it.browser == "running" && it.tabs.isNotEmpty() } }
        assertEquals(WebBrowserConn.OPEN, running.conn)
        assertEquals(true, running.audioAvailable)
        assertEquals(true, running.running)
        assertEquals(700L, running.ramMB)
        assertEquals(5L, pictures.poll(3, TimeUnit.SECONDS)!!.seq)
        assertEquals(24000, sounds.poll(3, TimeUnit.SECONDS)!!.sampleRate)
        assertEquals("copied", clips.poll(3, TimeUnit.SECONDS))

        assertTrue(session.send(WebBrowserClientMessage.Pointer(0.5, 0.5, PointerButton.LEFT, true, 1)))
        assertEquals("""{"type":"pointer","xFrac":0.5,"yFrac":0.5,"button":"left","down":true,"clickCount":1}""", take())
        assertTrue(session.send(WebBrowserClientMessage.FrameAck(5)))
        assertEquals("""{"type":"frame.ack","seq":5}""", take())

        // The host closes: the view says why, and nothing is sent any more.
        serverSocket!!.close(1008, "invalid or expired session nonce")
        val closed = withTimeout(3000) { session.state.first { it.conn == WebBrowserConn.CLOSED } }
        assertEquals("invalid or expired session nonce", closed.connError)
        assertEquals(false, session.send(WebBrowserClientMessage.RELOAD))
    }

    @Test
    fun `a refused nonce is an error with the server's words, and no socket is opened`() = runBlocking {
        server.enqueue(
            MockResponse.Builder().code(403).addHeader("Content-Type", "application/json")
                .body("""{"ok":false,"error":"The web browser is turned off","code":"disabled"}""").build(),
        )
        val session = WebBrowserSession(ApiClient(server.url("/"), "tok"), scope)
        session.connect()
        val failed = withTimeout(3000) { session.state.first { it.conn == WebBrowserConn.ERROR } }
        assertEquals("The web browser is turned off", failed.connError)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `close drops the socket and a new connect takes a fresh nonce`() = runBlocking {
        server.enqueue(nonce("n-1"))
        server.enqueue(host { })
        server.enqueue(nonce("n-2"))
        server.enqueue(host { })
        val session = WebBrowserSession(ApiClient(server.url("/"), "tok"), scope)
        session.connect()
        assertEquals("""{"type":"auth","nonce":"n-1"}""", take())
        withTimeout(3000) { session.state.first { it.conn == WebBrowserConn.OPEN } }
        session.close()
        assertEquals(WebBrowserConn.IDLE, session.state.value.conn)
        assertEquals(false, session.send(WebBrowserClientMessage.BACK))
        session.connect()
        assertEquals("""{"type":"auth","nonce":"n-2"}""", take())
        withTimeout(3000) { session.state.first { it.conn == WebBrowserConn.OPEN } }
        session.close()
    }
}
