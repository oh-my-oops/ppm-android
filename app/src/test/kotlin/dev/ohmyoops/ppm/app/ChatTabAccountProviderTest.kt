package dev.ohmyoops.ppm.app

import dev.ohmyoops.ppm.protocol.PickedAccount
import dev.ohmyoops.ppm.protocol.SessionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * ppm/219: a Claude chat's account chip read "shopee 1 · Google AI Ultra", an Antigravity account.
 * The chip must never name an account of a provider the chat is not on.
 */
class ChatTabAccountProviderTest {
    private val agyAccount = PickedAccount("default", "shopee 1 · Google AI Ultra")

    @Test
    fun `a new chat that changes provider forgets the account it was served by`() {
        val tab = ChatTab("t", null, "p", "antigravity")
        tab.servingAccount = agyAccount
        tab.chooseProvider("claude")
        assertEquals("claude", tab.providerId)
        assertNull(tab.servingAccount)
    }

    @Test
    fun `a new chat that keeps its provider keeps its account`() {
        val tab = ChatTab("t", null, "p", "claude")
        tab.servingAccount = PickedAccount("a", "Alpha")
        tab.chooseProvider("claude")
        assertEquals(PickedAccount("a", "Alpha"), tab.servingAccount)
    }

    @Test
    fun `a tab holding a session is on that session's provider whatever it was told`() {
        val tab = ChatTab("t", SessionInfo("s", "claude", "Chat"), "p", "antigravity")
        assertEquals("claude", tab.providerId)
    }
}
