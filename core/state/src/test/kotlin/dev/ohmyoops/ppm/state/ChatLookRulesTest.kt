package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.ChatClientMessage
import dev.ohmyoops.ppm.protocol.ChatFrame
import dev.ohmyoops.ppm.protocol.ReplyReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** ppm/152's rules: `tool-row.test.tsx`, `bash-block.test.tsx`, `chat-find.test.tsx`, `selection-quote.test.tsx`, `chat-escape-stop.test.tsx`. */
class ChatLookRulesTest {
    @Test
    fun `MCP names are read for Claude and Codex, and only row tools use the row`() {
        assertEquals(ToolRowRules.McpName("slack-relia-mcp", "conversations_history"), ToolRowRules.mcpToolName("mcp__slack-relia-mcp__conversations_history"))
        assertEquals(ToolRowRules.McpName("github", "list_prs"), ToolRowRules.mcpToolName("github:list_prs"))
        assertNull(ToolRowRules.mcpToolName("Read"))
        assertEquals(ToolRowRules.McpName("Slack-relia-mcp", "conversations history"), ToolRowRules.mcpLabel(ToolRowRules.mcpToolName("mcp__slack-relia-mcp__conversations_history")!!))
        for (t in listOf("Bash", "PowerShell", "WebFetch", "WebSearch", "Grep", "mcp__a__b")) assertTrue(t, ToolRowRules.usesToolRow(t))
        for (t in listOf("Read", "Edit", "Write", "Agent", "TodoWrite")) assertFalse(t, ToolRowRules.usesToolRow(t))
    }

    @Test
    fun `a preview skips leading blank lines, drops the trailing newline and counts the rest`() {
        assertEquals(ToolRowRules.Preview("a\nb", 2, 4), ToolRowRules.previewLines("\n\na\nb\nc\nd\n", 2))
        assertEquals(ToolRowRules.Preview("x", 0, 1), ToolRowRules.previewLines("x\r\n", 4))
        assertEquals(ToolRowRules.Preview("", 0, 0), ToolRowRules.previewLines("\n \n", 4))
        assertEquals("1 more line", ToolRowRules.moreLinesLabel(1))
        assertEquals("1,234 more lines", ToolRowRules.moreLinesLabel(1234))
        assertEquals("c\nd", ToolRowRules.tailLines("a\nb\nc\nd\n", 2))
        assertEquals(4, ToolRowRules.previewLimit(phone = false))
        assertEquals(3, ToolRowRules.previewLimit(phone = true))
        assertEquals(8, ToolRowRules.terminalPreviewLimit(phone = false))
        assertEquals(6, ToolRowRules.terminalPreviewLimit(phone = true))
    }

    @Test
    fun `open in tab keeps a megabyte, and JSON opens as JSON`() {
        assertEquals("small", ToolRowRules.openInTabContent("small"))
        val big = ToolRowRules.openInTabContent("x".repeat(ToolRowRules.OPEN_IN_TAB_MAX_CHARS + 5))
        assertTrue(big.endsWith("… cut at 1,000,000 characters of 1,000,005"))
        assertEquals("json", ToolRowRules.openInTabLanguage("  [1]"))
        assertEquals("json", ToolRowRules.openInTabLanguage("{\"a\":1}"))
        assertEquals("plaintext", ToolRowRules.openInTabLanguage("ok"))
    }

    @Test
    fun `the shell tokenizer keeps every character and finds the programs`() {
        val cmd = "FOO=1 sudo git -C \"my dir\" log --oneline | grep -v \$X && echo 'done' 2>&1 > out.txt\nls \\\n  -la"
        val tokens = ShellTokens.tokenize(cmd)
        assertEquals(cmd, tokens.joinToString("") { it.text })
        fun kind(text: String) = tokens.first { it.text == text }.kind
        assertEquals(ShellTokens.Kind.VAR, kind("FOO=1"))
        assertEquals(ShellTokens.Kind.COMMAND, kind("sudo"))
        assertEquals(ShellTokens.Kind.COMMAND, kind("git"))
        assertEquals(ShellTokens.Kind.FLAG, kind("-C"))
        assertEquals(ShellTokens.Kind.STRING, kind("\"my dir\""))
        assertEquals(ShellTokens.Kind.PLAIN, kind("log"))
        assertEquals(ShellTokens.Kind.OPERATOR, kind("|"))
        assertEquals(ShellTokens.Kind.COMMAND, kind("grep"))
        assertEquals(ShellTokens.Kind.VAR, kind("\$X"))
        assertEquals(ShellTokens.Kind.COMMAND, kind("echo"))
        assertEquals(ShellTokens.Kind.OPERATOR, kind("2>&1"))
        assertEquals(ShellTokens.Kind.COMMAND, kind("ls"))
        // An unclosed quote still ends the input, whole.
        assertEquals("echo 'oops", ShellTokens.tokenize("echo 'oops").joinToString("") { it.text })
    }

