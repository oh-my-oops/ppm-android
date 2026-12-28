package dev.ohmyoops.ppm.state.remotedesktop

import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.int
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/*
 * The Console Host service as the app sees it (`src/shared/console-host.ts`,
 * `console-host-settings-section.tsx`, `console-host-path-choice.ts`): what `GET /api/console-host/status`
 * answers, the lines Settings → Remote Desktop shows from it, and which way a Remote Desktop opening goes.
 *
 * The app never speaks the service's own protocol. Both of its ways in need a WebAuthn passkey bound
 * to a web origin (the service's Tailscale page, or PPM's HTTPS address for the relay), which a native
 * app cannot produce for an origin it is not associated with. So where the web would frame the
 * service's page or run its relay viewer, the app hands the person to a browser, or says why it cannot.
 * Pure, so tested on the JVM.
 */

/** `ConsoleHostOpenPath`, in the server's order. */
val CONSOLE_HOST_OPEN_PATHS: List<String> = listOf("direct", "direct-window", "relay", "legacy", "blocked")

/** `CONSOLE_HOST_DIRECT_PROBE_MS`: how long the service's page has to answer before the app gives up on it. */
const val CONSOLE_HOST_DIRECT_PROBE_MS: Long = 3_000L

data class ConsoleHostSession(val path: String, val since: Double)
data class ConsoleHostTunnel(val hostname: String, val rights: String)
data class ConsoleHostLockout(val direct: Boolean, val relay: Boolean, val tunnel: Boolean) {
    val any: Boolean get() = direct || relay || tunnel
}
data class ConsoleHostLastOpening(val path: String, val at: String, val reason: String?)

data class ConsoleHostPathStats(
    val counts: Map<String, Int> = CONSOLE_HOST_OPEN_PATHS.associateWith { 0 },
    val fallbacks: Int = 0,
    val last: ConsoleHostLastOpening? = null,
) {
    fun count(path: String): Int = counts[path] ?: 0
}

/** `ConsoleHostOverview`: the service's `hello` + `status` and how recent openings went. */
const val ADMIN_UNLOCK_PASSKEY = "passkey"
const val ADMIN_UNLOCK_TAILSCALE = "tailscale-device"

/** How admin screens open: what an administrator allows, what the person chose, and what is in force. */
data class AdminUnlockState(val ceiling: String, val preference: String, val effective: String) {
    companion object {
        private val MODES = setOf(ADMIN_UNLOCK_PASSKEY, ADMIN_UNLOCK_TAILSCALE)

        fun from(json: JsonElement?): AdminUnlockState? {
            fun mode(key: String) = json?.get(key).string?.takeIf { it in MODES }
            return AdminUnlockState(mode("ceiling") ?: return null, mode("preference") ?: return null, mode("effective") ?: return null)
        }
    }
}

/** The warning shown before the owner's own Tailscale devices are let in without a passkey. */
const val ADMIN_UNLOCK_RISK_TEXT =
    "Any device on your own Tailscale account could then open the sign-in, lock and administrator screens of this machine without a passkey. " +
        "A stolen unlocked phone or a taken-over Tailscale login would be enough. Keep Tailscale device approval and key expiry on."

/** What an administrator runs on the machine to allow the owner's own Tailscale devices. */
const val ADMIN_UNLOCK_ELEVATED_COMMAND = "update.ps1 -AdminUnlock tailscale-device"

