package dev.ohmyoops.ppm.client

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.TimeUnit

/** `GET /api/accounts/usage[?refresh=1]`, as `getAllAccountUsages` sends it (ppm/51: the refresh button asks Anthropic). */
class AccountUsageRefreshApiTest {
    private fun json(body: String) =
        MockResponse.Builder().code(200).addHeader("Content-Type", "application/json").body(body).build()

    private fun <T> withServer(block: suspend (MockWebServer, ApiClient) -> T): T = runBlocking {
        val server = MockWebServer()
        server.start()
        try { block(server, ApiClient(server.url("/"), "t")) } finally { server.close() }
    }

    @Test fun `a plain read asks for the stored readings only`() = withServer { server, api ->
        server.enqueue(json("""{"ok":true,"data":[]}"""))
        api.accountUsages()
        val request = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("/api/accounts/usage", request.url.encodedPath)
        assertNull(request.url.queryParameter("refresh"))
    }

    @Test fun `a refresh asks the server to read Anthropic first`() = withServer { server, api ->
        server.enqueue(json("""{"ok":true,"data":[]}"""))
        api.accountUsages(refresh = true)
        val request = server.takeRequest(2, TimeUnit.SECONDS)!!
        assertEquals("/api/accounts/usage", request.url.encodedPath)
        assertEquals("1", request.url.queryParameter("refresh"))
    }
}
