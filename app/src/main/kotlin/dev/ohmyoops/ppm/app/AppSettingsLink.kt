package dev.ohmyoops.ppm.app

import androidx.compose.runtime.snapshotFlow
import dev.ohmyoops.ppm.app.ui.SettingsCategory
import dev.ohmyoops.ppm.app.ui.settings.assistant.ASSISTANT_SETTINGS_TABS
import dev.ohmyoops.ppm.app.ui.settings.assistant.AssistantSettingsTab
import dev.ohmyoops.ppm.app.ui.settings.vault.VaultFocus
import dev.ohmyoops.ppm.state.workspace.SettingsDeepLink
import dev.ohmyoops.ppm.state.workspace.VaultDeepLink
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * `openSettingsFromAddress`: opens the Settings pane a link names (`/?openSettings=<category>`, from
 * the Assistant or a Telegram card), on the PPM Assistant's sub-tab when it names one. An unknown
 * pane opens nothing. On a tablet it waits for the restored windows, as a `settings` tab link does.
 */
fun AppModel.openSettingsLink(link: SettingsDeepLink) {
    val category = SettingsCategory.resolveOrNull(link.category) ?: return
    // The old PPMBot pane is now PPM Assistant → Sessions & Telegram (`RETIRED_CATEGORIES`).
    if (link.category == "ppmbot") AssistantSettingsTab.tab = "sessions"
    val tab = link.assistantTab?.takeIf { t -> ASSISTANT_SETTINGS_TABS.any { it.first == t } }
    if (category == SettingsCategory.Assistant && tab != null) AssistantSettingsTab.tab = tab
    scope.launch {
        snapshotFlow { !wide || windowState.restored }.first { it }
        openSettings(category.id)
    }
}

/**
 * `openVaultFromAddress`: Settings → Vault on the item a link names (`/?openVault=<id>`, a vault
 * card's Telegram notice); the pane brings it into view and marks it. A locked tier still asks for
 * its password there.
 */
fun AppModel.openVaultLink(link: VaultDeepLink) {
    VaultFocus.itemId = link.itemId
    scope.launch {
        snapshotFlow { !wide || windowState.restored }.first { it }
        openSettings(SettingsCategory.Vault.id)
    }
}
