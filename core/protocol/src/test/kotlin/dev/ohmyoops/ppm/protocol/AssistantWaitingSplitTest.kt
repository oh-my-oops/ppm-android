package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantWaitingSplitTest {
    private fun read(json: String) = AssistantWaiting.from(Json.parseToJsonElement(json))

    @Test
    fun readsTheSplitByKind() {
        val w = read("""{"total":6,"byProject":{"web":6},"decisions":3,"reports":2,"replies":1}""")
        assertEquals(listOf(6, 3, 2, 1), listOf(w.total, w.decisions, w.reports, w.replies))
    }

    @Test
    fun aServerThatDoesNotSplitCountsEverythingAsDecisions() {
        val w = read("""{"total":4,"byProject":{"web":4}}""")
        assertEquals(listOf(4, 0, 0), listOf(w.decisions, w.reports, w.replies))
    }
}
