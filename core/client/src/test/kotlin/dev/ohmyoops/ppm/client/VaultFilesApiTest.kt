package dev.ohmyoops.ppm.client

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** A vault item's files (`vault-client.ts`): upload, open, rename, delete. */
class VaultFilesApiTest {
    private fun withServer(vararg responses: MockResponse, block: suspend (MockWebServer, ApiClient) -> Unit) = runBlocking {
        val server = MockWebServer()
        responses.forEach(server::enqueue)
        server.start()
        try {
            block(server, ApiClient(server.url("/"), "tok"))
        } finally {
            server.close()
        }
    }

    private fun ok(data: String) = MockResponse.Builder().body("""{"ok":true,"data":$data}""").build()

    private fun json(text: String?) = Json.parseToJsonElement(text!!)

    private val meta = """{"id":"f1","itemId":"i1","label":"Passport","type":"image/jpeg","size":2048,"createdAt":1,"updatedAt":2}"""

    @Test
    fun `an upload is a multipart form with the file, the handle, the label and the password`() = withServer(ok(meta)) { server, api ->
        val bytes = byteArrayOf(1, 2, 3, 4)
        val saved = api.vaultUploadFile("i 1", bytes, "scan.jpg", "image/jpeg", "Passport", "pw")
        assertEquals("f1", saved?.id)
        assertEquals(2048L, saved?.size)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/vault/items/i%201/files", request.target)
        assertTrue(request.headers["Content-Type"]!!.startsWith("multipart/form-data"))
        val body = request.body!!.utf8()
        assertTrue(body.contains("""name="file"; filename="scan.jpg""""))
        assertTrue(body.contains("""name="handle""""))
        val parts = body.split("--").associate { part -> Regex("""name="([^"]+)"""").find(part)?.groupValues?.get(1) to part.substringAfter("\r\n\r\n").trimEnd() }
        assertEquals("Passport", parts["label"])
        assertEquals("pw", parts["password"])
        assertEquals(VAULT_SETTINGS_HANDLE, parts["handle"])
    }

    @Test
    fun `an upload with no label and no password sends neither`() = withServer(ok(meta)) { server, api ->
        api.vaultUploadFile("i1", byteArrayOf(9), "a.pdf", "application/pdf", " ", null)
        val body = server.takeRequest().body!!.utf8()
        assertFalse(body.contains("""name="label""""))
        assertFalse(body.contains("""name="password""""))
    }

    @Test
    fun `opening a file answers its bytes, its original name and its type`() = withServer(
        MockResponse.Builder()
            .body(Buffer().write(byteArrayOf(7, 8, 9)))
            .addHeader("Content-Type", "application/pdf; charset=binary")
            .addHeader("Content-Disposition", "attachment; filename*=UTF-8''H%C3%B3a%20%C4%91%C6%A1n+1.pdf")
            .build(),
    ) { server, api ->
        val file = api.vaultOpenFile("f/1", "pw", download = true)
        assertArrayEquals(byteArrayOf(7, 8, 9), file.bytes)
        assertEquals("Hóa đơn+1.pdf", file.fileName)
        assertEquals("application/pdf", file.type)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/vault/files/f%2F1/content", request.target)
        assertEquals(json("""{"handle":"$VAULT_SETTINGS_HANDLE","password":"pw","download":true}"""), json(request.body!!.utf8()))
    }

    @Test
    fun `a refused open is the server's own message`() = withServer(
        MockResponse.Builder().code(403).body("""{"ok":false,"error":"Wrong password."}""").build(),
    ) { _, api ->
        try {
            api.vaultOpenFile("f1", "bad")
            fail("expected a refusal")
        } catch (error: PpmError.Server) {
            assertEquals("Wrong password.", error.serverMessage)
        }
    }

    @Test
    fun `rename is a PATCH and delete a POST, each with the handle`() = withServer(ok("{}"), ok("{}")) { server, api ->
        api.vaultRenameFile("f1", "Bill", null)
        val rename = server.takeRequest()
        assertEquals("PATCH", rename.method)
        assertEquals("/api/vault/files/f1", rename.target)
        assertEquals(json("""{"label":"Bill","handle":"$VAULT_SETTINGS_HANDLE"}"""), json(rename.body!!.utf8()))

        api.vaultDeleteFile("f1", "pw")
        val delete = server.takeRequest()
        assertEquals("POST", delete.method)
        assertEquals("/api/vault/files/f1/delete", delete.target)
        assertEquals(json("""{"handle":"$VAULT_SETTINGS_HANDLE","password":"pw"}"""), json(delete.body!!.utf8()))
    }

    @Test
    fun `a file name comes only from the encoded form, else it is file`() {
        assertEquals("scan.jpg", vaultFileNameOf("inline; filename*=UTF-8''scan.jpg"))
        assertEquals("file", vaultFileNameOf("inline; filename=\"scan.jpg\""))
        assertEquals("file", vaultFileNameOf(null))
        assertEquals("file", vaultFileNameOf("inline; filename*=UTF-8''%E0%A4"))
        assertEquals("file", vaultFileNameOf("inline; filename*=UTF-8''a%G1"))
    }
}
