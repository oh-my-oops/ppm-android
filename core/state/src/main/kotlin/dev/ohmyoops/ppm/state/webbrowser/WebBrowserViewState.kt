package dev.ohmyoops.ppm.state.webbrowser

import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserServerMessage
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserStates
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserTabInfo
import java.net.URI
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToLong

/** The viewer's socket (`ConnState` in `web-browser-client.ts`). */
enum class WebBrowserConn { IDLE, CONNECTING, OPEN, CLOSED, ERROR }

data class WebBrowserError(val code: String, val message: String)

/**
 * What one viewer knows (`WebBrowserViewState` in `use-web-browser-connection.ts`): the socket,
 * what the server last said, and what the page is asking for.
 */
data class WebBrowserViewState(
    val conn: WebBrowserConn = WebBrowserConn.IDLE,
    val connError: String? = null,
    /** A [WebBrowserStates] word, null before the first `status`. */
    val browser: String? = null,
    val browserMessage: String? = null,
    val ramMB: Long? = null,
    val idleStopAt: Long? = null,
    val tabs: List<WebBrowserTabInfo> = emptyList(),
    val activeTabId: String? = null,
    val isController: Boolean = true,
    val dialog: WebBrowserServerMessage.Dialog? = null,
    val chooser: WebBrowserServerMessage.FileChooser? = null,
    val downloads: List<WebBrowserServerMessage.Download> = emptyList(),
    val blocked: WebBrowserServerMessage.Blocked? = null,
    val ai: WebBrowserServerMessage.Ai? = null,
    val error: WebBrowserError? = null,
    val maxTabs: Int = 4,
    val audioAvailable: Boolean = false,
) {
    val activeTab: WebBrowserTabInfo? get() = tabs.firstOrNull { it.id == activeTabId }

    /** Input reaches the page only then (`running` in `web-browser-view.tsx`). */
    val running: Boolean get() = conn == WebBrowserConn.OPEN && browser == WebBrowserStates.RUNNING && isController

    /** Finished downloads, the toolbar's count. */
    val doneDownloads: Int get() = downloads.count { it.state == "done" }

    /** `onMessage`: the next state, with the text the page copied when it copied some. */
    fun reduce(m: WebBrowserServerMessage): Pair<WebBrowserViewState, String?> = when (m) {
        is WebBrowserServerMessage.Hello -> copy(tabs = m.tabs, activeTabId = m.activeTabId, maxTabs = m.limits.maxTabs, audioAvailable = m.limits.audio) to null
        is WebBrowserServerMessage.Tabs -> copy(tabs = m.list, activeTabId = m.activeTabId) to null
        is WebBrowserServerMessage.Status -> copy(
            browser = m.state,
            browserMessage = m.message,
            ramMB = m.ramMB,
            idleStopAt = m.idleStopAt,
            error = if (m.state == WebBrowserStates.RUNNING) null else error,
        ) to null
        is WebBrowserServerMessage.Controller -> copy(isController = m.isYou) to null
        is WebBrowserServerMessage.Dialog -> copy(dialog = m) to null
        is WebBrowserServerMessage.DialogClosed -> (if (dialog?.id == m.id) copy(dialog = null) else this) to null
        is WebBrowserServerMessage.FileChooser -> copy(chooser = m) to null
        is WebBrowserServerMessage.Download -> copy(downloads = (listOf(m) + downloads.filter { it.id != m.id }).take(20)) to null
        is WebBrowserServerMessage.Blocked -> copy(blocked = m) to null
        is WebBrowserServerMessage.Ai -> copy(ai = m) to null
        is WebBrowserServerMessage.Error -> copy(error = WebBrowserError(m.code, m.message)) to null
        is WebBrowserServerMessage.ClipboardCopy -> this to m.text
        is WebBrowserServerMessage.Unknown -> this to null
    }
}

/** What covers the picture (`WebBrowserStateScreen`), or null when the page shows. */
sealed interface WebBrowserScreen {
    data class Failed(val title: String, val body: String, val offerSettings: Boolean) : WebBrowserScreen
    data class Disconnected(val body: String?) : WebBrowserScreen
    data object Starting : WebBrowserScreen
    data class Stopped(val crashed: Boolean, val body: String) : WebBrowserScreen
    data object ElsewhereInUse : WebBrowserScreen
}

/** `ERROR_TITLES`. */
private val ERROR_TITLES = mapOf(
    "not-decided" to "The web browser is not turned on",
    "disabled" to "The web browser is turned off",
    "no-browser" to "No Chrome or Edge on the host",
    "proxy-bypassed" to "Stopped for safety",
    "public-access" to "Not available over a public link",
    "auth-required" to "Needs PPM sign-in to be enabled",
)

