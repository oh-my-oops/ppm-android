package dev.ohmyoops.ppm.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.state.assistant.WaitingSort
import dev.ohmyoops.ppm.state.assistant.seenAfter
import dev.ohmyoops.ppm.state.assistant.waitingSeenAt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive

/**
 * What the Waiting screen remembers on this device, as the web keeps it in `localStorage`: the order
 * of the list (`waiting-sort.ts`) and the requests already opened (`waiting-seen-cards.ts`). "Seen"
 * is never a state the card has; nothing here is sent anywhere.
 */
class WaitingDevicePrefs(private val store: KeyValueStore, now: () -> Long = System::currentTimeMillis) {
    private val clock = now

    /** "Classic Waiting": the entrances behave as they did before the Waiting screen was redone. */
    var classic by mutableStateOf(store.get(CLASSIC_KEY) == "1")
        private set

    /** When Waiting was last opened here; a waiting card newer than it puts the dot on. A first run starts at now. */
    var seenAt by mutableStateOf(store.get(SEEN_AT_KEY)?.toLongOrNull() ?: now().also { store.put(SEEN_AT_KEY, it.toString()) })
        private set

    fun chooseClassic(next: Boolean) {
        classic = next
        store.put(CLASSIC_KEY, if (next) "1" else "0")
    }

    fun markWaitingSeen(cards: List<AssistantCard>) {
        seenAt = waitingSeenAt(cards, clock(), seenAt)
        store.put(SEEN_AT_KEY, seenAt.toString())
    }

    var sort by mutableStateOf(WaitingSort.from(store.get(SORT_KEY)))
        private set

    var seen by mutableStateOf(readSeen(store.get(SEEN_KEY)))
        private set

    /** "Answered, waiting for the manager" and "Snoozed", closed until someone opens them. */
    var awaitingOpen by mutableStateOf(store.get(AWAITING_OPEN_KEY) == "1")
        private set

    var snoozedOpen by mutableStateOf(store.get(SNOOZED_OPEN_KEY) == "1")
        private set

    fun toggleAwaiting() {
        awaitingOpen = !awaitingOpen
        store.put(AWAITING_OPEN_KEY, if (awaitingOpen) "1" else "0")
    }

    fun toggleSnoozed() {
        snoozedOpen = !snoozedOpen
        store.put(SNOOZED_OPEN_KEY, if (snoozedOpen) "1" else "0")
    }

    fun chooseSort(next: WaitingSort) {
        sort = next
        store.put(SORT_KEY, next.key)
    }

    fun markSeen(id: String) {
        if (id in seen) return
        seen = seenAfter(seen, id)
        store.put(SEEN_KEY, JsonArray(seen.map(::JsonPrimitive)).toString())
    }

    private companion object {
        const val CLASSIC_KEY = "ppm-waiting-classic-v1"
        const val SEEN_AT_KEY = "ppm-waiting-seen-at-v1"
        const val SORT_KEY = "ppm-waiting-sort-v1"
        const val SEEN_KEY = "ppm-waiting-seen-v1"
        const val AWAITING_OPEN_KEY = "ppm-waiting-awaiting-open-v1"
        const val SNOOZED_OPEN_KEY = "ppm-waiting-snoozed-open-v1"

        fun readSeen(raw: String?): List<String> {
            val array = raw?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() } as? JsonArray
            return array.orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { id -> id.isString }?.content }
        }
    }
}