data class ConsoleHostOverview(
    val supported: Boolean,
    /** `absent` | `off` | `on` | `error`; anything else reads as `error`. */
    val service: String,
    val coreVersion: String? = null,
    val uiVersion: String? = null,
    val protocolVersion: Int? = null,
    val relayEnabled: Boolean? = null,
    /** "user" means a relayed session holds this account's own rights only. */
    val relayRights: String? = null,
    val directOrigin: String? = null,
    val directListening: Boolean? = null,
    val mode: String? = null,
    val expiresAt: Double? = null,
    val session: ConsoleHostSession? = null,
    val tunnel: ConsoleHostTunnel? = null,
    val lockout: ConsoleHostLockout? = null,
    val error: String? = null,
    val paths: ConsoleHostPathStats = ConsoleHostPathStats(),
    /** Null from a service older than the setting: passkey only, and the setting is not offered. */
    val adminUnlock: AdminUnlockState? = null,
) {
    companion object {
        private val STATES = setOf("absent", "off", "on", "error")

        /** The route's `data`; null when it is not an object at all. */
        fun from(json: JsonElement?): ConsoleHostOverview? {
            if (json?.obj == null) return null
            val paths = json["paths"]
            val counts = CONSOLE_HOST_OPEN_PATHS.associateWith { (paths["counts"][it].int ?: 0).coerceAtLeast(0) }
            val last = paths["last"].let { l ->
                val path = l["path"].string?.takeIf { it in CONSOLE_HOST_OPEN_PATHS }
                val at = l["at"].string
                if (path != null && at != null) ConsoleHostLastOpening(path, at, l["reason"].string) else null
            }
            return ConsoleHostOverview(
                supported = json["supported"].bool == true,
                adminUnlock = AdminUnlockState.from(json["adminUnlock"]),
                service = json["service"].string?.takeIf { it in STATES } ?: "error",
                coreVersion = json["coreVersion"].string?.takeIf { it.isNotEmpty() },
                uiVersion = json["uiVersion"].string?.takeIf { it.isNotEmpty() },
                protocolVersion = json["protocolVersion"].int,
                relayEnabled = json["relayEnabled"].bool,
                relayRights = json["relayRights"].string,
                directOrigin = json["directOrigin"].string?.takeIf { it.isNotEmpty() },
                directListening = json["directListening"].bool,
                mode = json["mode"].string?.takeIf { it == "test" || it == "real" },
                expiresAt = json["expiresAt"].double?.takeIf { it.isFinite() },
                session = json["session"].let { s ->
                    val path = s["path"].string ?: return@let null
                    val since = s["since"].double ?: return@let null
                    ConsoleHostSession(path, since)
                },
                tunnel = json["tunnel"].let { t ->
                    val host = t["hostname"].string?.takeIf { it.isNotEmpty() } ?: return@let null
                    ConsoleHostTunnel(host, if (t["rights"].string == "full") "full" else "user")
                },
                lockout = json["lockout"].takeIf { it?.obj != null }?.let {
                    ConsoleHostLockout(it["direct"].bool == true, it["relay"].bool == true, it["tunnel"].bool == true)
                },
                error = json["error"].string?.takeIf { it.isNotEmpty() },
                paths = ConsoleHostPathStats(counts, (paths["fallbacks"].int ?: 0).coerceAtLeast(0), last),
            )
        }
    }
}

// ── Settings → Remote Desktop ─────────────────────────────────────────

const val CONSOLE_HOST_TITLE = "Sign-in and lock screen service"
const val CONSOLE_HOST_DESCRIPTION =
    "A Windows service that lets Remote Desktop show and use the sign-in screen, the lock screen and " +
        "administrator prompts. Remote Desktop picks the way in by itself: Tailscale when this device has it, " +
        "otherwise through PPM. Through PPM it works with your own account's rights: the sign-in and lock " +
        "screens, administrator prompts and Ctrl+Alt+Del need Tailscale or the service's own address."

/** `PATH_LABEL`. */
fun consoleHostPathLabel(path: String): String = when (path) {
    "direct" -> "Tailscale (in PPM)"
    "direct-window" -> "Tailscale (own window)"
    "relay" -> "Through PPM"
    "legacy" -> "Old Remote Desktop"
    else -> "Could not open"
}

/** `serviceLabel`: the state line, and whether it gets the check mark. */
fun consoleHostServiceLabel(s: ConsoleHostOverview): Pair<String, Boolean> {
    if (!s.supported) return "Not available on this platform yet" to false
    return when (s.service) {
        "on" -> "Running" to true
        "off" -> "Installed, switched off" to false
        // A switched-off service stops, so its pipe is gone and it reads the same as not installed.
        "absent" -> "Not installed or switched off" to false
        else -> "Not answering" to false
    }
}

