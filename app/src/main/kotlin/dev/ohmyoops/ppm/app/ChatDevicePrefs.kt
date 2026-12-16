package dev.ohmyoops.ppm.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.state.ChatViewMode
import dev.ohmyoops.ppm.state.SessionArchive
import dev.ohmyoops.ppm.state.SessionStatusFilter
import dev.ohmyoops.ppm.state.UsageLimitBanner
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * How this device shows chats, kept on it as the web keeps them in `localStorage`: the view mode
 * (`ppm.chat.viewMode`, `chat-view-mode-store.ts`), and the history list's status filter and
 * auto-archive days (`ppm.chatHistory.*`, `chat-history-filter-store.ts`).
 */
class ChatDevicePrefs(private val store: KeyValueStore) {
    var viewMode by mutableStateOf(ChatViewMode.of(store.get(VIEW_MODE_KEY)))
        private set

    var statusFilter by mutableStateOf(SessionStatusFilter.of(store.get(FILTER_KEY)) ?: SessionStatusFilter.ACTIVE)
        private set

    var autoArchiveDays by mutableStateOf(store.get(AUTO_KEY)?.toIntOrNull()?.takeIf { it in SessionArchive.AUTO_ARCHIVE_DAYS } ?: 0)
        private set

    /** The usage banner's dismissals (`ppm.usage-banner-dismissed`): `{ [dismissKey]: period }`. */
    var usageBannerDismissed by mutableStateOf(readDismissed(store.get(USAGE_BANNER_KEY)))
        private set

    /** Settings → General → Chat: Escape stops the running turn (`escapeStopsTurn`, on by default). */
    var escapeStopsTurn by mutableStateOf(store.get(ESCAPE_STOPS_KEY) != "false")
        private set

    /** Settings → General → Chat: MCP, web and search calls as compact rows (`compactToolRows`, on by default). */
    var compactToolRows by mutableStateOf(store.get(COMPACT_ROWS_KEY) != "false")
        private set

    fun chooseEscapeStopsTurn(on: Boolean) {
        escapeStopsTurn = on
        store.put(ESCAPE_STOPS_KEY, on.toString())
    }

    fun chooseCompactToolRows(on: Boolean) {
        compactToolRows = on
        store.put(COMPACT_ROWS_KEY, on.toString())
    }

    fun dismissUsageBanner(key: String, period: String) {
        usageBannerDismissed = UsageLimitBanner.withDismissal(usageBannerDismissed, key, period)
        store.put(USAGE_BANNER_KEY, JsonObject(usageBannerDismissed.mapValues { JsonPrimitive(it.value) }).toString())
    }

    fun chooseViewMode(mode: ChatViewMode) {
        viewMode = mode
        store.put(VIEW_MODE_KEY, mode.wire)
    }

    /** Normal → Thinking → Verbose → Normal (Ctrl+O, and View in the ··· menu). */
    fun cycleViewMode() = chooseViewMode(viewMode.next())

    fun chooseStatus(filter: SessionStatusFilter) {
        statusFilter = filter
        store.put(FILTER_KEY, filter.wire)
    }

    fun chooseAutoArchive(days: Int) {
        if (days !in SessionArchive.AUTO_ARCHIVE_DAYS) return
        autoArchiveDays = days
        store.put(AUTO_KEY, days.toString())
    }

    companion object {
        const val VIEW_MODE_KEY = "ppm.chat.viewMode"
        const val FILTER_KEY = "ppm.chatHistory.status"
        const val AUTO_KEY = "ppm.chatHistory.autoArchiveDays"
        const val USAGE_BANNER_KEY = "ppm.usage-banner-dismissed"
        const val ESCAPE_STOPS_KEY = "ppm.chat.escapeStopsTurn"
        const val COMPACT_ROWS_KEY = "ppm.chat.compactToolRows"

        internal fun readDismissed(raw: String?): Map<String, String> = try {
            (Json.parseToJsonElement(raw ?: "{}") as? JsonObject)
                ?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.let { k to it.content } }
                ?.toMap().orEmpty()
        } catch (_: Exception) {
            emptyMap()
        }
    }
}
