package dev.ohmyoops.ppm.chat

import androidx.compose.ui.platform.UriHandler
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.protocol.Compaction
import dev.ohmyoops.ppm.protocol.SessionPhase
import dev.ohmyoops.ppm.protocol.ToolOutcome
import dev.ohmyoops.ppm.protocol.TurnUsage
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import dev.ohmyoops.ppm.state.ChatState
import dev.ohmyoops.ppm.state.ToolBlock
import dev.ohmyoops.ppm.state.isAsyncAgentLaunchAck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The chat views' rules, without a device (`PPMSelfTest/ChatUITests.swift`). */
class ChatViewsTest {
    @Test
    fun `a costly turn is judged as assessTurnCost judges it`() {
        val idle = TurnUsage("claude-sonnet-4-5", 1200, 850, 18_000, 52_000, 0.2841, 18_000.0 / 71_200, coldStart = true, coldReason = "idle_timeout")
        assertEquals(
            TurnCostVerdict(
                TurnCostVerdict.Level.BAD,
                53_200,
                "53k of this session's transcript was re-sent uncached because the session sat idle with no tab open long enough for PPM " +
                    "to release its subprocess.",
            ),
            TurnCost.assess(idle),
        )
        assertEquals("9.6", fixed(TurnCost.multiplier(idle), 1))
        val model = TurnUsage("claude-opus-4-1", 800, 1430, 52_000, 9_000, 0.0721, 52_000.0 / 61_800, coldStart = true, coldReason = "set_model")
        assertEquals(
            TurnCostVerdict(
                TurnCostVerdict.Level.WARN,
                9_800,
                "9.8k of this session's transcript was re-sent uncached because the model was changed, which restarts the session.",
            ),
            TurnCost.assess(model),
        )
        assertEquals("2.8", fixed(TurnCost.multiplier(model), 1))
        // A reason PPM has no words for is named as it came; none, or an empty one, is left out.
        assertEquals(
            "53k of this session's transcript was re-sent uncached because the session restarted (foo).",
            TurnCost.assess(idle.copy(coldReason = "foo")).reason,
        )
        assertEquals("53k of this session's transcript was re-sent uncached.", TurnCost.assess(idle.copy(coldReason = "")).reason)
        assertEquals("53k of this session's transcript was re-sent uncached.", TurnCost.assess(idle.copy(coldReason = null)).reason)
        // Half from the cache is a warning, nine tenths nothing; so is a warm turn, and a prefix under 20k.
        assertEquals(TurnCostVerdict.Level.WARN, TurnCost.assess(idle.copy(cacheHitRate = 0.5)).level)
        assertEquals(TurnCostVerdict.Level.OK, TurnCost.assess(idle.copy(cacheHitRate = 0.9)).level)
        assertEquals(TurnCostVerdict.Level.OK, TurnCost.assess(idle.copy(coldStart = false)).level)
        val small = idle.copy(inputTokens = 100, cacheReadTokens = 900, cacheWriteTokens = 18_999, cacheHitRate = 0.045)
        assertEquals(TurnCostVerdict.Level.OK, TurnCost.assess(small).level)
        assertEquals(TurnCostVerdict.Level.BAD, TurnCost.assess(small.copy(cacheWriteTokens = 19_000)).level)
        assertEquals("12.0", fixed(TurnCost.multiplier(small), 1))
        assertEquals(1.0, TurnCost.multiplier(idle.copy(inputTokens = 0, cacheReadTokens = 0, cacheWriteTokens = 0)), 0.0)
    }

    @Test
    fun `edit diff pairs removed and added lines`() {
        val diff = EditDiff.rows("a\nb\nc", "a\nB\nc")
        assertEquals(
            listOf(
                EditDiff.Row(EditDiff.Kind.EQUAL, "a"),
                EditDiff.Row(EditDiff.Kind.DEL, "b", listOf(0 to 1)),
                EditDiff.Row(EditDiff.Kind.INS, "B", listOf(0 to 1)),
                EditDiff.Row(EditDiff.Kind.EQUAL, "c"),
            ),
            diff.rows,
        )
        assertEquals(0, diff.extra)
        assertEquals(listOf(8 to 9) to listOf(8 to 9), EditDiff.wordRanges("let x = 1", "let x = 2"))
        // An empty side has no line at all.
        val long = EditDiff.rows("", (1..20).joinToString("\n"))
        assertEquals(12, long.rows.size)
        assertEquals(8, long.extra)
    }