/** `when(t)`: a Unix-ms number or an ISO stamp as `toLocaleString` shows it; text it cannot read as is. */
fun consoleHostWhen(t: Any, zone: ZoneId = ZoneId.systemDefault()): String {
    val at: Instant? = when (t) {
        is Number -> t.toDouble().takeIf { it.isFinite() }?.let { Instant.ofEpochMilli(it.toLong()) }
        is String -> runCatching { Instant.parse(t) }.getOrNull()
        else -> null
    }
    return at?.let { DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(zone).format(it) } ?: t.toString()
}

/** The facts list under the state line, in the web's order: label → value. Only rows the service reported. */
fun consoleHostFacts(s: ConsoleHostOverview, zone: ZoneId = ZoneId.systemDefault()): List<Pair<String, String>> {
    val rows = mutableListOf<Pair<String, String>>()
    s.relayEnabled?.let { rows += "Through PPM" to if (it) "Allowed" else "Switched off at install" }
    s.mode?.let { mode ->
        rows += "Mode" to if (mode == "test") {
            "Test" + (s.expiresAt?.let { ", stops working ${consoleHostWhen(it, zone)}" } ?: "")
        } else {
            "Permanent"
        }
    }
    s.directOrigin?.let { rows += "Tailscale page" to it + if (s.directListening == false) " (not listening)" else "" }
    s.session?.let {
        rows += "Session now" to "${if (it.path == "direct") "Tailscale" else "Through PPM"}, since ${consoleHostWhen(it.since, zone)}"
    }
    s.tunnel?.let {
        rows += "Own address" to "https://${it.hostname} · ${if (it.rights == "full") "full rights" else "your account's rights"}"
    }
    s.lockout?.takeIf { it.any }?.let { l ->
        val doors = listOfNotNull("Tailscale".takeIf { l.direct }, "through PPM".takeIf { l.relay }, "own address".takeIf { l.tunnel })
        rows += "Locked out" to "${doors.joinToString(" and ")} after too many failed attempts"
    }
    s.paths.last?.let { rows += "Last opened" to "${consoleHostWhen(it.at, zone)} · ${consoleHostPathLabel(it.path)}" }
    val c = s.paths
    val tailscale = c.count("direct") + c.count("direct-window")
    val blocked = c.count("blocked")
    rows += "Openings" to "Tailscale $tailscale · through PPM ${c.count("relay")} · old path ${c.count("legacy")}" +
        if (blocked > 0) " · could not open $blocked" else ""
    rows += "Old path needed" to "${c.fallbacks} time${if (c.fallbacks == 1) "" else "s"}"
    return rows
}

// ── Which way a Remote Desktop opening goes ──────────────────────────

/**
 * `choosePath`'s inputs, as the app has them. [secureServer] and [stableHost] describe the address the
 * app reaches PPM at, which is the address a browser would open PPM's relay viewer on.
 */
data class AppPathInput(
    val supported: Boolean,
    val service: String,
    /** null: not probed (the service gave no address); true: its page answered in time. */
    val directReady: Boolean?,
    val secureServer: Boolean,
    val stableHost: Boolean,
    val relayEnabled: Boolean?,
    /** Every open starts on PPM's own viewer; true once "Unlock admin screens" was pressed. */
    val adminDoor: Boolean = false,
    /** PPM's own viewer cannot work on this machine, so the service's paths take over. */
    val ordinaryUnavailable: Boolean = false,
    val relayCapped: Boolean = false,
)

/**
 * `PathChoice`. Reasons are the web's, plus two the app alone has: `tailscale-browser` (the service's page
 * answered, and opens in the browser because the app cannot use its passkeys) and `relay-needs-browser`
 * (the relay would work in a browser on this PPM address, but not inside the app).
 */
data class AppPathChoice(val path: String, val reason: String, val fallback: Boolean, val countedAs: String? = null)

