package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.LinkedSessionUnlinks
import dev.ohmyoops.ppm.protocol.McpSignInDismissals
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.long
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** What the web keeps on the server for every device (`/api/settings/ui-prefs`) that this app reads. */
data class UiPrefs(
    /** `recent`, `priority` or `name`; null when never chosen. */
    val projectSortMode: String? = null,
    /** When each project was last opened, epoch ms. */
    val recentOpen: Map<String, Long> = emptyMap(),
    val sidebarCollapsed: Boolean? = null,
    /** In CSS px, 200–600; null when never set or out of range, as the web reads it. */
    val sidebarWidth: Int? = null,
    /** Keep the screen on while a turn runs; the web's default is on. */
    val keepScreenAwake: Boolean? = null,
    /** The look of every floating window: `auto`, `windows` or `macos`. */
    val explorerSkin: String? = null,
    /** A panel's tabs wrapped onto as many rows as they need, instead of scrolling sideways. */
    val tabWrap: Boolean? = null,
    /** The MCP servers whose sign-in bar was hidden; null when the stored value is not a list. */
    val mcpSignInDismissed: List<String>? = null,
    /** The sidebar section open on the desktop layout; null when never set or not a section id. */
    val sidebarActiveTab: String? = null,
    /** The sections in the order the rail was dragged into, valid and once each; null when the stored value is not a list. */
    val sidebarTabOrder: List<String>? = null,
    /** How the Source Control panel lists changed files: `flat` or `tree`. */
    val gitStatusViewMode: String? = null,
    /** Editor word wrap (`wordWrap`), shared across desktop clients. */
    val wordWrap: Boolean? = null,
    /** Tab bar style (`editorTabStyle`): `default`, `boxed` or `pill`. */
    val editorTabStyle: String? = null,
    /** Inline git blame in editor (`inlineBlame`). */
    val inlineBlame: Boolean? = null,
    /** VS Code's change bars in the editor's gutter (`gutterChanges`); unset means off until the tour asks. */
    val gutterChanges: Boolean? = null,
    /** Diffs side by side rather than inline (`diffSideBySide`): the diff tab and Review changes; a phone is always inline. */
    val diffSideBySide: Boolean? = null,
    /** Design Canvas floating window mode (`designWindows`). */
    val designWindows: Boolean? = null,
    /** Remote Desktop stats overlay (`remoteDesktopStatsVisible`). */
    val remoteDesktopStatsVisible: Boolean? = null,
    /** Remote Desktop warning gate dismissed (`remoteDesktopWarningDismissed`). */
    val remoteDesktopWarningDismissed: Boolean? = null,
    /** Jira integration enabled (`jiraEnabled`). */
    val jiraEnabled: Boolean? = null,
    /** Per-chat hidden linked sessions (`unlinkedSessions`: `chatId -> linkedSessionId -> epochMs`). */
    val unlinkedSessions: Map<String, Map<String, Long>> = emptyMap(),
    /** The feature tags already opened (`seenFeatureBadges`); null when the stored value is not a list. */
    val seenFeatureBadges: List<String>? = null,
    /** Where the user put rail items (`railPlacements`: id -> `rail`/`more`/`hidden`); null when not a map. */
    val railPlacements: Map<String, String>? = null,
    /** Every item on the rail at once, as before ppm/164 (`railClassic`). */
    val railClassic: Boolean? = null,
) {
    /** The same keys as the server's, which [from] reads back: what a device keeps between starts. */
    fun toJson(): JsonObject = buildJsonObject {
        projectSortMode?.let { put("projectSortMode", it) }
        put("recentOpen", JsonObject(recentOpen.mapValues { JsonPrimitive(it.value) }))
        sidebarCollapsed?.let { put("sidebarCollapsed", it) }
        sidebarWidth?.let { put("sidebarWidth", it) }
        keepScreenAwake?.let { put("keepScreenAwake", it) }
        explorerSkin?.let { put("explorerSkin", it) }
        tabWrap?.let { put("tabWrap", it) }
        mcpSignInDismissed?.let { names -> put("mcpSignInDismissed", JsonArray(names.map(::JsonPrimitive))) }
        sidebarActiveTab?.let { put("sidebarActiveTab", it) }
        sidebarTabOrder?.let { ids -> put("sidebarTabOrder", JsonArray(ids.map(::JsonPrimitive))) }
        gitStatusViewMode?.let { put("gitStatusViewMode", it) }
        wordWrap?.let { put("wordWrap", it) }
        editorTabStyle?.let { put("editorTabStyle", it) }
        inlineBlame?.let { put("inlineBlame", it) }
        gutterChanges?.let { put("gutterChanges", it) }
        diffSideBySide?.let { put("diffSideBySide", it) }
        designWindows?.let { put("designWindows", it) }
        remoteDesktopStatsVisible?.let { put("remoteDesktopStatsVisible", it) }
        remoteDesktopWarningDismissed?.let { put("remoteDesktopWarningDismissed", it) }
        jiraEnabled?.let { put("jiraEnabled", it) }
        if (unlinkedSessions.isNotEmpty()) put("unlinkedSessions", LinkedSessionUnlinks.encode(unlinkedSessions))
        seenFeatureBadges?.let { ids -> put("seenFeatureBadges", JsonArray(ids.map(::JsonPrimitive))) }
        railPlacements?.let { map -> put("railPlacements", JsonObject(map.mapValues { JsonPrimitive(it.value) })) }
        railClassic?.let { put("railClassic", it) }
    }

    companion object {
        /** Reads the prefs as the web does: a value of the wrong kind, or a width out of range, is left out. */
        fun from(json: JsonElement?): UiPrefs = UiPrefs(
            projectSortMode = json["projectSortMode"].string,
            recentOpen = json["recentOpen"].obj.orEmpty().mapNotNull { (name, at) -> at.long?.let { name to it } }.toMap(),
            sidebarCollapsed = json["sidebarCollapsed"].bool,
            sidebarWidth = json["sidebarWidth"].double?.takeIf { it in 200.0..600.0 }?.toInt(),
            keepScreenAwake = json["keepScreenAwake"].bool,
            explorerSkin = json["explorerSkin"].string?.takeIf { it in EXPLORER_SKINS },
            tabWrap = json["tabWrap"].bool,
            mcpSignInDismissed = McpSignInDismissals.sanitized(json["mcpSignInDismissed"]),
            sidebarActiveTab = json["sidebarActiveTab"].string?.takeIf(::isSidebarTab),
            sidebarTabOrder = json["sidebarTabOrder"].array?.mapNotNull { it.string?.takeIf(::isSidebarTab) }?.distinct(),
            gitStatusViewMode = json["gitStatusViewMode"].string?.takeIf { it in GIT_VIEW_MODES },
            wordWrap = json["wordWrap"].bool,
            editorTabStyle = json["editorTabStyle"].string?.takeIf { it in EDITOR_TAB_STYLES },
            inlineBlame = json["inlineBlame"].bool,
            gutterChanges = json["gutterChanges"].bool,
            diffSideBySide = json["diffSideBySide"].bool,
            designWindows = json["designWindows"].bool,
            remoteDesktopStatsVisible = json["remoteDesktopStatsVisible"].bool,
            remoteDesktopWarningDismissed = json["remoteDesktopWarningDismissed"].bool,
            jiraEnabled = json["jiraEnabled"].bool,
            unlinkedSessions = LinkedSessionUnlinks.parse(json["unlinkedSessions"]) ?: emptyMap(),
            seenFeatureBadges = json["seenFeatureBadges"].array?.mapNotNull { it.string }?.distinct(),
            railPlacements = json["railPlacements"].obj?.let { map ->
                map.entries.asSequence()
                    .mapNotNull { (id, p) -> p.string?.takeIf { id.isNotEmpty() && id.length <= 200 && it in RAIL_PLACES }?.let { id to it } }
                    .take(200).toMap()
            },
            railClassic = json["railClassic"].bool,
        )

        private val EXPLORER_SKINS = setOf("auto", "windows", "macos")
        private val RAIL_PLACES = setOf("rail", "more", "hidden")
        private val GIT_VIEW_MODES = setOf("flat", "tree")
        private val EDITOR_TAB_STYLES = setOf("default", "boxed", "pill")

        private val SIDEBAR_TABS = setOf("explorer", "git", "database", "search", "jira", "ai-resources", "history", "tunnels", "teams", "designs", "specs")

        /** A section of the web's sidebar, an extension's view (`ext:`) included (`isValidSidebarTab`). */
        private fun isSidebarTab(id: String): Boolean = id in SIDEBAR_TABS || id.startsWith("ext:")
    }
}

suspend fun ApiClient.uiPrefs(): UiPrefs = UiPrefs.from(call("GET", "/api/settings/ui-prefs"))

/** Merges [changes] into the stored prefs; the server ignores keys it does not know. */
suspend fun ApiClient.putUiPrefs(changes: JsonObject) {
    call("PUT", "/api/settings/ui-prefs", body = changes)
}

/** The keyboard shortcuts changed in Settings (`/api/settings/keybindings`), by action id; a value that is not text is left out. */
suspend fun ApiClient.keybindings(): Map<String, String> =
    call("GET", "/api/settings/keybindings").obj.orEmpty().mapNotNull { (id, combo) -> combo.string?.let { id to it } }.toMap()
