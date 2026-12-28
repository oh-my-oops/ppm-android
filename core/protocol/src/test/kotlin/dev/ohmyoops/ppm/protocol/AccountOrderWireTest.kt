package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The account fields the accounts screens order and hold by, and the chats running on an account. */
class AccountOrderWireTest {
    private fun json(text: String) = Json.parseToJsonElement(text)

    @Test
    fun `an account carries its priority and what holds it`() {
        val claude = AccountInfo.from(
            json("""{"id":"a1","priority":5,"limitUntil":1798900000,"limitReason":"weekly","cooldownUntil":1798800000}"""),
        )!!
        assertEquals(5, claude.priority)
        assertEquals(1798900000L, claude.limitUntil)
        assertEquals("weekly", claude.limitReason)
        assertEquals(1798800000L, claude.cooldownUntil)
        assertEquals(0, AccountInfo.from(json("""{"id":"a1","priority":1.5,"limitUntil":null}"""))!!.priority)
        assertEquals(100, AccountInfo.from(json("""{"id":"a1","priority":900}"""))!!.priority)
    }

    @Test
    fun `codex and antigravity say when the server keeps them back`() {
        val codex = CodexAccount.from(json("""{"id":"c1","creditHold":{"until":1798800000,"reason":"x","at":1}}"""))!!
        assertEquals(CreditHold(1798800000L, false, "x"), codex.creditHold)
        val cleared = CodexAccount.from(json("""{"id":"c1","creditHold":{"until":null,"clearedAt":2}}"""))!!
        assertEquals(CreditHold(null, true), cleared.creditHold)
        assertNull(CodexAccount.from(json("""{"id":"c1"}"""))!!.creditHold)
        assertEquals(true, AntigravityAccount.from(json("""{"id":"g1","authFailed":true}"""))!!.authFailed)
    }

    @Test
    fun `a running chat names its account and its session`() {
        val chat = RunningChat.from(
            json("""{"provider":"claude","accountId":"a1","sessionId":"s1","project":"ppm","title":null}"""),
        )
        assertEquals(RunningChat("claude", "a1", "s1", "ppm", null), chat)
        assertNull(RunningChat.from(json("""{"accountId":"a1"}""")))
    }
}