fun chooseAppPath(i: AppPathInput): AppPathChoice {
    if (!i.supported) return AppPathChoice("legacy", "no-service-here", false)
    when (i.service) {
        "absent" -> return AppPathChoice("legacy", "not-installed", true)
        "off" -> return AppPathChoice("legacy", "switched-off", true)
        "on" -> Unit
        // An unreadable status is most likely a stopped or broken service; the old path keeps the
        // person in, and the counter shows it happened.
        else -> return AppPathChoice("legacy", "status-unknown", true)
    }
    if (!i.adminDoor && !i.ordinaryUnavailable) return AppPathChoice("legacy", "ordinary", false)
    val service = servicePath(i)
    return if (i.adminDoor) service else service.copy(countedAs = "ordinary-unavailable")
}

/** The ways the service itself offers, once it is on. */
private fun servicePath(i: AppPathInput): AppPathChoice {
    if (i.directReady == true) return AppPathChoice("direct-window", "tailscale-browser", false)
    if (i.adminDoor && i.relayCapped) return AppPathChoice("blocked", "tailscale-only", false)
    if (i.relayEnabled == false) return AppPathChoice("blocked", "relay-off", false)
    if (!i.secureServer) return AppPathChoice("blocked", "insecure-page", false)
    if (!i.stableHost) return AppPathChoice("blocked", "temporary-address", false)
    return AppPathChoice("blocked", "relay-needs-browser", false)
}

/**
 * `isStablePasskeyHost`: a quick tunnel's name changes every start, so a passkey made on it is lost the
 * next time; an IP address cannot be a WebAuthn RP ID.
 */
fun isStablePasskeyHost(hostname: String): Boolean {
    val h = hostname.lowercase()
    if (h.isEmpty() || h == "localhost") return false
    if (h.endsWith(".trycloudflare.com")) return false
    if (Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(h) || h.contains(':')) return false
    return h.contains('.')
}

/**
 * The service's page to try, as `useConsoleHostPath` picks it: only from a running service that did not say
 * its port is down, and only an `https://` address (the page is never fetched in the clear).
 */
fun consoleHostProbeOrigin(s: ConsoleHostOverview): String? {
    if (s.service != "on" || s.directListening == false) return null
    val origin = s.directOrigin ?: return null
    return origin.takeIf { it.startsWith("https://", ignoreCase = true) }?.trimEnd('/')
}

/** `BLOCKED_TEXT`, with the app's own lines where the web's speak of "this browser". */
fun consoleHostBlockedText(reason: String): String = when (reason) {
    "relay-off" ->
        "This device cannot reach the service over Tailscale, and the service was installed to accept Tailscale only. " +
            "Open Remote Desktop from a device on your tailnet."
    "insecure-page" ->
        "This app reaches PPM over plain HTTP, so a browser offers no passkeys for that address. " +
            "Open PPM through its HTTPS address, or use a device on your tailnet."
    "temporary-address" ->
        "This PPM address changes every time PPM starts, so a passkey cannot be kept for it. " +
            "Set up a fixed address in Settings → Remote Access, or use a device on your tailnet."
    "relay-needs-browser" ->
        "This device cannot reach the service over Tailscale, and this app cannot use a passkey for PPM's address. " +
            "Open PPM in your browser to use Remote Desktop through PPM, or use a device on your tailnet."
    "tailscale-only" ->
        "Admin screens open only from a device on your Tailscale: the sign-in and lock screens, administrator prompts " +
            "and Ctrl+Alt+Del. Through PPM this machine acts with your own account's rights only."
    else -> "Remote Desktop cannot open from here."
}

/** The `direct-window` panel's line: the web's reason (no passkeys where it runs), said of the app. */
const val CONSOLE_HOST_BROWSER_TEXT =
    "This app cannot use passkeys for the service's page, so Remote Desktop opens in your browser."

/** The strip's label (`ConsoleHostContainer`): the app never runs a session itself, so never "Over Tailscale". */
fun consoleHostStripLabel(choice: AppPathChoice?): String = if (choice == null) "Connecting…" else "Remote Desktop"
