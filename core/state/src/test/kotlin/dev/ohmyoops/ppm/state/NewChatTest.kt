package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.AccountPick
import dev.ohmyoops.ppm.protocol.ChatPreparationSettings
import dev.ohmyoops.ppm.protocol.PickedAccount
import dev.ohmyoops.ppm.protocol.PreparedChat
import dev.ohmyoops.ppm.protocol.ProviderDefaults
import dev.ohmyoops.ppm.protocol.ProviderInfo
import dev.ohmyoops.ppm.state.workspace.MemoryValues
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a new chat tab is resolved from (chat-preference-local-cache.ts), and its one preparation (new-chat-prepare-client.ts). */
class NewChatTest {
    private fun prepared(provider: String, pick: AccountPick) = PreparedChat(
        resolvedProviderId = provider, providerId = provider, settings = ChatPreparationSettings(provider, null, emptyMap()),
        providers = emptyList(), pickedAccount = pick, usage = null, draft = null, tags = null, slash = null,
    )

    @Test
    fun `late provider response cannot repopulate evicted or reused registration`() {
        val values = MemoryValues()
        val requestCache = NewChatCache(values, "server-a")
        val currentCache = NewChatCache(values, "server-a")
        val before = requestCache.projectRevision("app")
        val old = listOf(ProviderInfo("old", "Old"))
        currentCache.forgetProject("app")
        assertFalse(requestCache.writeProvidersIfCurrent("app", before, old))
        assertNull(currentCache.providers("app"))
        val fresh = listOf(ProviderInfo("new", "New"))
        assertTrue(currentCache.writeProvidersIfCurrent("app", currentCache.projectRevision("app"), fresh))
        assertFalse(requestCache.writeProvidersIfCurrent("app", before, old))
        assertEquals(fresh, currentCache.providers("app"))
        assertEquals(0L, NewChatCache(values, "server-b").projectRevision("app"))
    }

    @Test
    fun `forgetting project providers preserves server settings and other projects`() {
        val values = MemoryValues()
        val cache = NewChatCache(values, "server-a")
        val other = NewChatCache(values, "server-b")
        val settings = ChatPreparationSettings("codex", null, emptyMap())
        cache.writeSettings(settings)
        val providers = listOf(ProviderInfo("codex", "Codex"))
        cache.writeProviders("old", providers)
        cache.writeProviders("kept", providers)
        other.writeProviders("old", providers)
        cache.forgetProject("old")
        assertNull(cache.providers("old"))
        assertEquals(providers, cache.providers("kept"))
        assertEquals(providers, other.providers("old"))
        assertEquals(settings, cache.settings())
    }

    @Test
    fun `the settings and providers come back as they went in, per server and project`() {
        val values = MemoryValues()
        val cache = NewChatCache(values, "server-a")
        assertNull(cache.settings())
        val settings = ChatPreparationSettings(
            "codex", "follow-focus", mapOf("claude" to "default"),
            // The defaults a new chat's chip shows survive the round trip, a provider with no mode included.
            mapOf("claude" to ProviderDefaults("claude-sonnet-5", "low"), "codex" to ProviderDefaults("gpt-6-astra", null)),
        )
        cache.writeSettings(settings)
        cache.writeProviders("my app", listOf(ProviderInfo("claude", "Claude"), ProviderInfo("codex", "Codex")))
        assertEquals(settings, cache.settings())
        assertEquals(listOf("claude", "codex"), cache.providers("my app")?.map { it.id })
        assertNull(cache.providers("other"))
        assertNull(NewChatCache(values, "server-b").settings())
    }

