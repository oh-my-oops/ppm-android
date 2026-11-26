package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.ModelOption
import dev.ohmyoops.ppm.protocol.ChatClientMessage
import dev.ohmyoops.ppm.protocol.ChatFrame
import dev.ohmyoops.ppm.protocol.PromptCacheState
import dev.ohmyoops.ppm.protocol.SessionStateFrame
import dev.ohmyoops.ppm.protocol.TurnOptions
import dev.ohmyoops.ppm.protocol.TurnUsage
import dev.ohmyoops.ppm.protocol.WireJson
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The composer's choices and the prompt cache's clock (`PPMSelfTest/ComposerChoicesTests.swift`). */
class ComposerChoicesTest {
    private fun json(text: String) = WireJson.parse(text)

    @Test
    fun `Shift+Tab steps through the modes and wraps`() {
        assertEquals(PermissionMode.BYPASS_PERMISSIONS, PermissionMode.FALLBACK)
        assertEquals(PermissionMode.DEFAULT, PermissionMode.BYPASS_PERMISSIONS.next)
        assertEquals(PermissionMode.ACCEPT_EDITS, PermissionMode.DEFAULT.next)
        assertEquals(
            listOf("Ask before edits", "Edit automatically", "Plan mode", "Bypass permissions"),
            PermissionMode.entries.map { it.label },
        )
        assertEquals(PermissionMode.PLAN, PermissionMode.of("plan"))
    }

    @Test
    fun `Extra is xhigh, never extra`() {
        assertEquals(listOf("low", "medium", "high", "xhigh", "max"), Effort.entries.map { it.value })
        assertEquals("Extra", Effort.label("xhigh"))
        assertEquals("turbo", Effort.label("turbo"))
        assertEquals("", Effort.label(null))
        assertEquals(Effort.HIGH, Effort.DEFAULT)
    }

    @Test
    fun `model names read like the web's`() {
        assertEquals("Opus 5.5", ModelNames.displayName("claude-opus-5-5"))
        assertEquals("Sonnet 4", ModelNames.displayName("claude-sonnet-4-20250514"))
        assertEquals("Haiku 5.5", ModelNames.displayName("claude-haiku-5-5-20261001"))
        assertEquals("gpt-5-codex", ModelNames.displayName("gpt-5-codex"))
        // Antigravity's ids are named by their shape, so a new model needs no entry.
        assertEquals("Gemini 4 Carbon", ModelNames.displayName("gemini-4-carbon-high"))
        assertEquals("Gemini 4 Argon", ModelNames.displayName("gemini-4-argon"))
        assertEquals("Gemini 3.8 Flash", ModelNames.displayName("gemini-3.8-flash-medium"))
        assertEquals("Gemini 5 Neon Pro", ModelNames.displayName("gemini-5-neon-pro"))
        assertEquals("Opus 5.5", ModelNames.displayName("claude-opus-5-5-high"))
        // Anything else is shown as given.
        assertEquals("gpt-oss-120b", ModelNames.displayName("gpt-oss-120b"))
        assertEquals("Opus 5", ModelNames.shortLabel("Claude Opus 5"))
        assertEquals("Opus 5", ModelNames.shortLabel("Claude Opus 5", "claude"))
        assertEquals("Claude Opus 5.5", ModelNames.shortLabel("Claude Opus 5.5", "antigravity"))
        assertEquals("Fable 5.1", ModelNames.shortLabel("claude  Fable 5.1"))
        assertEquals("Opus Claude", ModelNames.shortLabel("Opus Claude"))
        assertEquals("Opus 5.5 · Extra", ModelNames.chipLabel("Opus 5.5", "xhigh"))
        assertEquals("Model", ModelNames.chipLabel("Model", null))
    }

    @Test
    fun `the Auto entry names the model the provider picks when its list says`() {
        assertEquals("Auto (GPT-6.1-Sol)", ModelNames.autoModelLabel(listOf(ModelOption("a", "A"), ModelOption("b", "GPT-6.1-Sol", isDefault = true))))
        assertEquals("Auto (default)", ModelNames.autoModelLabel(listOf(ModelOption("a", "A"))))
    }