    @Test
    fun `edit diff marks each changed word, as diffWordsWithSpace does`() {
        val (removed, added) = EditDiff.wordRanges("val a = foo(1)", "val b = foo(2)")
        assertEquals(listOf(4 to 5, 12 to 13), removed)
        assertEquals(listOf(4 to 5, 12 to 13), added)
        // An inserted line in the middle leaves the lines around it equal.
        val rows = EditDiff.rows("one\nthree", "one\ntwo\nthree").rows
        assertEquals(listOf(EditDiff.Kind.EQUAL, EditDiff.Kind.INS, EditDiff.Kind.EQUAL), rows.map { it.kind })
        assertEquals("two", rows[1].text)
    }

    @Test
    fun `myers finds the shortest script`() {
        val (removed, inserted) = EditDiff.diff("ABCABBA".toList(), "CBABAC".toList())
        // Myers' own example: an edit distance of 5.
        assertEquals(5, removed.count { it } + inserted.count { it })
        // A line that gains a line break after it is not the same line: the web shows it replaced.
        assertEquals(listOf(EditDiff.Kind.EQUAL, EditDiff.Kind.DEL, EditDiff.Kind.INS, EditDiff.Kind.INS), EditDiff.rows("a\nb", "a\nb\nc").rows.map { it.kind })
    }

    @Test
    fun `tool summaries and delays`() {
        assertEquals("30m", formatDelay(1800.0))
        assertEquals("1m 30s", formatDelay(90.0))
        assertEquals("1h 1m 40s", formatDelay(3700.0))
        assertEquals("0s", formatDelay(0.0))
        val bash = toolSummary("Bash", WireJson.parse("""{"command":"rm -rf /tmp/test"}"""))
        assertEquals("rm -rf /tmp/test", bash.detail)
        assertTrue("a command without a description is shown as code", bash.monoDetail)
        assertEquals("c.swift", toolSummary("Read", WireJson.parse("""{"file_path":"/a/b/c.swift"}""")).detail)
        // A tool the web has no line for is its name alone.
        assertEquals(ToolSummaryText(name = "mcp__github__create_issue", detail = ""), toolSummary("mcp__github__create_issue", WireJson.parse("""{"title":"x"}""")))
        assertEquals("b.ts", toolSummary("Edit", WireJson.parse("""{"file_path":"C:\\src\\b.ts"}""")).detail)
        assertEquals("1/2 done", toolSummary("TodoWrite", WireJson.parse("""{"todos":[{"status":"completed"},{"status":"pending"}]}""")).detail)
        assertEquals("#7 → done", toolSummary("TaskUpdate", WireJson.parse("""{"taskId":7,"status":"done"}""")).detail)
    }

    @Test
    fun `an Agent card in the session window leads with its handle, and its answer reads as markdown`() {
        assertEquals(
            ToolSummaryText(ProductIcon.Bot, "Agent", "Map the router"),
            toolSummary("Agent", WireJson.parse("""{"description":"","prompt":"Map the router"}""")),
        )
        assertEquals(
            ToolSummaryText(name = "Task ", detail = "", parts = listOf(SummaryPart("scout"), SummaryPart(" · " + "d".repeat(44) + "…", subtle = true))),
            toolSummary("Task", WireJson.parse("""{"name":" scout ","description":"${"d".repeat(45)}"}""")),
        )
        assertEquals("One\n\nTwo", agentResultText("""[{"type":"text","text":"One"},{"type":"image"},{"type":"text","text":""},{"type":"text","text":"Two"}]"""))
        assertEquals("quoted", agentResultText("\"quoted\""))
        assertEquals("Done.", agentResultText("Done."))
        assertEquals("All tests pass.", agentResultText("All tests pass."))
        // Raw for JSON with no text in it, and for what only looks like the SDK's array.
        assertNull(agentResultText("""[{"type":"image"}]"""))
        assertNull(agentResultText("42"))
        assertNull(agentResultText("-1.5e3"))
        assertNull(agentResultText("null"))
        assertNull(agentResultText("""[{"type":"text","text":"cut"""))
        assertNull(agentResultText(""))
    }

    private fun message(id: String, role: ChatItem.Role, vararg blocks: ChatBlock) = ChatItem(id, role, blocks.toList(), null)