    @Test
    fun `Escape stops only a running turn, with the switch on and nothing over the chat`() {
        assertTrue(EscapeStop.stopsNow(escape = true, modifiers = false, enabled = true, isStreaming = true, overlayOpen = false))
        assertFalse(EscapeStop.stopsNow(escape = true, modifiers = false, enabled = false, isStreaming = true, overlayOpen = false))
        assertFalse(EscapeStop.stopsNow(escape = true, modifiers = false, enabled = true, isStreaming = false, overlayOpen = false))
        assertFalse(EscapeStop.stopsNow(escape = true, modifiers = true, enabled = true, isStreaming = true, overlayOpen = false))
        assertFalse(EscapeStop.stopsNow(escape = true, modifiers = false, enabled = true, isStreaming = true, overlayOpen = true))
        assertFalse(EscapeStop.stopsNow(escape = false, modifiers = false, enabled = true, isStreaming = true, overlayOpen = false))
    }

    private fun item(id: String, role: ChatItem.Role, text: String) =
        ChatItem(id, role, listOf(ChatBlock.Text(text)), Instant.parse("2026-12-16T01:00:00Z"), timestampText = "2026-12-16T01:00:00.000Z")

    @Test
    fun `find counts every match in the loaded messages, steps around and says how many`() {
        val items = listOf(item("u1", ChatItem.Role.USER, "Fix the Parser"), item("a1", ChatItem.Role.ASSISTANT, "parser fixed; parser tests pass"))
        assertEquals(listOf("u1", "a1", "a1"), ChatFind.matches(items, "PARSER"))
        assertEquals(emptyList<String>(), ChatFind.matches(items, "  "))
        assertEquals(listOf("u1", "a1"), ChatFind.matches(items, "parser", max = 2))
        assertEquals(0, ChatFind.stepIndex(-1, 3, 1))
        assertEquals(2, ChatFind.stepIndex(-1, 3, -1))
        assertEquals(0, ChatFind.stepIndex(2, 3, 1))
        assertEquals(2, ChatFind.stepIndex(0, 3, -1))
        assertEquals(-1, ChatFind.stepIndex(0, 0, 1))
        assertEquals("No results", ChatFind.countLabel(-1, 0, false))
        assertEquals("1 match", ChatFind.countLabel(-1, 1, false))
        assertEquals("2 of 3", ChatFind.countLabel(1, 3, false))
        assertEquals("1 of 2,000+", ChatFind.countLabel(0, 2000, true))
    }

    @Test
    fun `a quote of selected text names its message and is found again`() {
        val items = listOf(
            item("u1", ChatItem.Role.USER, "Why?"),
            item("a1", ChatItem.Role.ASSISTANT, "Because the **cache** was cold.\n\nThen it `warmed` up."),
        )
        val picked = MessageReply.itemForExcerpt(items, "cache was cold. Then it warmed")
        assertEquals("a1", picked?.id)
        assertNull(MessageReply.itemForExcerpt(items, "not here"))
        val base = MessageReply.create(picked!!, "s1", "claude")!!
        val reply = MessageReply.excerpt(base, "cache was cold.")
        assertEquals("cache was cold.", reply.quote)
        assertFalse(reply.truncated)
        assertEquals(ReplyReference.Role.ASSISTANT, reply.role)
        assertEquals("a1", MessageReply.resolve(reply, items, "s1", "claude")?.id)
        val long = MessageReply.excerpt(base, "x".repeat(ReplyReference.MAX_QUOTE_LENGTH + 1))
        assertTrue(long.truncated)
        assertEquals("/btw About this part of your answer:\n> line one\n>\n> line two\n\n", MessageReply.sideQuestionDraft("line one\n\nline two"))
    }

    @Test
    fun `Run in background goes out by call id, and only a refusal comes back as an effect`() {
        assertEquals("""{"type":"background_tool","toolUseId":"t1"}""", ChatClientMessage.BackgroundTool("t1").json.toString())
        val refused = frame("""{"type":"background_tool_result","toolUseId":"t1","backgrounded":false,"error":"not running"}""")
        assertEquals(ChatFrame.BackgroundToolResult(false, "not running"), refused)
        val chat = ChatTranscript()
        assertEquals(listOf<ChatEffect>(ChatEffect.BackgroundRefused("not running")), chat.handle(refused).filterIsInstance<ChatEffect.BackgroundRefused>())
        assertNotNull(frame("""{"type":"background_tool_result","backgrounded":true}"""))
        assertEquals(emptyList<ChatEffect>(), chat.handle(frame("""{"type":"background_tool_result","backgrounded":true}""")).filterIsInstance<ChatEffect.BackgroundRefused>())
    }

    @Test
    fun `a failure's line skips the exit code and the error tags, and reads text blocks`() {
        assertEquals("fatal: no remote", ToolRowRules.failureLine("Exit code 1\n\nfatal: no remote\nmore"))
        assertEquals("File not found", ToolRowRules.failureLine("<tool_use_error>File not found</tool_use_error>"))
        assertEquals("denied", ToolRowRules.failureLine("""[{"type":"text","text":"denied"}]"""))
        assertEquals("Exit code 2", ToolRowRules.failureLine("Exit code 2"))
        assertEquals("[not json", ToolRowRules.failureLine("[not json"))
        assertEquals("", ToolRowRules.failureLine(""))
    }

}