    @Test
    fun `Antigravity effective model, suffix effort and effort options match web selector`() {
        val agy = listOf(ModelOption("gemini-3.8-flash", "Gemini 3.8 Flash"), ModelOption("gemini-4-carbon", "Gemini 4 Carbon", isDefault = true))
        // No model chosen ("Auto") is the provider's own pick, which its list marks; none before the list comes.
        assertEquals("gemini-4-carbon", ModelNames.effectiveModel(null, "antigravity", agy))
        assertEquals("gemini-4-carbon", ModelNames.effectiveModel("", "antigravity", agy))
        assertEquals("gemini-4-carbon", ModelNames.effectiveModel("pro", "antigravity", agy))
        assertNull(ModelNames.effectiveModel(null, "antigravity"))
        assertEquals("claude-opus-5-5", ModelNames.effectiveModel("claude-opus-5-5-medium", "antigravity"))
        assertEquals("gemini-3.8-flash", ModelNames.effectiveModel("gemini-3.8-flash-HIGH", "antigravity"))
        assertNull(ModelNames.effectiveModel(null, "claude"))
        assertEquals("gpt-6.1-sol", ModelNames.effectiveModel(null, "codex", listOf(ModelOption("gpt-6.1-sol", "GPT-6.1-Sol", isDefault = true))))
        assertEquals("gpt-6.1-terra", ModelNames.effectiveModel("gpt-6.1-terra", "codex", listOf(ModelOption("gpt-6.1-sol", "GPT-6.1-Sol", isDefault = true))))
        assertEquals("pro", ModelNames.effectiveModel("pro", "gemini"))

        assertEquals("medium", ModelNames.suffixEffort("claude-opus-5-5-medium", "antigravity"))
        assertEquals("high", ModelNames.suffixEffort("gemini-4-argon-HIGH", "antigravity"))
        assertEquals("xhigh", ModelNames.suffixEffort("gemini-4-neon-xhigh", "antigravity"))
        assertEquals("Gemini 4 Neon", ModelNames.displayName("gemini-4-neon-xhigh"))
        assertNull(ModelNames.suffixEffort("gemini-4-argon", "antigravity"))
        assertNull(ModelNames.suffixEffort("claude-opus-5-5-medium", "claude"))

        assertEquals(listOf(Effort.LOW, Effort.MEDIUM, Effort.HIGH), Effort.optionsFor("antigravity"))
        assertEquals(
            listOf(Effort.LOW, Effort.MEDIUM, Effort.HIGH, Effort.XHIGH),
            Effort.optionsFor("antigravity", keepLevels = listOf("xhigh")),
        )
        val agyNeon = ModelOption("gemini-4-neon", "Gemini 4 Neon", isDefault = true, supportedEfforts = listOf("low", "medium", "high", "xhigh"))
        val agyCarbon = ModelOption("gemini-4-carbon", "Gemini 4 Carbon", supportedEfforts = listOf("low", "medium", "high"))
        assertEquals(listOf(Effort.LOW, Effort.MEDIUM, Effort.HIGH, Effort.XHIGH), Effort.optionsFor("antigravity", agyNeon))
        assertEquals(listOf(Effort.LOW, Effort.MEDIUM, Effort.HIGH), Effort.optionsFor("antigravity", agyCarbon))
        assertEquals("xhigh", Effort.effectiveEffort("xhigh", "antigravity", agyNeon))
        assertEquals("high", Effort.effectiveEffort("xhigh", "antigravity", agyCarbon))
        assertEquals("xhigh", Effort.effectiveEffort("xhigh", "antigravity", null))
        assertTrue(Effort.shouldResetOnModelSwitch("xhigh", "antigravity", agyCarbon))
        assertFalse(Effort.shouldResetOnModelSwitch("xhigh", "antigravity", agyNeon))

        assertEquals(Effort.entries, Effort.optionsFor("claude"))
        val sonnet55 = ModelOption("claude-sonnet-5-5", "Claude Sonnet 5.5", supportedEfforts = listOf("low", "medium", "high", "xhigh", "max"))
        val sonnet46 = ModelOption("claude-sonnet-4-6", "Claude Sonnet 4.6", supportedEfforts = listOf("low", "medium", "high", "max"))
        val haiku45 = ModelOption("claude-haiku-4-5", "Claude Haiku 4.5", supportedEfforts = emptyList())
        assertEquals(Effort.entries, Effort.optionsFor("claude", sonnet55))
        assertEquals(listOf(Effort.LOW, Effort.MEDIUM, Effort.HIGH, Effort.MAX), Effort.optionsFor("claude", sonnet46))
        assertEquals(listOf(Effort.LOW, Effort.MEDIUM, Effort.HIGH), Effort.optionsFor("claude", haiku45))
        assertEquals(listOf(Effort.LOW, Effort.MEDIUM, Effort.HIGH, Effort.MAX), Effort.optionsFor("claude", haiku45, keepLevels = listOf("max")))
        assertEquals("high", Effort.effectiveEffort("xhigh", "claude", sonnet46))
        assertEquals("high", Effort.effectiveEffort("xhigh", "claude", haiku45))
        assertEquals("xhigh", Effort.effectiveEffort("xhigh", "claude", sonnet55))
        assertTrue(Effort.shouldResetOnModelSwitch("xhigh", "claude", sonnet46))
        assertTrue(Effort.shouldResetOnModelSwitch("xhigh", "claude", haiku45))
        assertFalse(Effort.shouldResetOnModelSwitch("xhigh", "claude", sonnet55))
    }

