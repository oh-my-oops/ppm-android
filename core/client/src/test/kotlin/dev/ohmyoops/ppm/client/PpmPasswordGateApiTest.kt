package dev.ohmyoops.ppm.client

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * The routes that now take PPM's password (`eab1476eb`): the password change, the connections export
 * and the Codex export, with the wrong-guess and locked-out answers; and the Windows helper's routes.
 */
class PpmPasswordGateApiTest {
    private fun json(body: String, status: Int = 200) =
        MockResponse.Builder().code(status).addHeader("Content-Type", "application/json").body(body).build()

    private fun <T> withServer(block: suspend (MockWebServer, ApiClient) -> T): T = runBlocking {
        val server = MockWebServer()
        server.start()
        try { block(server, ApiClient(server.url("/"), "t")) } finally { server.close() }
    }

    @Test fun `a password change carries the current password`() = withServer { server, api ->
        server.enqueue(json("""{"ok":true,"data":{"token":"new-one"}}"""))
        api.settingsChangePassword("new-one", "new-one", current = "old-one")
        val req = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("PUT", req.method)
        assertEquals("""{"password":"new-one","confirm":"new-one","current":"old-one"}""", req.body?.utf8())
    }

    @Test fun `a wrong current password and a lock come back as the server's words`() = withServer { server, api ->
        server.enqueue(json("""{"ok":false,"error":"Current password is wrong"}""", 403))
        server.enqueue(json("""{"ok":false,"error":"Too many wrong PPM passwords. Try again in 5 min."}""", 429))
        for ((status, text) in listOf(403 to "Current password is wrong", 429 to "Too many wrong PPM passwords. Try again in 5 min.")) {
            try {
                api.settingsChangePassword("a", "a", current = "x")
                fail("expected a refusal")
            } catch (error: PpmError.Server) {
                assertEquals(status, error.status)
                assertEquals(text, error.message)
            }
        }
    }

    @Test fun `the connections export is a POST with PPM's password`() = withServer { server, api ->
        server.enqueue(json("""{"ok":true,"data":{"version":1,"exported_at":"x","connections":[]}}"""))
        val out = api.dbExportConnections("secret")
        val req = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("POST", req.method)
        assertEquals("/api/db/connections/export", req.url.encodedPath)
        assertEquals("""{"ppmPassword":"secret"}""", req.body?.utf8())
        assertEquals("1", out["version"].toString())
    }

    @Test fun `a wrong PPM password on the export is not retried as a GET`() = withServer { server, api ->
        server.enqueue(json("""{"ok":false,"error":"Wrong PPM password"}""", 403))
        try {
            api.dbExportConnections("nope")
            fail("expected a refusal")
        } catch (error: PpmError.Server) {
            assertEquals("Wrong PPM password", error.message)
        }
        assertEquals(1, server.requestCount)
    }

    @Test fun `an older server without the POST is asked with a GET`() = withServer { server, api ->
        server.enqueue(json("""{"ok":false,"error":"Not found"}""", 404))
        server.enqueue(json("""{"ok":true,"data":{"version":1,"exported_at":"x","connections":[{"name":"a"}]}}"""))
        val out = api.dbExportConnections("secret")
        server.takeRequest(2, TimeUnit.SECONDS)
        val second = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("GET", second.method)
        assertEquals("/api/db/connections/export", second.url.encodedPath)
        assertFalse(out["connections"].toString() == "[]")
    }

    @Test fun `the Codex export carries PPM's password only when there is one`() = withServer { server, api ->
        server.enqueue(json("""{"v":1}"""))
        server.enqueue(json("""{"v":1}"""))
        api.codexExportEncrypted("backup", ppmPassword = "ppm")
        assertEquals("""{"password":"backup","ppmPassword":"ppm"}""", server.takeRequest(2, TimeUnit.SECONDS)!!.body?.utf8())
        api.codexExportEncrypted("backup")
        assertEquals("""{"password":"backup"}""", server.takeRequest(2, TimeUnit.SECONDS)!!.body?.utf8())
    }

    @Test fun `the Windows helper's routes`() = withServer { server, api ->
        repeat(4) { server.enqueue(json("""{"ok":true,"data":{}}""")) }
        api.remoteDesktopHeadlessHelper()
        api.remoteDesktopHeadlessHelperStart("install")
        api.remoteDesktopRescue()
        api.remoteDesktopRescueConfirm()
        val seen = List(4) { server.takeRequest(2, TimeUnit.SECONDS)!!.let { "${it.method} ${it.url.encodedPath}" } }
        assertEquals(
            listOf(
                "GET /api/remote-desktop/headless-helper",
                "POST /api/remote-desktop/headless-helper/install",
                "GET /api/remote-desktop/headless-helper/rescue",
                "POST /api/remote-desktop/headless-helper/confirm",
            ),
            seen,
        )
    }
}