    @Test
    fun `a turn's last answer carries the actions and the turn's text`() {
        val tool = ToolBlock(toolUseId = null, name = "Read", input = WireJson.parse("{}"))
        val items = listOf(
            message("u1", ChatItem.Role.USER, ChatBlock.Text("q1")),
            message("a1", ChatItem.Role.ASSISTANT, ChatBlock.Text("A")),
            message("a2", ChatItem.Role.ASSISTANT, ChatBlock.Tool(tool)),
            message("u2", ChatItem.Role.USER, ChatBlock.Text("q2")),
            message("a3", ChatItem.Role.ASSISTANT, ChatBlock.Text("B")),
        )
        val done = TranscriptRows.of(items, running = false)
        assertEquals(listOf(false, false, true, false, true), done.map { it.actions != null })
        assertEquals(listOf(null, null, "A", null, "B"), done.map { it.actions?.copyText })
        // The running turn's actions wait until it ends.
        assertEquals(listOf(false, false, true, false, false), TranscriptRows.of(items, running = true).map { it.actions != null })
        // Reply quotes a user's message itself, and for an answer the turn's last message with text.
        assertEquals(listOf("u1", null, "a1", "u2", "a3"), done.map { it.replyTarget?.id })
    }

    @Test
    fun `a turn is the run of answers since anything else`() {
        val tool = ToolBlock(toolUseId = null, name = "Read", input = WireJson.parse("{}"))
        val items = listOf(
            message("u1", ChatItem.Role.USER, ChatBlock.Text("q")),
            message("a1", ChatItem.Role.ASSISTANT, ChatBlock.Text("A")),
            message("e1", ChatItem.Role.SYSTEM, ChatBlock.Text("Error")),
            message("a2", ChatItem.Role.ASSISTANT, ChatBlock.Tool(tool)),
        )
        val rows = TranscriptRows.of(items, running = false)
        assertEquals(listOf(null, "A", null, ""), rows.map { it.actions?.copyText })
        // A turn of tool calls alone has nothing to quote.
        assertEquals(listOf("u1", "a1", null, null), rows.map { it.replyTarget?.id })
    }

    @Test
    fun `the thinking line shows only while nothing streams`() {
        val idle = ChatState(sessionId = "s")
        assertNull(indicatorLabel(idle))
        assertEquals("Initializing", indicatorLabel(idle.copy(phase = SessionPhase.INITIALIZING)))
        val streaming = idle.copy(phase = SessionPhase.STREAMING, live = listOf(ChatBlock.Text("hi")))
        assertNull(indicatorLabel(streaming))
        val tool = ToolBlock(toolUseId = "t", name = "Read", input = WireJson.parse("{}"), result = ToolOutcome("x", false))
        assertEquals("Processing", indicatorLabel(streaming.copy(live = listOf(ChatBlock.Tool(tool)))))
        assertEquals("Compacting messages...", indicatorLabel(streaming.copy(compacting = true)))
        // What PPM is doing shows over the text, and a compaction over that.
        val status = streaming.copy(statusMessage = "Selecting account...")
        assertEquals("Selecting account...", indicatorLabel(status))
        assertEquals("Compacting messages...", indicatorLabel(status.copy(compacting = true)))
        assertNull(indicatorLabel(status.copy(phase = SessionPhase.IDLE)))
    }

    @Test
    fun `long output folds`() {
        assertTrue(isLongOutput("1\n2\n3\n4"))
        assertTrue(isLongOutput("x".repeat(201)))
        assertEquals(false, isLongOutput("1\n2\n3"))
        // Folded, it shows four lines: those are all it lays out.
        assertEquals("1\n2\n3\n4", collapsedPreview("1\n2\n3\n4\n5\n6"))
        assertEquals("1\n2\n3\n4", collapsedPreview("1\n2\n3\n4"))
        assertEquals(2_000, collapsedPreview("x".repeat(50_000)).length)
    }

