package dev.ohmyoops.ppm.app.ui

import dev.ohmyoops.ppm.app.AppModel

/**
 * The `settings:changed` sections each Settings category shows (`useSettingsChanged` in its
 * section): a change to one from another device, the CLI or the Assistant makes the open pane
 * read its values again.
 */
internal fun settingsSectionsShown(category: SettingsCategory): List<String> = when (category) {
    SettingsCategory.Ai, SettingsCategory.Tools -> listOf("ai")
    SettingsCategory.Files -> listOf("files")
    SettingsCategory.Notifications -> listOf("notifications", "telegram", "clawbot")
    SettingsCategory.Mcp, SettingsCategory.AiResources -> listOf("mcp")
    SettingsCategory.Accounts -> listOf("accounts")
    SettingsCategory.Proxy -> listOf("proxy")
    SettingsCategory.QueryAudit -> listOf("query-audit", "session-trace")
    SettingsCategory.Shortcuts -> listOf("keybindings")
    else -> emptyList()
}

/**
 * Moves whenever what [category]'s pane shows changed elsewhere; the pane is drawn again under it,
 * so it reads its values afresh (an edit still unsaved there is dropped, as a reload drops it).
 */
internal fun settingsLiveRevision(model: AppModel, category: SettingsCategory): Int =
    model.liveSync.revision(settingsSectionsShown(category)) +
        if (category == SettingsCategory.Extensions) model.liveSync.extensionsRevision else 0

/**
 * The categories whose pane reads again by itself when [settingsLiveRevision] moves, keeping what the
 * person is on: AI Provider's provider tab and scroll position (`useSettingsChanged` in the web's
 * `ai-settings-section.tsx` re-reads and keeps the open tab), and Tools' scroll position and edit
 * state. Re-creating such a pane under the revision sent it back to the top (and AI Provider back
 * to its first tab) after every save, because ppm-rs announces a save without naming the app that
 * made it, so the app takes its own save for another device's.
 */
private val SELF_REFRESHING_CATEGORIES = setOf(SettingsCategory.Ai, SettingsCategory.Tools)

/** What a category's pane is re-created under: [settingsLiveRevision], except for the panes that read again themselves. */
internal fun settingsRemountKey(model: AppModel, category: SettingsCategory): Int =
    if (category in SELF_REFRESHING_CATEGORIES) 0 else settingsLiveRevision(model, category)

/** The key of a phone full page (Storage shows the session trace, which has no tablet category). */
internal fun phoneSettingsRemountKey(model: AppModel, category: SettingsCategory?, storage: Boolean): Int =
    (category?.let { settingsRemountKey(model, it) } ?: 0) + if (storage) model.liveSync.revision(listOf("session-trace")) else 0
