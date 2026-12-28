package dev.ohmyoops.ppm.app.ui.assistant

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A scripted PPM server for the Assistant's screens: answers by the longest matching
 * "METHOD /path" prefix, records every request and its body, and a route may be changed mid-test.
 * A route answered by a lambda sees the request's body (a PUT that echoes what it saved).
 */
class ScriptedAssistantServer(routes: Map<String, String> = emptyMap()) {
    val server = MockWebServer()
    val asked = CopyOnWriteArrayList<String>()
    val bodies = CopyOnWriteArrayList<Pair<String, String>>()
    val routes = ConcurrentHashMap<String, (String) -> String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        for ((k, v) in routes) this.routes[k] = { v }
    }

    /** Takes a route away, so the server refuses that request. */
    fun forget(line: String) {
        routes.remove(line)
    }

    fun route(line: String, answer: String) {
        routes[line] = { answer }
    }

    fun route(line: String, answer: (String) -> String) {
        routes[line] = answer
    }

    fun bodyOf(prefix: String): String? = bodies.lastOrNull { it.first.startsWith(prefix) }?.second

    fun start(): ApiClient {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val line = request.method + " " + request.target
                asked += line
                val body = request.body?.utf8().orEmpty()
                bodies += line to body
                val key = routes.keys.filter { line.startsWith(it) }.maxByOrNull { it.length }
                    ?: return MockResponse.Builder().code(404).addHeader("Connection", "close").body("""{"ok":false,"error":"Not found"}""").build()
                return MockResponse.Builder().addHeader("Connection", "close").body("""{"ok":true,"data":""" + routes.getValue(key)(body) + "}").build()
            }
        }
        server.start()
        return ApiClient(server.url("/"), java.util.UUID.randomUUID().toString())
    }

    /** A model on this server with the Assistant's store started and read. */
    fun model(): Pair<AppModel, AssistantStore> {
        val api = start()
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = api
        val store = AssistantStore(api, scope)
        store.start()
        val deadline = System.currentTimeMillis() + 10_000
        while (store.view.value.let { it.open == null || it.cards == null } && System.currentTimeMillis() < deadline) Thread.sleep(10)
        model.assistant.use(store, emptyList())
        return model to store
    }

    fun stop() {
        scope.cancel()
        server.close()
    }

    companion object {
        fun card(id: String, kind: String, extra: String = "", status: String = "open", payload: String = "{}", project: String = "web") =
            """{"id":"$id","kind":"$kind","projectName":"$project","sessionId":"m1","title":"Title $id","body":"Body of $id",
                |"payload":$payload,"status":"$status","okOffered":true,"createdAt":1000,"updatedAt":1000$extra}""".trimMargin()

        /** What every Assistant screen reads at start, around [open] waiting cards. */
        fun base(open: List<String> = emptyList(), settings: String = """{"default_provider":"claude"}"""): Map<String, String> = mapOf(
            "GET /api/assistant/cards/open" to """{"cards":[""" + open.joinToString(",") + "]}",
            "GET /api/assistant/cards" to """{"cards":[""" + open.joinToString(",") + "]}",
            "GET /api/assistant/waiting" to """{"total":""" + open.size + ""","byProject":{"web":""" + open.size + "}}",
            "GET /api/assistant/managers" to """{"managers":[{"projectName":"web","projectPath":"/w","sessionId":"m1","providerId":"claude","phase":"idle","waiting":0}]}""",
            "GET /api/assistant/main-session" to """{"main":null}""",
            "GET /api/assistant/telegram" to """{"enabled":false,"running":false,"quietWhileInPpm":false,"chats":[]}""",
            "GET /api/assistant/settings" to """{"settings":$settings}""",
        )
    }
}
