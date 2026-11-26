package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.AssistantSettingsView
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.assistantPermissionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/** Full or Ask (`use-assistant-permission-mode.ts`): read, followed from `/ws/global`, saved with only its key changed. */
class AssistantPermissionModeTest {
    private class Routes(var settings: String) : Dispatcher() {
        val puts = CopyOnWriteArrayList<String>()
        override fun dispatch(request: RecordedRequest): MockResponse {
            val line = request.method + " " + request.target
            if (line.startsWith("GET /api/assistant/settings")) return ok("""{"settings":$settings}""")
            if (line.startsWith("PUT /api/assistant/settings")) {
                val body = request.body!!.utf8()
                puts += body
                settings = body
                return ok("""{"settings":$body}""")
            }
            return MockResponse.Builder().code(404).build()
        }

        private fun ok(data: String) = MockResponse.Builder().body("""{"ok":true,"data":$data}""").build()
    }

    private fun withStore(settings: String, block: suspend (AssistantStore, Routes) -> Unit) = runBlocking {
        val routes = Routes(settings)
        val server = MockWebServer()
        server.dispatcher = routes
        server.start()
        val job = Job()
        try {
            block(AssistantStore(ApiClient(server.url("/"), "t"), CoroutineScope(coroutineContext + job)), routes)
        } finally {
            job.cancel()
            server.close()
        }
    }

    private suspend fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 3_000
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) fail("timed out waiting for $what")
            delay(10)
        }
    }

    @Test
    fun `an unknown or missing mode is not chosen yet`() {
        assertEquals("full", assistantPermissionMode("full"))
        assertEquals("ask", assistantPermissionMode("ask"))
        assertEquals("unset", assistantPermissionMode(null))
        assertEquals("unset", assistantPermissionMode("bypass"))
        val view = AssistantSettingsView.from(WireJson.parse("""{"permission_mode":"full","db_write_connections":[3,7],"settings_tools":true}"""))
        assertEquals("full", view.permissionMode)
        assertEquals(listOf(3, 7), view.dbWriteConnections)
        assertTrue(view.settingsTools)
        val old = AssistantSettingsView.from(WireJson.parse("{}"))
        assertEquals("unset", old.permissionMode)
        assertFalse(old.settingsTools)
    }

    @Test
    fun `the mode is read, follows the event, and is saved naming only itself`() = withStore(
        """{"default_provider":"claude","permission_mode":"ask","act_on_own":true,"db_write_connections":[2],"digest":{"enabled":true,"time":"08:00"}}""",
    ) { store, routes ->
        assertNull(store.view.value.permissionMode)
        store.refreshPermissionMode()
        waitFor("the mode") { store.view.value.permissionMode == "ask" }

        store.handleEvent("assistant:permission-mode", WireJson.parse("""{"type":"assistant:permission-mode","mode":"full"}"""))
        assertEquals("full", store.view.value.permissionMode)
        store.handleEvent("assistant:permission-mode", WireJson.parse("""{"type":"assistant:permission-mode","mode":null}"""))
        assertEquals("unset", store.view.value.permissionMode)

        assertNull(store.setPermissionMode("full"))
        assertEquals("full", store.view.value.permissionMode)
        val body = WireJson.parse(routes.puts.single()).toString()
        assertTrue(body, body.contains("\"permission_mode\":\"full\""))
        // Keys other panes save are left out, so the server keeps what they hold.
        assertFalse(body, body.contains("act_on_own"))
        assertFalse(body, body.contains("db_write_connections"))
        assertFalse(body, body.contains("digest"))
        assertTrue(body, body.contains("default_provider"))
    }
}
