package dev.ohmyoops.ppm.state.journal

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.state.GlobalEvents
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.util.Locale

/** `journal-format.ts` ("journal day formatting" in journal-tool-cards.test.ts) and the journal's `/ws/global` pushes. */
class JournalFormatTest {
    private val uk = Locale.UK

    @Test
    fun `names days without a zone moving them`() {
        assertEquals("Friday, 27 November 2026", journalDayTitle("2026-11-27", uk))
        assertEquals("Today", journalDayLabel("2026-11-27", "2026-11-27"))
        assertEquals("Yesterday", journalDayLabel("2026-11-26", "2026-11-27"))
        assertEquals("Fri 20", journalDayLabel("2026-11-20", "2026-11-27", uk))
        assertEquals("2026-02-28", shiftJournalDay("2026-03-01", -1))
        assertEquals("November 2026", journalMonthTitle("2026-11", uk))
        // Not a day: shown as it came.
        assertEquals("soon", journalDayTitle("soon", uk))
        assertEquals("soon", shiftJournalDay("soon", 1))
    }

    @Test
    fun `groups days by month in the order given`() {
        val groups = groupJournalByMonth(listOf("2026-12-01", "2026-11-30", "2026-11-02")) { it }
        assertEquals(listOf("2026-12" to 1, "2026-11" to 2), groups.map { it.first to it.second.size })
    }

    @Test
    fun `reads the chat links PPM writes into a page`() {
        assertEquals(JournalChatLink("my app", "claude", "abc-1"), parseJournalChatLink("/project/my%20app/chat/claude/abc-1"))
        assertEquals(JournalChatLink("demo", "claude", "abc-1"), parseJournalChatLink("/project/demo/chat/abc-1"))
        assertEquals(JournalChatLink("a+b", "codex", "x"), parseJournalChatLink("/project/a+b/chat/codex/x"))
        assertNull(parseJournalChatLink("https://example.com/project/demo/chat/x/y"))
        assertNull(parseJournalChatLink("/project/%E0%A4%A/chat/claude/x"))
        assertNull(parseJournalChatLink(null))
    }

    @Test
    fun `gives a change's time, with the date when not today`() {
        val now = LocalDateTime.of(2026, 11, 27, 15, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        val earlier = LocalDateTime.of(2026, 11, 27, 14, 5).toInstant(ZoneOffset.UTC).toEpochMilli()
        val before = LocalDateTime.of(2026, 11, 25, 9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals("14:05", journalChangeTime(earlier, now, ZoneOffset.UTC, uk))
        assertEquals("25 Nov, 09:00", journalChangeTime(before, now, ZoneOffset.UTC, uk))
    }

    @Test
    fun `says when the daily summary last ran`() {
        val now = 10_000_000_000L
        assertEquals("just now", journalRelativeDate(now - 30_000, now))
        assertEquals("5m ago", journalRelativeDate(now - 5 * 60_000, now))
        assertEquals("3h ago", journalRelativeDate(now - 3 * 3_600_000, now))
        assertEquals("2d ago", journalRelativeDate(now - 2 * 86_400_000L, now))
        val old = LocalDateTime.of(2026, 4, 21, 9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals("Apr 21", journalRelativeDate(old, old + 30 * 86_400_000L, ZoneOffset.UTC, Locale.US))
    }

    @Test
    fun `titles, change kinds and summary times`() {
        assertEquals("Journal · All projects", journalTabTitle(JOURNAL_ALL))
        assertEquals("Journal · ppm", journalTabTitle("ppm"))
        assertEquals("Added a line", journalChangeKindLabel("append"))
        assertEquals("Changed the page", journalChangeKindLabel("rewrite"))
        assertTrue(journalChangeConcerns(JOURNAL_ALL, "ppm"))
        assertTrue(journalChangeConcerns("ppm", "ppm"))
        assertFalse(journalChangeConcerns("ppm", "other"))
        assertTrue(isJournalTime("23:00"))
        assertTrue(isJournalTime("07:05"))
        assertFalse(isJournalTime("24:00"))
        assertFalse(isJournalTime("7:05"))
    }

    @Test
    fun `a journal push reaches the journal's listeners, with its type, and nothing else does`() {
        val events = GlobalEvents(ApiClient("http://ppm.test".toHttpUrl(), "t"), CoroutineScope(Job()))
        val heard = mutableListOf<Pair<String, String?>>()
        val off = events.onJournalEvent { type, frame -> heard += type to frame["project"].string }
        events.handle(WireJson.parse("""{"type":"journal:changed","project":"ppm","day":"2026-11-27"}"""))
        events.handle(WireJson.parse("""{"type":"journal:settings_changed","settings":{"dailySummary":false}}"""))
        events.handle(WireJson.parse("""{"type":"jira:changed","project":"ppm"}"""))
        // A field this app does not know is no reason to drop the push.
        events.handle(WireJson.parse("""{"type":"journal:changed","project":"ppm","day":"2026-11-27","extra":{"x":1}}"""))
        off()
        events.handle(WireJson.parse("""{"type":"journal:changed","project":"late","day":"2026-11-27"}"""))
        assertEquals(listOf("journal:changed" to "ppm", "journal:settings_changed" to null, "journal:changed" to "ppm"), heard)
    }
}