    @Test
    fun `prompt cache is silent until a turn cached enough, then counts down, then says why it is gone`() {
        val hour = 3_600_000.0
        assertEquals(PromptCacheStatus.Unknown, PromptCacheStatus.of(null, 0.0))
        assertEquals(PromptCacheStatus.Unknown, PromptCacheStatus.of(PromptCacheState(ttlMs = hour), 0.0))
        assertEquals(
            PromptCacheStatus.Unknown,
            PromptCacheStatus.of(PromptCacheState(ttlMs = hour, lastTurnEndedAt = 0.0, billedPrefixTokens = 19_999.0), 1.0),
        )

        val warm = PromptCacheStatus.of(PromptCacheState(ttlMs = hour, lastTurnEndedAt = 1_000.0, billedPrefixTokens = 50_000.0), 1_000.0)
        assertEquals("60m", warm.label)
        assertEquals("Prompt cache warm, about 60 min left.", warm.detail)
        // A clock behind the server's still shows a full window, not a longer one.
        assertEquals(
            "60m",
            PromptCacheStatus.of(PromptCacheState(ttlMs = hour, lastTurnEndedAt = 5_000.0, billedPrefixTokens = 50_000.0), 0.0).label,
        )
        assertEquals(
            "1m",
            PromptCacheStatus.of(PromptCacheState(ttlMs = hour, lastTurnEndedAt = 0.0, billedPrefixTokens = 50_000.0), hour - 1).label,
        )

        val cold = PromptCacheStatus.of(
            PromptCacheState(ttlMs = hour, lastTurnEndedAt = 0.0, billedPrefixTokens = 50_000.0, contextTokens = 58_700.0),
            2 * hour + 13 * 60_000,
        )
        assertEquals("2h 13m", cold.label)
        assertEquals("Prompt cache expired 2h 13m ago. Your next message re-sends about 59k tokens at full price.", cold.detail)
        val unmeasured = PromptCacheStatus.of(
            PromptCacheState(ttlMs = hour, lastTurnEndedAt = 0.0, billedPrefixTokens = 50_000.0),
            3 * 86_400_000.0 + 1,
        )
        assertEquals("3d", unmeasured.label)
        assertEquals("Prompt cache expired 3d ago. Your next message re-sends the whole transcript at full price.", unmeasured.detail)

        // A compaction is cold at once, whatever was billed.
        val compacted = PromptCacheStatus.of(PromptCacheState(ttlMs = hour, compactedAt = 0.0), 10_000.0)
        assertEquals("1m", compacted.label)
        assertEquals(
            "Prompt cache does not cover the compacted conversation. Compacted 1m ago, so your next message will re-cache it.",
            compacted.detail,
        )
    }

    @Test
    fun `token counts at the precision the decision needs`() {
        assertEquals("999", PromptCacheStatus.tokens(999.0))
        assertEquals("1k", PromptCacheStatus.tokens(1_499.0))
        assertEquals("1.3M", PromptCacheStatus.tokens(1_250_000.0))
        assertEquals("2.0M", PromptCacheStatus.tokens(1_999_999.0))
        assertEquals("12M", PromptCacheStatus.tokens(12_400_000.0))
        assertEquals("1d 2h", PromptCacheStatus.idle(26 * 3_600_000.0))
        assertEquals("1h", PromptCacheStatus.idle(3_600_000.0))
    }

    @Test
    fun `a message carries only the choices that are set, and the set frames`() {
        val full = TurnOptions(permissionMode = "plan", model = "m", effort = "xhigh", thinking = false)
        assertEquals(
            json("""{"type":"message","clientMessageId":"c1","content":"hi","permissionMode":"plan","model":"m","effort":"xhigh","thinking":false}"""),
            ChatClientMessage.Message("c1", "hi", full).json,
        )
        assertEquals(
            json("""{"type":"message","clientMessageId":"c1","content":"hi","effort":"low"}"""),
            ChatClientMessage.Message("c1", "hi", TurnOptions(effort = "low")).json,
        )
        assertEquals(json("""{"type":"set_model","model":"claude-opus-5-5"}"""), ChatClientMessage.SetModel("claude-opus-5-5").json)
        assertEquals(json("""{"type":"set_effort","effort":"max"}"""), ChatClientMessage.SetEffort("max").json)
        assertEquals(json("""{"type":"set_thinking","enabled":false}"""), ChatClientMessage.SetThinking(false).json)
    }

