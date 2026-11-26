package dev.ohmyoops.ppm.state.webbrowser

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.openWebBrowserSocket
import dev.ohmyoops.ppm.client.webBrowserSessionNonce
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserClientMessage
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserFrame
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserServerMessage
import dev.ohmyoops.ppm.protocol.webbrowser.decodeWebBrowserFrame
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import kotlin.math.roundToLong

/**
 * One viewer's connection to PPM's browser (`web-browser-client.ts` + the state half of
 * `use-web-browser-connection.ts`): mints a nonce, opens `/ws/web-browser`, presents the nonce
 * first, then sends input and receives pictures, sound and state.
 *
 * Everything the socket delivers is handled on OkHttp's reader thread: state goes into [state]
 * (a thread-safe flow the UI collects), pictures and sound to [onPicture] / [onSound], which hand
 * them on to decoders of their own. Nothing here runs on, or waits for, the UI thread.
 *
 * Reconnects only when asked ([connect] again): the server treats the newest viewer as the one in
 * control, so reconnecting in the background would take control away from the device in use.
 */
class WebBrowserSession(
    private val scope: CoroutineScope,
    private val mintNonce: suspend () -> String,
    private val openSocket: (WebSocketListener) -> WebSocket,
    private val onPicture: (WebBrowserFrame.Picture) -> Unit = {},
    private val onSound: (WebBrowserFrame.Sound) -> Unit = {},
    private val onClipboard: (String) -> Unit = {},
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    constructor(
        api: ApiClient,
        scope: CoroutineScope,
        onPicture: (WebBrowserFrame.Picture) -> Unit = {},
        onSound: (WebBrowserFrame.Sound) -> Unit = {},
        onClipboard: (String) -> Unit = {},
    ) : this(scope, { api.webBrowserSessionNonce() }, { api.openWebBrowserSocket(it) }, onPicture, onSound, onClipboard)

    private val mutable = MutableStateFlow(WebBrowserViewState())
    val state: StateFlow<WebBrowserViewState> = mutable.asStateFlow()

    private val lock = Any()
    private var generation = 0
    private var socket: WebSocket? = null
    private var opening: Job? = null
    private var open = false
    private var lastInputAt = 0L

    /** Smoothed time from an input to the next picture, in ms; what the "On host" chip shows. */
    @Volatile
    var latencyMs: Long? = null
        private set

    fun patch(change: (WebBrowserViewState) -> WebBrowserViewState) = mutable.update(change)

    fun connect() {
        val gen = synchronized(lock) {
            dropSocket()
            ++generation
        }
        patch { it.copy(conn = WebBrowserConn.CONNECTING, connError = null) }
        opening = scope.launch {
            val nonce = try {
                mintNonce()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current(gen)) patch { it.copy(conn = WebBrowserConn.ERROR, connError = errorText(e)) }
                return@launch
            }
            synchronized(lock) {
                if (generation != gen) return@launch
                socket = openSocket(Listener(gen, nonce))
            }
        }
    }

    /** Closes the socket for good (the view went away or out of sight); [connect] opens a new one. */
    fun close() {
        synchronized(lock) {
            generation++
            dropSocket()
        }
        patch { it.copy(conn = WebBrowserConn.IDLE) }
    }

    val isOpen: Boolean get() = synchronized(lock) { open }

    /** Sends [msg] while the socket is open; false otherwise (dropped, as the web's `send`). */
    fun send(msg: WebBrowserClientMessage): Boolean {
        val ws = synchronized(lock) {
            if (!open) return false
            if (msg.isInput && lastInputAt == 0L) lastInputAt = nowMs()
            socket
        } ?: return false
        return ws.send(msg.encode())
    }

    private fun dropSocket() {
        opening?.cancel()
        opening = null
        open = false
        lastInputAt = 0L
        socket?.let { if (!it.close(1000, null)) it.cancel() }
        socket = null
    }

    private fun current(gen: Int) = synchronized(lock) { generation == gen }

    private fun errorText(e: Exception): String = when (e) {
        is PpmError.Server -> e.serverMessage
        else -> e.message ?: e.toString()
    }

    private inner class Listener(private val gen: Int, private val nonce: String) : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            synchronized(lock) {
                if (generation != gen) return
                open = true
            }
            webSocket.send(WebBrowserClientMessage.Auth(nonce).encode())
            patch { it.copy(conn = WebBrowserConn.OPEN, connError = null) }
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!current(gen)) return
            val msg = WebBrowserServerMessage.parse(text) ?: return
            var copied: String? = null
            mutable.update { s -> s.reduce(msg).also { copied = it.second }.first }
            copied?.let(onClipboard)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
            if (!current(gen)) return
            when (val frame = decodeWebBrowserFrame(bytes.toByteArray()) ?: return) {
                is WebBrowserFrame.Picture -> {
                    synchronized(lock) {
                        if (lastInputAt != 0L) {
                            val sample = nowMs() - lastInputAt
                            val prev = latencyMs
                            latencyMs = if (prev == null) sample else (prev * 0.7 + sample * 0.3).roundToLong()
                            lastInputAt = 0L
                        }
                    }
                    onPicture(frame)
                }
                is WebBrowserFrame.Sound -> onSound(frame)
            }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            closed(reason.ifEmpty { null })
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = closed(reason.ifEmpty { null })

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            closed(t.message?.takeIf { it.isNotBlank() })

        private fun closed(reason: String?) {
            synchronized(lock) {
                if (generation != gen || socket == null) return
                socket = null
                open = false
            }
            patch { it.copy(conn = WebBrowserConn.CLOSED, connError = reason) }
        }
    }
}