    @Test
    fun `a tab is prepared once, joined while it is fresh, and forgotten once it has a session`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[kotlinx.coroutines.Job]))
        val preparations = ChatPreparations(scope, joinMillis = 50)
        val answer = CompletableDeferred<PreparedChat>()
        var asked = 0
        val applied = mutableListOf<Boolean>()
        val first = preparations.start("t1", { asked++; answer.await() }) { _, current -> applied += current }
        val joined = preparations.start("t1", { asked++; answer.await() }) { _, current -> applied += current }
        assertSame(first, joined)
        answer.complete(prepared("mock", AccountPick.None))
        first.await()
        assertEquals(1, asked)
        assertEquals(listOf(true), applied)
        assertTrue(preparations.isPrepared("t1"))
        assertTrue(preparations.foundNoAccount("t1", "mock"))
        assertFalse(preparations.foundNoAccount("t1", "claude"))
        // Past the join window the answer is let go, but what it taught stays.
        delay(150)
        assertNull(preparations["t1"])
        assertTrue(preparations.isPrepared("t1"))
        preparations.forget("t1")
        assertFalse(preparations.isPrepared("t1"))
        assertFalse(preparations.foundNoAccount("t1", "mock"))
        scope.cancel()
    }

    @Test
    fun `an answer that lands after the tab moved on is not the tab's, and a failure is only its asker's`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[kotlinx.coroutines.Job]))
        val preparations = ChatPreparations(scope, joinMillis = 50)
        val answer = CompletableDeferred<PreparedChat>()
        val applied = mutableListOf<Boolean>()
        val late = preparations.start("t1", { answer.await() }) { _, current -> applied += current }
        preparations.forget("t1")
        answer.complete(prepared("claude", AccountPick.Picked(PickedAccount("a1", null))))
        late.await()
        assertEquals(listOf(false), applied)
        assertFalse(preparations.isPrepared("t1"))
        val failed = preparations.start("t2", { error("server down") }) { _, _ -> }
        val error = runCatching { failed.await() }.exceptionOrNull()
        assertEquals("server down", error?.message)
        assertFalse(preparations.isPrepared("t2"))
        scope.cancel()
    }

    @Test
    fun `the preparation cache asks once while fresh, joins a request on its way, and forgets a failure`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[kotlinx.coroutines.Job]))
        var clock = 0L
        val cache = ChatPreparationCache(scope, now = { clock }, ttlMillis = 1_000, timeoutMillis = 100)
        val gate = CompletableDeferred<Unit>()
        var asked = 0
        val claude = listOf(ProviderInfo("claude", "Claude"))
        val fetch: suspend () -> List<ProviderInfo> = { asked++; gate.await(); claude }
        val first = scope.async { cache.providers("p", fetch) }
        val joined = scope.async { cache.providers("p", fetch) }
        delay(10)
        assertNull(cache.peekProviders("p"))
        gate.complete(Unit)
        assertEquals(claude, first.await())
        assertEquals(claude, joined.await())
        assertEquals(claude, cache.peekProviders("p"))
        assertEquals(claude, cache.providers("p", fetch))
        assertEquals(1, asked)
        // Stale: asked again.
        clock = 1_000
        assertNull(cache.peekProviders("p"))
        cache.providers("p", fetch)
        assertEquals(2, asked)
        // A failure is not kept, and a request that never answers times out.
        val failed = runCatching { cache.providers("q") { error("down") } }.exceptionOrNull()
        assertEquals("down", failed?.message)
        assertEquals(claude, cache.providers("q") { claude })
        val silent = runCatching { cache.settings("p") { CompletableDeferred<ChatPreparationSettings>().await() } }.exceptionOrNull()
        assertEquals("Chat preparation timed out. Please retry.", silent?.message)
        scope.cancel()
    }

    @Test
    fun `a seeded list opens fresh, and clear drops everything and moves the generation on`() = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[kotlinx.coroutines.Job]))
        var clock = 0L
        val cache = ChatPreparationCache(scope, now = { clock }, ttlMillis = 1_000)
        val mock = listOf(ProviderInfo("mock", "Mock"))
        cache.seedProviders("p", mock)
        assertEquals(mock, cache.peekProviders("p"))
        assertEquals(mock, cache.providers("p") { error("not asked") })
        val before = cache.generation
        cache.clear()
        assertEquals(before + 1, cache.generation)
        assertNull(cache.peekProviders("p"))
        clock = 5
        assertEquals(emptyList<ProviderInfo>(), cache.providers("p") { emptyList() })
        scope.cancel()
    }
}
