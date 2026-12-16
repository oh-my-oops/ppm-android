package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.ASSISTANT_PROJECT_NAME
import dev.ohmyoops.ppm.protocol.ChatClientMessage
import dev.ohmyoops.ppm.protocol.SessionInfo
import dev.ohmyoops.ppm.protocol.TabCloseResult
import dev.ohmyoops.ppm.protocol.TabsDevice
import dev.ohmyoops.ppm.protocol.TabsRequest
import dev.ohmyoops.ppm.protocol.TabsResult
import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** `tabs_request` on the chat socket (`list_tabs` / `close_tabs`): every request is answered on it, by the device or with why not. */
class TabsAnswerTest {
    private class Server : Dispatcher() {
        val sockets = LinkedBlockingQueue<WebSocket>()
        val received = LinkedBlockingQueue<String>()

        override fun dispatch(request: RecordedRequest): MockResponse = when {
            request.headers["Upgrade"].equals("websocket", ignoreCase = true) -> MockResponse.Builder().webSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) { sockets.put(webSocket) }
                    override fun onMessage(webSocket: WebSocket, text: String) { received.put(text) }
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }
                },
            ).build()
            request.target.contains("/messages") -> MockResponse.Builder().body("""{"ok":true,"data":{"messages":[],"start":0,"total":0}}""").build()
            else -> MockResponse.Builder().code(404).build()
        }
    }

    private fun withChat(project: String = "p", block: suspend CoroutineScope.(Server, WebSocket, ChatController) -> Unit) = runBlocking {
        val dispatcher = Server()
        val server = MockWebServer()
        server.dispatcher = dispatcher
        server.start()
        try {
            val chat = ChatController(ApiClient(server.url("/"), "t"), project, SessionInfo(id = "s-1", providerId = "mock", title = ""), this)
            chat.start()
            val socket = withContext(Dispatchers.IO) { dispatcher.sockets.poll(3, TimeUnit.SECONDS) } ?: fail("no socket") as Nothing
            assertEquals(ChatClientMessage.Ready.json.toString(), dispatcher.next())
            block(dispatcher, socket, chat)
            chat.stop()
        } finally {
            server.close()
        }
    }

    private suspend fun Server.next(): String? = withContext(Dispatchers.IO) { received.poll(3, TimeUnit.SECONDS) }

    private val list = """{"type":"tabs_request","requestId":"t1","op":"list"}"""
    private val close = """{"type":"tabs_request","requestId":"t2","op":"close","tabIds":["a"],"busyTerminals":[],"drafts":["s-9"]}"""
    private val device = TabsDevice("PPM app on Android", "phone")

    @Test fun `with no answerer the request is refused at once`() = withChat { server, socket, _ ->
        socket.send(list)
        assertEquals(WireJson.parse(TabsResult.Failed("t1", ChatController.TABS_UNSUPPORTED).json.toString()), server.next()?.let(WireJson::parse))
    }

    @Test fun `the answerer's result goes back under the request's id`() = withChat { server, socket, chat ->
        val asked = mutableListOf<TabsRequest>()
        chat.tabsAnswerer = { request ->
            asked += request
            TabsResult.Closed(request.requestId, device, listOf(TabCloseResult("a", "closed")))
        }
        socket.send(close)
        assertEquals(
            WireJson.parse("""{"type":"tabs_result","requestId":"t2","ok":true,"device":{"label":"PPM app on Android","layout":"phone"},"results":[{"tabId":"a","outcome":"closed"}]}"""),
            server.next()?.let(WireJson::parse),
        )
        assertEquals(listOf(TabsRequest("t2", "close", listOf("a"), emptySet(), setOf("s-9"))), asked)
    }

    @Test fun `an answerer that throws is a failure saying why`() = withChat { server, socket, chat ->
        chat.tabsAnswerer = { throw IllegalStateException("No panel here") }
        socket.send(list)
        assertEquals(WireJson.parse("""{"type":"tabs_result","requestId":"t1","ok":false,"error":"No panel here"}"""), server.next()?.let(WireJson::parse))
    }

    @Test fun `the PPM Assistant's own chat never lists or closes tabs`() = withChat(ASSISTANT_PROJECT_NAME) { server, socket, chat ->
        var called = false
        chat.tabsAnswerer = {
            called = true
            TabsResult.Failed(it.requestId, "x")
        }
        socket.send(list)
        assertEquals(WireJson.parse(TabsResult.Failed("t1", ChatController.TABS_NOT_FOR_ASSISTANT).json.toString()), server.next()?.let(WireJson::parse))
        assertEquals(false, called)
    }
}
