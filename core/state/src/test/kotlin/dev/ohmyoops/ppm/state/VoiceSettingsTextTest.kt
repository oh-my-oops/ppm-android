package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.LearnedWord
import dev.ohmyoops.ppm.protocol.LearningPair
import dev.ohmyoops.ppm.protocol.PromptWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** `voice-words-editor.tsx`, `voice-self-learning-settings.tsx` and `voice-learned-words-list.tsx`'s helpers. */
class VoiceSettingsTextTest {
    private val zone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val now = Instant.parse("2026-11-26T08:00:00Z") // 15:00 Thursday in Hanoi

    @Test
    fun `a word is added trimmed and once, whatever its case`() {
        assertEquals(listOf("PPM", "Hoàng Anh"), VoiceSettingsText.addWord(listOf("PPM"), "  Hoàng   Anh "))
        assertNull(VoiceSettingsText.addWord(listOf("PPM"), "ppm"))
        assertNull(VoiceSettingsText.addWord(listOf("PPM"), "   "))
    }

    @Test
    fun `the prompt counts the words joined by a comma and a space`() {
        val words = listOf(PromptWord("PPM", "typed"), PromptWord("Whisper", "learned"), PromptWord("NX-12", "picked"))
        assertEquals(3 + 2 + 7 + 2 + 5, VoiceSettingsText.promptChars(words))
        assertEquals(0, VoiceSettingsText.promptChars(emptyList()))
        assertEquals((7 + 2) / 100.0, VoiceSettingsText.promptShare(words, "learned", 100), 1e-9)
        // A limit of 0 is read as 1, never a division by zero.
        assertEquals(9.0, VoiceSettingsText.promptShare(words, "learned", 0), 1e-9)
    }

    @Test
    fun `when a word was learned reads as briefly as is clear`() {
        val en = Locale.UK
        assertEquals("today 14:05", VoiceSettingsText.learnedWhen("2026-11-26T07:05:00Z", now, zone, en))
        assertEquals("yesterday", VoiceSettingsText.learnedWhen("2026-11-25T07:05:00Z", now, zone, en))
        assertEquals("Mon", VoiceSettingsText.learnedWhen("2026-11-23T07:05:00Z", now, zone, en))
        assertEquals("12 Nov", VoiceSettingsText.learnedWhen("2026-11-12T07:05:00Z", now, zone, en))
        assertEquals("Nov 12", VoiceSettingsText.learnedWhen("2026-11-12T07:05:00Z", now, zone, Locale.US))
        assertEquals("", VoiceSettingsText.learnedWhen("not a date", now, zone, en))
    }

    @Test
    fun `a word said since it was learned shows when it was used, the learning in its title`() {
        val learned = LearnedWord("PPM", "pi pi em", "2026-11-23T07:05:00Z", "cleanup", 3)
        assertEquals("learned Mon" to "learned Mon", VoiceSettingsText.learnedDates(learned, now, zone, Locale.UK))
        val used = learned.copy(lastUsedAt = "2026-11-26T02:09:00Z")
        assertEquals("used today 09:09" to "learned Mon, last used today 09:09", VoiceSettingsText.learnedDates(used, now, zone, Locale.UK))
    }

    @Test
    fun `badges say where a word came from and how far a pair has got`() {
        assertEquals("clean-up · 3×", VoiceSettingsText.sourceLabel(LearnedWord("a", "b", "", "cleanup", 3)))
        assertEquals("chat · 1×", VoiceSettingsText.sourceLabel(LearnedWord("a", "b", "", "chat")))
        assertEquals("your edit", VoiceSettingsText.sourceLabel(LearnedWord("a", "b", "")))
        assertEquals("chat · 2 of 3 chats or days", VoiceSettingsText.learningLabel(LearningPair("b", "a", 2, "", "chat", 2)))
        assertEquals("clean-up · seen 2×", VoiceSettingsText.learningLabel(LearningPair("b", "a", 2, "", "cleanup", 0)))
    }

    @Test
    fun `today and this week are counted from the local day and seven days back`() {
        val words = listOf(
            LearnedWord("today", "x", "2026-11-25T17:30:00Z"), // 00:30 on the 26th in Hanoi
            LearnedWord("yesterday", "x", "2026-11-25T16:30:00Z"), // 23:30 on the 25th
            LearnedWord("old", "x", "2026-11-10T00:00:00Z"),
        )
        assertEquals(listOf("today"), VoiceSettingsText.learnedToday(words, now, zone))
        assertTrue(VoiceSettingsText.learnedThisWeek(words[1], now))
        assertFalse(VoiceSettingsText.learnedThisWeek(words[2], now))
    }
}
