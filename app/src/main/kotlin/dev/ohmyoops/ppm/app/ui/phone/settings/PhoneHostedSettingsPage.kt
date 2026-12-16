package dev.ohmyoops.ppm.app.ui.phone.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.AccountsSettingsSection
import dev.ohmyoops.ppm.app.ui.AiProviderSettingsSection
import dev.ohmyoops.ppm.app.ui.AiResourcesSettingsSection
import dev.ohmyoops.ppm.app.ui.CloudSettingsSection
import dev.ohmyoops.ppm.app.ui.DatabaseDriversSection
import dev.ohmyoops.ppm.app.ui.DesignSettingsSection
import dev.ohmyoops.ppm.app.ui.ExtensionsSettingsSection
import dev.ohmyoops.ppm.app.ui.FilesSettingsSection
import dev.ohmyoops.ppm.app.ui.JiraSettingsSection
import dev.ohmyoops.ppm.app.ui.KeyboardShortcutsSection
import dev.ohmyoops.ppm.app.ui.LanguageServersSection
import dev.ohmyoops.ppm.app.ui.McpSettingsSection
import dev.ohmyoops.ppm.app.ui.ProxySettingsSection
import dev.ohmyoops.ppm.app.ui.RemoteAccessSettingsSection
import dev.ohmyoops.ppm.app.ui.RemoteDesktopSettingsSection
import dev.ohmyoops.ppm.app.ui.SettingsCategory
import dev.ohmyoops.ppm.app.ui.ToolsSettingsSection
import dev.ohmyoops.ppm.app.ui.VoiceSection
import dev.ohmyoops.ppm.app.ui.settings.assistant.AssistantSettingsSection
import dev.ohmyoops.ppm.app.ui.settings.vault.VaultSettingsSection
import dev.ohmyoops.ppm.design.LocalPpmTokens

/**
 * A phone page that hosts a tablet Settings section as it is, under the sub-page header and in a
 * scroll, as the Memory page does: the section itself sizes its targets for a phone.
 */
@Composable
fun PhoneHostedSettingsPage(title: String, tag: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .background(LocalPpmTokens.current.bgSolid.color)
            .testTag(tag),
    ) {
        PhoneSettingsSubPageHeader(title = title, onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) { content() }
    }
}

/**
 * The tablet's pane of [category], for the phone pages that host it whole: the sections with no
 * page of their own, and the "all settings" pages under Accounts and AI Provider. The categories
 * with a phone page of their own (Memory, Notifications, Appearance, Servers, Schedules, Storage,
 * General) are not drawn here.
 */
@Composable
internal fun PhoneHostedSectionContent(model: AppModel, category: SettingsCategory) {
    when (category) {
        SettingsCategory.Accounts -> AccountsSettingsSection(model)
        SettingsCategory.Ai -> AiProviderSettingsSection(model)
        SettingsCategory.Tools -> ToolsSettingsSection(model)
        SettingsCategory.Journal -> dev.ohmyoops.ppm.app.ui.journal.JournalSettingsSection(model)
        SettingsCategory.Overnight -> dev.ohmyoops.ppm.app.ui.settings.overnight.OvernightSettingsSection(model)
        SettingsCategory.Mcp -> McpSettingsSection(model)
        SettingsCategory.AiResources -> AiResourcesSettingsSection(model)
        SettingsCategory.Assistant -> AssistantSettingsSection(model)
        SettingsCategory.Vault -> VaultSettingsSection(model)
        SettingsCategory.Approvals -> dev.ohmyoops.ppm.app.ui.settings.approvals.RememberedApprovalsSection(model)
        SettingsCategory.Design -> DesignSettingsSection(model)
        SettingsCategory.Voice -> VoiceSection(model)
        SettingsCategory.Shortcuts -> KeyboardShortcutsSection(model)
        SettingsCategory.RemoteAccess -> RemoteAccessSettingsSection(model)
        SettingsCategory.Cloud -> CloudSettingsSection(model)
        SettingsCategory.Proxy -> ProxySettingsSection(model)
        SettingsCategory.Extensions -> ExtensionsSettingsSection(model)
        SettingsCategory.Jira -> JiraSettingsSection(model)
        SettingsCategory.Files -> FilesSettingsSection(model)
        SettingsCategory.LanguageServers -> LanguageServersSection(model)
        SettingsCategory.DatabaseDrivers -> DatabaseDriversSection(model)
        SettingsCategory.RemoteDesktop -> RemoteDesktopSettingsSection(model)
        SettingsCategory.WebBrowser -> dev.ohmyoops.ppm.app.ui.webbrowser.WebBrowserSettingsSection(model)
        SettingsCategory.General,
        SettingsCategory.Appearance,
        SettingsCategory.Servers,
        SettingsCategory.Memory,
        SettingsCategory.Notifications,
        SettingsCategory.Schedules,
        SettingsCategory.QueryAudit,
        -> Unit
    }
}
