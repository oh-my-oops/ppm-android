package dev.ohmyoops.ppm.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.protocol.CARD_FILE_ID_RE
import java.util.WeakHashMap

/**
 * Which report-card file the full-screen viewer shows, if any (`card-file-viewer-store.ts`): opened by
 * a card's Open button or a `ppm://<server>/card-file/<id>` link, drawn over the whole app by
 * `CardFileViewerHost`.
 */
class AppCardFiles {
    var openId by mutableStateOf<String?>(null)
        private set

    /** Only an id of the server's own shape: it goes into an address. */
    fun open(id: String) {
        if (CARD_FILE_ID_RE.matches(id)) openId = id
    }

    fun close() {
        openId = null
    }
}

private val holders = WeakHashMap<AppModel, AppCardFiles>()

val AppModel.cardFiles: AppCardFiles
    get() = synchronized(holders) { holders.getOrPut(this) { AppCardFiles() } }