    @Test
    fun `a SendMessage call reads as the web's card reads it`() {
        val legacy = NormalizedSendMessage.of(
            WireJson.parse("""{"type":"message","recipient":"dev","content":"\n  First line\nsecond","message":null,"priority":"high","n":2}"""),
        )
        assertEquals("dev", legacy.to)
        assertEquals("First line", legacy.firstLine)
        assertEquals("message", legacy.kind)
        assertEquals(listOf("priority" to "high", "n" to "2"), legacy.extras)
        val protocol = NormalizedSendMessage.of(
            WireJson.parse("""{"to":"lead","message":"{\"type\":\"shutdown_response\",\"request_id\":\"r1\",\"approve\":true}","notify_when_idle":true}"""),
        )
        assertEquals(SendMessageProtocol("shutdown_response", "r1", approve = true), protocol.protocol)
        assertEquals("", protocol.text)
        assertTrue(protocol.notifyWhenIdle)
        val summary = toolSummary("SendMessage", WireJson.parse("""{"to":"reviewer","message":"Start with ToolCards.kt","summary":"  ${"x".repeat(80)} "}"""))
        assertEquals("reviewer · ${"x".repeat(72)}…", summary.detail)
        assertEquals(ProductIcon.ArrowRight, summary.detailIcon)
        assertEquals("unknown · shutdown_response", toolSummary("SendMessage", WireJson.parse("""{"message":{"type":"shutdown_response"}}""")).detail)
        // The runtime's status object, inside a text block or not.
        assertEquals(SendMessageOutcome(true, "Message sent to reviewer's inbox", null, null), SendMessageOutcome.parse("""{"success":true,"message":"Message sent to reviewer's inbox"}"""))
        assertEquals(
            SendMessageOutcome(false, "No such peer", "dev", "p2"),
            SendMessageOutcome.parse("""[{"type":"text","text":"{\"success\":false,\"error\":\"No such peer\",\"pin\":{\"name\":\"dev\",\"ref\":\"p2\"}}"}]"""),
        )
        assertNull(SendMessageOutcome.parse("sent"))
        assertEquals("1200", jsString(WireJson.parse("1200.0")))
        assertEquals("true", jsString(WireJson.parse("true")))
    }

    @Test
    fun `break-all ends a line inside a word, but not before a closing mark or after an opening one`() {
        val b = BREAK
        assertEquals("b${b}a${b}s${b}e", breakAnywhere("base"))
        // Spaces are the line breaker's own; a quote, a colon and a slash hold on to their neighbours.
        assertEquals("\"q${b}u${b}e${b}r${b}y\": \"C${b}o", breakAnywhere("\"query\": \"Co"))
        assertEquals("h${b}t${b}t${b}p${b}s://${b}d${b}o", breakAnywhere("https://do"))
        val json = "{\"url\":\"https://example.com/a(b)\"}"
        assertEquals(json, breakAnywhere(json).replace(b.toString(), ""))
        // Chrome ends a line at any space, before a dot or a slash too; Android only once told so.
        assertEquals("t${b}s$b  ....", breakAnywhere("ts  ...."))
        assertEquals("c${b}d$b ./${b}b", breakAnywhere("cd ./b"))
        assertEquals("a b", breakAnywhere("a b"))
        // A diff line keeps its changed words marked: on the word itself, not on the break before it.
        val word = androidx.compose.ui.text.SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
        val marked = preText("let xy = 1", true, listOf(4 to 6, 9 to 10), word)
        assertEquals(breakAnywhere("let xy = 1"), marked.text)
        assertEquals(listOf("x${b}y", "1"), marked.spanStyles.map { marked.text.substring(it.start, it.end) })
        assertEquals(0, preText("", true, listOf(0 to 0), word).spanStyles.size)
    }

    @Test
    fun `a line ends where Blink ends one, not where Android's line breaker would`() {
        val b = BREAK
        val j = JOIN
        fun marked(text: String) = buildString {
            for (i in text.indices) {
                breakMark(text, i)?.let { append(it) }
                append(text[i])
            }
        }
        // Between ASCII characters Blink breaks only before an opening bracket, after a hyphen and after a question mark.
        assertEquals("src/${j}server/${j}share-${b}host.ts", marked("src/server/share-host.ts"))
        assertEquals("a!${j}b a|${j}b a}${j}b a?b a=${b}(b f(x) 5%${j}+1", marked("a!b a|b a}b a?b a=(b f(x) 5%+1"))
        assertEquals("a?${b}-${b}b", marked("a?-b"))
        // Between a hyphen and a digit only after a letter or a digit.
        assertEquals("a-${b}1 1-${b}2 -1 (-1) x-\$y", marked("a-1 1-2 -1 (-1) x-\$y"))
        // Chrome may end a line after any spaces: before what Android will not start one with, the break goes before them.
        assertEquals("GET$b /${j}git/${j}repos", marked("GET /git/repos"))
        assertEquals("($b a$b ) a$b / b", marked("( a ) a / b"))
        // A word with `@` or `://` stays whole on Android up to its first character past ASCII.
        assertEquals("user$j@host.dev https:$j//${j}x.dev", marked("user@host.dev https://x.dev"))
        // Past ASCII Chrome asks ICU, which breaks after an en dash, and after a hyphen that does not start a word.
        assertEquals("10–${b}20 a‐${b}b ‐b a-${b}ư -ư", marked("10–20 a‐b ‐b a-ư -ư"))
    }

