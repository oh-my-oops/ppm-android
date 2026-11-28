package dev.ohmyoops.ppm.state.settings

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Spec waiting for your approval" (web 2f8b6b06e): its switch shows only for a server that knows
 * the event, because an older one refuses a save carrying an event key it does not know.
 */
class NotificationSpecReviewTest {
    private fun parse(text: String) = parseNotificationSettings(Json.parseToJsonElement(text))

    @Test
    fun `a server that knows spec_review shows its switch after Design review, and saves it`() {
        val s = parse("""{"events":{"done":true,"design_review":true,"spec_review":false,"memory":true},"delay_seconds":60}""")
        val keys = s.shownEventDefs().map { it.key }
        assertEquals(keys.indexOf("design_review") + 1, keys.indexOf("spec_review"))
        val def = s.shownEventDefs().first { it.key == "spec_review" }
        assertEquals("Spec waiting for your approval", def.label)
        assertEquals(
            "A spec chat submitted requirements, a design or tasks for you to approve. When the project's manager chat manages its specs, it gets 5 minutes to review the document first.",
            def.description,
        )
        assertEquals(false, s.events["spec_review"])
        val sent = s.copy(events = s.events + ("spec_review" to true)).toJsonPatch()["events"]!!.jsonObject
        assertEquals("true", sent["spec_review"].toString())
    }

    @Test
    fun `an older server's settings neither show nor send it`() {
        val s = parse("""{"events":{"done":true,"design_review":true,"memory":true}}""")
        assertFalse(s.shownEventDefs().any { it.key == "spec_review" })
        assertFalse("spec_review" in s.toJsonPatch()["events"]!!.jsonObject)
        // Nothing read yet: the defaults carry only the events every server knows.
        assertFalse("spec_review" in NotificationSettingsState().events)
        assertTrue(NotificationSettingsState().shownEventDefs().any { it.key == "design_review" })
    }
}