/** The order `WebBrowserStateScreen` checks in. */
fun webBrowserScreen(s: WebBrowserViewState): WebBrowserScreen? {
    val error = s.error
    if (error != null && s.browser != WebBrowserStates.RUNNING) {
        return WebBrowserScreen.Failed(
            title = ERROR_TITLES[error.code] ?: "The browser could not start",
            body = error.message,
            offerSettings = error.code in setOf("not-decided", "disabled", "public-access"),
        )
    }
    if (s.conn == WebBrowserConn.ERROR || s.conn == WebBrowserConn.CLOSED) return WebBrowserScreen.Disconnected(s.connError)
    if (s.conn == WebBrowserConn.CONNECTING || s.browser == WebBrowserStates.STARTING || s.browser == null) return WebBrowserScreen.Starting
    if (s.browser == WebBrowserStates.STOPPED || s.browser == WebBrowserStates.CRASHED) {
        return WebBrowserScreen.Stopped(
            crashed = s.browser == WebBrowserStates.CRASHED,
            body = s.browserMessage ?: "It stops by itself after a while unused, to give its memory back.",
        )
    }
    if (!s.isController) return WebBrowserScreen.ElsewhereInUse
    return null
}

/** `blockedReasonText`: why the browser refused something, in words. */
fun blockedReasonText(reason: String): String = when (reason) {
    "public-name-inward" -> "a public site pointed its name at this machine or your network (DNS rebinding); type the IP or a local name instead"
    "private-address" -> "this machine or your network is switched off in Settings → Web Browser"
    "own-port" -> "that is PPM itself"
    "metadata" -> "cloud metadata addresses are always blocked"
    "dns-failed" -> "the name could not be found"
    "scheme" -> "only http and https addresses open here"
    "tab-limit" -> "the most tabs are open; close one first"
    "public-access" -> "not available over a public link"
    else -> reason
}

/** `tabLabel`: a tab's title, else "New tab", else its host. */
fun webBrowserTabLabel(t: WebBrowserTabInfo): String {
    if (t.title.isNotEmpty() && t.title != "about:blank") return t.title
    if (t.url == "about:blank" || t.url.isEmpty()) return "New tab"
    return runCatching { URI(t.url).let { u -> u.host?.let { h -> if (u.port >= 0) "$h:${u.port}" else h } } }.getOrNull() ?: t.url
}

/** `statusLine`: "RAM 1.0 GB · 2 tabs · stops after 10 min unused". */
fun webBrowserStatusLine(ramMB: Long?, tabCount: Int, idleStopAt: Long?, now: Long = System.currentTimeMillis()): String {
    val parts = mutableListOf<String>()
    if (ramMB != null) parts += if (ramMB >= 1024) "RAM ${String.format(Locale.US, "%.1f", ramMB / 1024.0)} GB" else "RAM $ramMB MB"
    parts += "$tabCount ${if (tabCount == 1) "tab" else "tabs"}"
    if (idleStopAt != null && idleStopAt != 0L) {
        val min = max(1L, ((idleStopAt - now) / 60_000.0).roundToLong())
        parts += "stops after $min min unused"
    }
    return parts.joinToString(" · ")
}

/** `formatBytes` of the downloads panel. */
fun webBrowserBytes(n: Long): String = when {
    n < 1024 -> "$n B"
    n < 1024 * 1024 -> "${String.format(Locale.US, "%.0f", n / 1024.0)} KB"
    else -> "${String.format(Locale.US, "%.1f", n / 1024.0 / 1024.0)} MB"
}

/** A download's second line in the panel. */
fun webBrowserDownloadLine(d: WebBrowserServerMessage.Download): String = when (d.state) {
    "done" -> webBrowserBytes(d.sizeBytes ?: d.receivedBytes)
    "canceled" -> "Canceled"
    else -> "${webBrowserBytes(d.receivedBytes)}…"
}

/** The address field's text for a tab: empty for a blank page. */
fun webBrowserAddressText(t: WebBrowserTabInfo?): String = t?.url?.takeIf { it != "about:blank" }.orEmpty()

/** `WebBrowserAiBanner`'s line, or null when no AI acts and nobody took it back. */
fun webBrowserAiLine(ai: WebBrowserServerMessage.Ai?): String? {
    if (ai == null || (!ai.active && !ai.heldByUser)) return null
    return if (ai.heldByUser) "You took the browser back from the AI." else "AI is using the browser${ai.sessionTitle?.takeIf { it.isNotEmpty() }?.let { " ($it)" }.orEmpty()}."
}