    @Test
    fun `session_state reads the model, effort, thinking and the cache`() {
        val frame = ChatFrame.from(
            json(
                """{"type":"session_state","phase":"idle","model":"claude-opus-5-5","effort":"high","thinking":false,
                   "promptCache":{"ttlMs":3600000,"lastTurnEndedAt":5}}""",
            ),
        )
        val state = (frame as ChatFrame.SessionState).state
        assertEquals("claude-opus-5-5", state.model)
        assertEquals("high", state.effort)
        assertEquals(false, state.thinking)
        assertEquals(PromptCacheState(ttlMs = 3_600_000.0, lastTurnEndedAt = 5.0), state.promptCache)
        val bare = (ChatFrame.from(json("""{"type":"session_state","phase":"idle","effort":""}""")) as ChatFrame.SessionState).state
        assertNull(bare.model)
        assertNull("an empty effort is none", bare.effort)
        assertNull(bare.thinking)
        assertNull(bare.promptCache)
    }

    @Test
    fun `a pick holds against an older report, and a confirmed one follows the server`() {
        val settings = ChatSettings()
        settings.apply(SessionStateFrame(model = "opus", effort = "high", thinking = true))
        assertEquals(TurnOptions(model = "opus", effort = "high"), settings.turnOptions(TurnOptions()))
        assertEquals(ChatClientMessage.SetEffort("max"), settings.pickEffort(Effort.MAX))
        assertEquals(ChatClientMessage.SetThinking(false), settings.pickThinking(false))
        assertEquals(ChatClientMessage.SetModel("sonnet"), settings.pickModel("sonnet"))
        // A greeting sent before the picks arrived reports the old values.
        settings.apply(SessionStateFrame(model = "opus", effort = "high", thinking = true))
        assertEquals(listOf("sonnet", "max"), listOf(settings.model, settings.effort))
        assertFalse(settings.thinking)
        assertEquals(
            TurnOptions(permissionMode = "plan", model = "sonnet", effort = "max", thinking = false),
            settings.turnOptions(TurnOptions(permissionMode = "plan")),
        )
        // Confirmed: from now on the server's word is taken again.
        settings.apply(SessionStateFrame(model = "sonnet", effort = "max", thinking = false))
        settings.apply(SessionStateFrame(model = "haiku", effort = "low", thinking = true))
        assertEquals(listOf("haiku", "low"), listOf(settings.model, settings.effort))
        assertTrue(settings.thinking)
        // Thinking picked once keeps riding on messages, as the web's ref does.
        assertEquals(false, settings.turnOptions(TurnOptions()).thinking)
    }

    @Test
    fun `a report without the cache drops it, as the web does`() {
        val settings = ChatSettings()
        settings.apply(SessionStateFrame(promptCache = PromptCacheState(ttlMs = 1.0)))
        assertNotNull(settings.promptCache)
        settings.apply(SessionStateFrame(model = "opus"))
        assertNull(settings.promptCache)
        assertEquals("opus", settings.model)
    }

    @Test
    fun `a finished turn restarts the cache's clock, as done does on the web`() {
        val settings = ChatSettings()
        val usage = TurnUsage("m", 1_000, 10, 40_000, 9_000, 0.1, 0.8, coldStart = false)
        settings.turnEnded(usage, now = 5)
        assertNull("a cache nobody reported", settings.promptCache)
        settings.apply(
            SessionStateFrame(
                promptCache = PromptCacheState(300_000.0, lastTurnEndedAt = 1.0, billedPrefixTokens = 7.0, contextTokens = 58_700.0, compactedAt = 2.0),
            ),
        )
        settings.turnEnded(usage, now = 9_000)
        // What the turn did not measure keeps the figure in hand; a compaction ends with the turn that re-cached it.
        assertEquals(
            PromptCacheState(300_000.0, lastTurnEndedAt = 9_000.0, billedPrefixTokens = 50_000.0, contextTokens = 58_700.0),
            settings.promptCache,
        )
        settings.turnEnded(usage.copy(contextTokens = 61_000.0, cacheTtlMs = 3_600_000.0, compactedAt = 8_000.0), now = 10_000)
        assertEquals(
            PromptCacheState(3_600_000.0, lastTurnEndedAt = 10_000.0, billedPrefixTokens = 50_000.0, contextTokens = 61_000.0, compactedAt = 8_000.0),
            settings.promptCache,
        )
    }

    @Test
    fun `the prompt cache is read from session_state, absent without a TTL`() {
        val state = PromptCacheState.from(json("""{"ttlMs":300000,"lastTurnEndedAt":1760000000000,"billedPrefixTokens":42000}"""))
        assertEquals(300_000.0, state?.ttlMs)
        assertEquals(42_000.0, state?.billedPrefixTokens)
        assertNull(state?.contextTokens)
        assertNull(PromptCacheState.from(JsonNull))
    }

    @Test
    fun `a sent message carries the transcript's options`() {
        val chat = ChatTranscript()
        val message = chat.send("hello", TurnOptions(permissionMode = "plan"))
        assertEquals("plan", message.options.permissionMode)
        assertEquals(listOf(message.clientMessageId), chat.items.map { it.id })
    }
}
