package dev.ohmyoops.ppm.state.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** `settings-deep-link.test.ts`: `?openSettings=<category>[:<sub-tab>]`, narrowed before anything opens. */
class SettingsDeepLinkTest {
    @Test
    fun `a category, and the Assistant's sub-tab`() {
        assertEquals(SettingsDeepLink("notifications", null), settingsDeepLinkOf("notifications"))
        assertEquals(SettingsDeepLink("assistant", "changes"), settingsDeepLinkOf("assistant:changes"))
        // Only the Assistant's pane has sub-tabs.
        assertEquals(SettingsDeepLink("vault", null), settingsDeepLinkOf("vault:items"))
    }

    @Test
    fun `anything not a category's shape is nothing`() {
        for (bad in listOf("", "Vault", "../x", "a:b:c", "1abc", "a b", "x".repeat(41))) assertNull(bad, settingsDeepLinkOf(bad))
    }

    @Test
    fun `a ppm link carries it, with or without a project`() {
        assertEquals(SettingsDeepLink("assistant", "changes"), parsePpmLink("ppm://host/?openSettings=assistant%3Achanges")!!.state.openSettings)
        assertEquals(SettingsDeepLink("notifications", null), parsePpmLink("ppm://host/project/demo?x=1&openSettings=notifications")!!.state.openSettings)
        assertNull(parsePpmLink("ppm://host/?openSettings=%3Cscript%3E")!!.state.openSettings)
        assertNull(parsePpmLink("ppm://host/")!!.state.openSettings)
    }

    @Test
    fun `a vault link names an item, or opens the pane`() {
        val id = "0f8fad5b-d9cb-469f-a165-70867728950e"
        assertEquals(VaultDeepLink(id), vaultDeepLinkOf(id))
        assertEquals(VaultDeepLink(null), vaultDeepLinkOf("all"))
        assertEquals(VaultDeepLink(null), vaultDeepLinkOf("<script>"))
        assertEquals(VaultDeepLink(id), parsePpmLink("ppm://host/?openVault=$id")!!.state.openVault)
        assertEquals(VaultDeepLink(null), parsePpmLink("ppm://host/?openVault=all")!!.state.openVault)
        assertNull(parsePpmLink("ppm://host/?openSettings=vault")!!.state.openVault)
    }
}
