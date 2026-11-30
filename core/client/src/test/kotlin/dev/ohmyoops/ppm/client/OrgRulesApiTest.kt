package dev.ohmyoops.ppm.client

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** `/api/org/rules` (routes/org-rules.ts), as the Rules screen calls it. */
class OrgRulesApiTest {
    private fun <T> withServer(vararg responses: MockResponse, block: suspend (MockWebServer, ApiClient) -> T): T = runBlocking {
        val server = MockWebServer()
        responses.forEach(server::enqueue)
        server.start()
        try {
            block(server, ApiClient(server.url("/"), "t"))
        } finally {
            server.close()
        }
    }

    private fun ok(data: String) = MockResponse.Builder().code(200).body("""{"ok":true,"data":$data}""").build()
    private fun refused(code: Int, message: String) = MockResponse.Builder().code(code).body("""{"ok":false,"error":"$message"}""").build()

    private val layer = """{"scope":{"kind":"project","id":"/p"},"label":"Project ppm","who":"Everyone working in ppm","edit":"You",
        "approved":"- a","added":["- b"],"accepted":"- a\n- b","lines":2,"bytes":7,
        "held":{"hash":"h1","proposed":"- a","added":[],"removed":["- b"]},"lastChange":{"at":5,"actor":"user","change":"user_edit"},"future":1}"""

    private val merged = """{"view":{"subject":{"kind":"agent","sessionId":"s1","name":"Reviewer","projectName":"ppm"},
        "layers":[{"scope":{"kind":"global","id":"*"},"label":"Global","who":"Every agent, every project","edit":"Only you","approved":"","added":[],"accepted":"","lines":0,"bytes":0,"held":null,"lastChange":null},$layer],
        "text":"PPM rules…","lines":2,"bytes":40}}"""

    @Test
    fun `the merged view of a chat is read field by field`() = withServer(ok(merged)) { server, api ->
        val view = api.orgRulesMerged(sessionId = "s1")
        assertEquals("/api/org/rules/merged?session=s1", server.takeRequest().target)
        assertEquals("Reviewer", view.subject.name)
        assertEquals(listOf("global", "project"), view.layers.map { it.scope.kind })
        val p = view.layers[1]
        assertEquals(OrgRuleScope("project", "/p"), p.scope)
        assertEquals(listOf("- b"), p.added)
        assertEquals("- a\n- b", p.accepted)
        assertEquals(OrgRulesHeldChange("h1", "- a", emptyList(), listOf("- b")), p.held)
        assertEquals(OrgRulesLastChange(5, "user", "user_edit"), p.lastChange)
        assertNull(view.layers[0].held)
        assertEquals(2, view.lines)
    }

    @Test
    fun `a project is asked for by name when no chat is named`() = withServer(ok(merged)) { server, api ->
        api.orgRulesMerged(project = "my app")
        assertEquals("/api/org/rules/merged?project=my%20app", server.takeRequest().target)
    }

    @Test
    fun `a layer is addressed by kind and id in the query`() = withServer(
        ok("""{"detail":{"layer":$layer,"history":[{"id":3,"scope":{"kind":"project","id":"/p"},"text":"- a","change":"approved","actor":"user","at":9}],"receivers":{"agents":2,"childChats":1,"names":["A","B"]}}}"""),
    ) { server, api ->
        val detail = api.orgRulesLayer(OrgRuleScope.GLOBAL.copy(kind = "project", id = "/p"))
        val url = server.takeRequest().url
        assertEquals("/api/org/rules/layer", url.encodedPath)
        assertEquals("project", url.queryParameter("kind"))
        assertEquals("/p", url.queryParameter("id"))
        assertEquals(OrgRulesReceivers(2, 1, listOf("A", "B")), detail.receivers)
        assertEquals("approved", detail.history.single().change)
    }

    @Test
    fun `saving and deciding send the layer's address`() = withServer(ok("""{"layer":$layer}"""), ok("""{"layer":$layer}""")) { server, api ->
        api.saveOrgRulesLayer(OrgRuleScope.GLOBAL, "- x")
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("""{"kind":"global","id":"*","text":"- x"}""", put.body?.utf8())
        api.decideOrgRulesLayer(OrgRuleScope("self", "s1"), approve = false, hash = "h1")
        val post = server.takeRequest()
        assertEquals("/api/org/rules/layer/decision", post.target)
        assertEquals("""{"kind":"self","id":"s1","action":"revert","hash":"h1"}""", post.body?.utf8())
    }

    @Test
    fun `an older layer with no accepted text gets one from its approved and added lines`() {
        val old = OrgRulesLayerView.from(kotlinx.serialization.json.Json.parseToJsonElement("""{"scope":{"kind":"self","id":"s"},"approved":"- a","added":["- b"]}"""))!!
        assertEquals("- a\n- b", old.accepted)
    }

    @Test
    fun `a chart that is off answers 409 with its reason`() = withServer(refused(409, "The agent org chart is turned off")) { _, api ->
        try {
            api.orgRulesMerged(sessionId = "s1")
            fail()
        } catch (e: PpmError) {
            assertEquals("The agent org chart is turned off", orgRulesErrorText(e))
        }
    }

    @Test
    fun `a chat no rules apply to says why, an older server says to update`() = withServer(
        refused(404, "No rules apply to that chat"),
        refused(404, "Not found"),
    ) { _, api ->
        try {
            api.orgRulesMerged(sessionId = "x")
            fail()
        } catch (e: PpmError) {
            assertEquals("No rules apply to that chat", orgRulesErrorText(e))
        }
        try {
            api.orgRulesLayer(OrgRuleScope.GLOBAL)
            fail()
        } catch (e: PpmError) {
            assertEquals(ORG_RULES_UNSUPPORTED, orgRulesErrorText(e))
            assertTrue(orgUnsupported(e))
        }
    }
}
