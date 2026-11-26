package dev.ohmyoops.ppm.state.workspace

/*
 * `/?openSettings=<category>` (`settings-deep-link.ts`): the address the PPM Assistant gives for a
 * setting it may not change (a token, a password) and that its Telegram cards open. It lands on that
 * Settings pane, nothing more. `assistant:<sub-tab>` also picks the PPM Assistant pane's sub-tab
 * (`assistant:changes` for the settings the Assistant changed). The value is untrusted, so it is
 * only ever narrowed to a known pane by whoever opens it; anything else opens nothing.
 */

const val SETTINGS_LINK_PARAM = "openSettings"

data class SettingsDeepLink(
    val category: String,
    /** For the PPM Assistant pane: which sub-tab. */
    val assistantTab: String?,
)

private val SETTINGS_LINK_VALUE = Regex("""^[a-z][a-z-]{0,39}(?::[a-z][a-z-]{0,39})?$""")

/**
 * `/?openVault=<item id>` (or `=all`, `vault-deep-link.ts`): Settings → Vault, on that item. Any
 * value that is not an item id opens the pane itself.
 */
data class VaultDeepLink(val itemId: String?)

/** `vaultLinkFromSearch` for one value. */
fun vaultDeepLinkOf(raw: String): VaultDeepLink =
    VaultDeepLink(raw.takeIf { it != dev.ohmyoops.ppm.protocol.VAULT_LINK_ALL && dev.ohmyoops.ppm.protocol.isVaultItemId(it) })

/** `settingsLinkFromSearch` for one value: null when it is not a category's shape. */
fun settingsDeepLinkOf(raw: String): SettingsDeepLink? {
    if (!SETTINGS_LINK_VALUE.matches(raw)) return null
    val category = raw.substringBefore(':')
    val tab = raw.substringAfter(':', "").takeIf { it.isNotEmpty() }
    return SettingsDeepLink(category, if (category == "assistant") tab else null)
}
