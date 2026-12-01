package dev.ohmyoops.ppm.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.WeakHashMap

/**
 * Which held rules change the viewer shows, if any (`rules-change-viewer-store.ts`): opened by the
 * `/rules-change/<card id>` link a Telegram rules card carries, drawn over the app by
 * `RulesChangeViewerHost` (a dialog on a tablet, a bottom sheet on a phone).
 */
class AppRulesChange {
    var openId by mutableStateOf<String?>(null)
        private set

    /** Only a card id of the server's own shape (a UUID): it goes into an address. */
    fun open(id: String) {
        if (CARD_ID_RE.matches(id)) openId = id
    }

    fun close() {
        openId = null
    }

    private companion object {
        val CARD_ID_RE = Regex("^[0-9a-fA-F-]{36}$")
    }
}

private val holders = WeakHashMap<AppModel, AppRulesChange>()

val AppModel.rulesChange: AppRulesChange
    get() = synchronized(holders) { holders.getOrPut(this) { AppRulesChange() } }
