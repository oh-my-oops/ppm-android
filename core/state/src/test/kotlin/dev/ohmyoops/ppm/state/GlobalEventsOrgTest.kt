package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/** What re-reads the agent org chart: `org:*` at once, a chat's live changes throttled by the reader. */
class GlobalEventsOrgTest {
    @Test
    fun `chart changes and live chat changes reach the chart, nothing else does`() {
        val events = GlobalEvents(ApiClient("http://127.0.0.1:9/".toHttpUrl(), "t"), CoroutineScope(Job()))
        val heard = mutableListOf<Boolean>()
        val off = events.onOrgEvent { heard += it }
        for (frame in listOf(
            """{"type":"org:changed","projects":["ppm"]}""",
            """{"type":"session:phase_changed","sessionId":"s1","phase":"running"}""",
            """{"type":"session:created","sessionId":"s2","projectName":"ppm"}""",
            """{"type":"session:link_changed"}""",
            """{"type":"session:collab_approval"}""",
            """{"type":"approvals:rules_changed"}""",
            """{"type":"git:changed","projectName":"ppm"}""",
        )) events.handle(WireJson.parse(frame))
        off()
        events.handle(WireJson.parse("""{"type":"org:changed","projects":[]}"""))
        assertEquals(listOf(false, true, true, true, true, true), heard)
    }
}
