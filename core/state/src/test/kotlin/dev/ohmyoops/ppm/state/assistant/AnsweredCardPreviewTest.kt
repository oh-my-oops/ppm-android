package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.protocol.CardFollowUp
import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.Normalizer

/** The same cases as `tests/unit/shared/plain-text-preview.test.ts` and the fold's preview tests. */
class AnsweredCardPreviewTest {
    private fun cps(s: String) = s.codePointCount(0, s.length)

    @Test fun `markup comes out and lines collapse`() {
        val md = "## Kết quả\n\n> **Đã xong** phần _một_.\n\n- [x] chạy ~~lại~~ test\n- bước *hai*\n1. bước ba"
        assertEquals("Kết quả Đã xong phần một. chạy lại test bước hai bước ba", markdownToPlainText(md))
        assertEquals(
            "Xem PR #12 và ảnh, https://x.test/a hoặc bun test.",
            markdownToPlainText("Xem [PR #12](https://x.test/pr/12) và ![ảnh](a.png), <https://x.test/a> hoặc `bun test`."),
        )
        assertEquals(
            "Chạy: bun test Bước · Kết quả 1 · xanh",
            markdownToPlainText("Chạy:\n```bash\nbun test\n```\n---\n| Bước | Kết quả |\n|---|:---:|\n| 1 | xanh |"),
        )
        assertEquals("Biến snake_case_name và *không* in nghiêng", markdownToPlainText("Biến snake_case_name và \\*không\\* in nghiêng"))
        assertEquals("Một hai ba bốn", markdownToPlainText("Một<br>hai\n\n\n   ba\t<b>bốn</b>"))
        assertEquals("trích dẫn lồng", markdownToPlainText("  >> > trích dẫn lồng\n * * *"))
        assertEquals(
            Normalizer.normalize("Được anh", Normalizer.Form.NFC),
            markdownToPlainText(Normalizer.normalize("Được anh", Normalizer.Form.NFD)),
        )
        assertEquals("2*3*4 = 24, nhấn mạnh", markdownToPlainText("2*3*4 = 24, *nhấn mạnh*"))
    }

    @Test fun `a cut lands on a word, whole letters and whole emoji`() {
        assertEquals("Ngắn thôi.", cutPreview("Ngắn thôi.", 20))
        val cut = cutPreview("Không ạ, chạy cái này tốn nhiều quota đấy, khoảng bốn mươi phần trăm.", 30)
        assertEquals("Không ạ, chạy cái này tốn…", cut)
        assertTrue(cps(cut) <= 30)
        assertEquals("a".repeat(9) + "…", cutPreview("a".repeat(100), 10))
        assertEquals("😀".repeat(4) + "…", cutPreview("😀".repeat(20), 5))
        val accented = cutPreview("Vie\u0323\u0302tnam".repeat(10), 5)
        assertTrue(accented.endsWith("…"))
        assertFalse(Regex("\\p{M}…$").containsMatchIn(accented))
    }

    @Test fun `a preview is empty with no words, bounded on long input and quick on hostile input`() {
        assertEquals("", markdownPreview(null, 50))
        assertEquals("", markdownPreview("  \n\n ", 50))
        assertEquals("", markdownPreview("---\n```\n```", 50))
        assertEquals(
            "Không ạ — chạy cái này tốn nhiều quota đấy: Full regression…",
            markdownPreview("**Không ạ** — chạy cái này *tốn nhiều quota* đấy:\n- Full regression: ~40% quota tuần.", 60),
        )
        assertEquals("😀".repeat(9) + "…", markdownPreview("😀".repeat(5000), 10))
        for (input in listOf("a" + "\n".repeat(8000) + "b", "[".repeat(8000), "*".repeat(8000), "_ ".repeat(4000), "|-".repeat(4000), "`a".repeat(4000), ">".repeat(8000), "|--".repeat(3000), "- ".repeat(4000))) {
            val t0 = System.nanoTime()
            markdownPreview(input, 280)
            assertTrue("took too long on ${input.take(4)}", (System.nanoTime() - t0) / 1_000_000 < 1_000)
        }
    }

    private fun followUp(text: String = "", truncated: Boolean = false, newCards: List<Pair<String, String>> = emptyList(), reply: String? = null) =
        CardFollowUp(text, truncated, 0, newCards, reply)

    @Test fun `the fold's preview of a reply and its answer`() {
        assertNull(answeredCardPreview(null))
        assertNull(answeredCardPreview(followUp()))
        val p = answeredCardPreview(
            followUp(
                text = "**Không ạ** — chạy cái này *tốn nhiều quota*:\n- Full regression: ~40% quota tuần.\n- Còn lại 15%.\n\n" + "Chi tiết thêm. ".repeat(40),
                reply = "  Có tốn quota không?  ",
            ),
        )!!
        assertEquals("Có tốn quota không?", p.reply)
        assertTrue(p.answer.startsWith("Không ạ — chạy cái này tốn nhiều quota: Full regression: ~40% quota tuần. Còn lại 15%."))
        assertFalse(p.answer.contains("*"))
        assertTrue(p.answer.endsWith("…"))
        assertTrue(cps(p.answer) <= CARD_ANSWER_PREVIEW_CHARS)
        assertEquals("Ngắn…", answeredCardPreview(followUp(text = "Ngắn.", truncated = true))!!.answer)
        assertEquals(
            AnsweredCardPreview("", "New card: “Chạy lại?” and 1 more"),
            answeredCardPreview(followUp(newCards = listOf("a" to "Chạy lại?", "b" to "Khác"))),
        )
    }

    @Test fun `the reply is read off the follow-up and an older server's has none`() {
        val f = CardFollowUp.from(WireJson.parseOrNull("""{"text":"x","truncated":false,"at":1,"reply":"Có"}"""))!!
        assertEquals("Có", f.reply)
        assertNull(CardFollowUp.from(WireJson.parseOrNull("""{"text":"x","truncated":false,"at":1}"""))!!.reply)
    }
}