    @Test
    fun `a user's text ends its lines where Chrome's do, unless it holds a mark of its own`() {
        val b = BREAK
        val j = JOIN
        val ignore = object : UriHandler {
            override fun openUri(uri: String) = Unit
        }
        fun linked(text: String) = linkedUserText(text, BuiltInThemes.auroraDark.tokens, ignore).text
        // Chrome may start a line with the slash after a space, which Android will not unless told.
        assertEquals("Look at$b /${j}home/${j}demo/${j}main.ts", linked("Look at /home/demo/main.ts"))
        // A URL breaks anywhere, the text around it as Blink breaks it.
        assertEquals("a/${j}b h${b}t${b}t${b}p${b}s://${b}d${b}o c/${j}d", linked("a/b https://do c/d"))
        assertEquals("$b$j", userTextMarks("a/b https://do c/d"))
        // A copy could not tell the user's own marks from the app's: a JOIN leaves only the URL's breaks, a BREAK none.
        assertEquals("a/b$j h${b}t${b}t${b}p${b}s://${b}d${b}o", linked("a/b$j https://do"))
        assertEquals("$b", userTextMarks("a/b$j"))
        assertEquals("a/b$b https://do", linked("a/b$b https://do"))
        assertEquals("", userTextMarks("a/b$b"))
    }

    @Test
    fun `a tab reaches the next stop of four columns, as tab-size 4 lays it out`() {
        val b = BREAK
        assertEquals("    x", preText("\tx", false).text)
        assertEquals("ab  c", preText("ab\tc", false).text)
        assertEquals("abcd    e", preText("abcd\te", false).text)
        assertEquals("a\n        b", preText("a\n\t\tb", false).text)
        assertEquals("a${b}b  c", preText("ab\tc", true).text)
        // Android would not start a line with the dot after a tab either.
        assertEquals("t$b   ..", preText("t\t..", true).text)
        // A changed tab is marked as wide as it is drawn.
        val word = androidx.compose.ui.text.SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)
        val marked = preText("x\ty", false, listOf(1 to 2), word)
        assertEquals(listOf("   "), marked.spanStyles.map { marked.text.substring(it.start, it.end) })
    }

    @Test
    fun `a result hides when it only stood in for an image`() {
        assertTrue(resultHasImagePlaceholder("""[{"type":"text","text":"[image · 12KB]"}]"""))
        assertTrue(resultHasImagePlaceholder("""[{"type":"text","text":"Saved"},{"type":"text","text":"[image]"}]"""))
        assertEquals(false, resultHasImagePlaceholder("[image]"))
        assertEquals(false, resultHasImagePlaceholder("""[{"type":"text","text":"see [image] below"}]"""))
        assertTrue(isAsyncAgentLaunchAck("Async agent launched successfully.\nagentId: a1"))
        assertEquals(false, isAsyncAgentLaunchAck("Done."))
    }

    @Test
    fun `token counts read as fmtTokens writes them, toFixed's rounding included`() {
        val web = mapOf(
            0L to "0", 950L to "950", 1_000L to "1.0k", 1_049L to "1.0k", 1_050L to "1.1k", 1_250L to "1.3k",
            9_950L to "9.9k", 9_999L to "10.0k", 10_000L to "10k", 10_500L to "11k", 15_500L to "16k",
            999_999L to "1000k", 1_000_000L to "1.0M", 1_050_000L to "1.1M", 1_250_000L to "1.3M", 123_456_789L to "123.5M",
        )
        for ((n, text) in web) assertEquals("$n", text, fmtTokens(n))
    }

    @Test
    fun `the compaction divider's title says how it ran, the context before and after, and how long`() {
        assertEquals(
            "Ran with /compact · 152k → 12k tokens · took 1m 5s",
            compactionDetail(Compaction(manual = true, preTokens = 152_000, postTokens = 12_000, savedTokens = 140_000, durationMs = 64_600)),
        )
        assertEquals(
            "Ran automatically on a full context window · 9.5k → 950 tokens",
            compactionDetail(Compaction(manual = false, preTokens = 9_500, postTokens = 950, savedTokens = 8_550)),
        )
        assertEquals("took 42s", compactionDetail(Compaction(true, 1, 1, 0, 41_500)).substringAfterLast(" · "))
    }
}
