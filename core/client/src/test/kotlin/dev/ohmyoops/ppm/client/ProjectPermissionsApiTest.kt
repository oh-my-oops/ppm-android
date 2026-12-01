package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.ApprovalStrictness
import dev.ohmyoops.ppm.protocol.ProjectPermissions
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/** Project menu → Permissions and Settings → Approvals' Bypass switch (`/api/projects/:name/settings`, `/api/approval-rules/hard-limits-in-bypass`). */
class ProjectPermissionsApiTest {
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

    @Test
    fun `reads a project's permission keys from its settings, its name escaped`() = withServer(
        ok("""{"defaultPermissionMode":"plan","approvalStrictness":"strict","productionHosts":["db.example.com"],"theme":"x"}"""),
    ) { server, api ->
        val read = api.projectPermissions("my app")
        assertEquals("/api/projects/my%20app/settings", server.takeRequest().target)
        assertEquals(ProjectPermissions("plan", null, ApprovalStrictness.STRICT, emptyList(), listOf("db.example.com")), read)
    }

    @Test
    fun `saves the mode, strictness and markers, and the provider's default as null`() = withServer(ok("{}"), ok("{}")) { server, api ->
        api.saveProjectPermissions("web", "bypassPermissions", ApprovalStrictness.RELAXED, listOf("prod"), listOf("db.example.com"))
        val first = server.takeRequest()
        assertEquals("PATCH", first.method)
        assertEquals("/api/projects/web/settings", first.target)
        assertEquals(
            Json.parseToJsonElement("""{"defaultPermissionMode":"bypassPermissions","approvalStrictness":"relaxed","productionKeywords":["prod"],"productionHosts":["db.example.com"]}"""),
            Json.parseToJsonElement(first.body!!.utf8()),
        )
        api.saveProjectPermissions("web", null, ApprovalStrictness.BALANCED, emptyList(), emptyList())
        assertEquals(
            Json.parseToJsonElement("""{"defaultPermissionMode":null,"approvalStrictness":"balanced","productionKeywords":[],"productionHosts":[]}"""),
            Json.parseToJsonElement(server.takeRequest().body!!.utf8()),
        )
    }

    @Test
    fun `revokes the Bypass approval with a null, and sets the Bypass switch`() = withServer(ok("{}"), ok("""{"hardLimitsInBypass":true}""")) { server, api ->
        api.revokeProjectBypass("web")
        val revoke = server.takeRequest()
        assertEquals("PATCH", revoke.method)
        assertEquals(Json.parseToJsonElement("""{"bypassApproval":null}"""), Json.parseToJsonElement(revoke.body!!.utf8()))
        api.setHardLimitsInBypass(true)
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/api/approval-rules/hard-limits-in-bypass", put.target)
        assertEquals(Json.parseToJsonElement("""{"enabled":true}"""), Json.parseToJsonElement(put.body!!.utf8()))
    }

    @Test
    fun `a server without the route is a 404 the dialog shows`() = withServer(
        MockResponse.Builder().code(404).body("""{"ok":false,"error":"Not found"}""").build(),
    ) { _, api ->
        try {
            api.projectPermissions("web")
            fail("expected a failure")
        } catch (e: PpmError) {
            // Shown in the dialog, which saves nothing.
        }
    }
}
