package dev.ohmyoops.ppm.protocol.webbrowser

import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/**
 * Settings of PPM's own web browser (`src/shared/web-browser-settings.ts`), the `web_browser`
 * config row, always read through [parse], which clamps every number. [enabled] null means "not
 * decided yet": only an explicit true lets the browser start.
 */
data class WebBrowserSettings(
    val enabled: Boolean? = null,
    val maxTabs: Int = 4,
    val idleStopMinutes: Int = 10,
    val autoFps: Boolean = true,
    val fpsCap: Int = 12,
    val jpegQuality: Int = 55,
    val allowLocalhost: Boolean = true,
    val allowLan: Boolean = true,
    val allowPublicTunnel: Boolean = true,
    val audio: Boolean = true,
    val aiControl: Boolean = true,
    val browserPath: String? = null,
) {
    /** The body of `PUT /api/web-browser/settings`. */
    fun json(): JsonObject = buildJsonObject {
        enabled?.let { put("enabled", it) }
        put("maxTabs", maxTabs)
        put("idleStopMinutes", idleStopMinutes)
        put("autoFps", autoFps)
        put("fpsCap", fpsCap)
        put("jpegQuality", jpegQuality)
        put("allowLocalhost", allowLocalhost)
        put("allowLan", allowLan)
        put("allowPublicTunnel", allowPublicTunnel)
        put("audio", audio)
        put("aiControl", aiControl)
        put("browserPath", browserPath?.let { kotlinx.serialization.json.JsonPrimitive(it) } ?: JsonNull)
    }

    /** The picture setting's choice (`preset` in the Settings pane): auto, saver, balanced, smooth or custom. */
    val qualityPreset: String
        get() = if (autoFps) "auto" else WEB_BROWSER_QUALITY_PRESETS.entries.firstOrNull { (_, p) -> p.fpsCap == fpsCap && p.jpegQuality == jpegQuality }?.key ?: "custom"

    /** These settings with one of [WEB_BROWSER_QUALITY_PRESETS] (or Auto) chosen. */
    fun withQualityPreset(id: String): WebBrowserSettings =
        if (id == "auto") copy(autoFps = true) else WEB_BROWSER_QUALITY_PRESETS[id]?.let { copy(autoFps = false, fpsCap = it.fpsCap, jpegQuality = it.jpegQuality) } ?: this

    companion object {
        val MAX_TABS = 1..8
        val IDLE_STOP_MINUTES = 2..120
        val FPS_CAP = 5..30
        val JPEG_QUALITY = 30..85

        private fun clamp(v: JsonElement?, range: IntRange, fallback: Int): Int {
            val d = v.double?.takeIf { it.isFinite() } ?: return fallback
            return d.roundToInt().coerceIn(range)
        }

        /** `parseWebBrowserSettings`: never throws; unknown keys are dropped, numbers clamped. */
        fun parse(raw: JsonElement?): WebBrowserSettings {
            val d = WebBrowserSettings()
            val path = raw["browserPath"].string?.takeIf { it.isNotBlank() && it.length <= 1024 }
            return WebBrowserSettings(
                enabled = raw["enabled"].bool,
                maxTabs = clamp(raw["maxTabs"], MAX_TABS, d.maxTabs),
                idleStopMinutes = clamp(raw["idleStopMinutes"], IDLE_STOP_MINUTES, d.idleStopMinutes),
                autoFps = raw["autoFps"].bool ?: d.autoFps,
                fpsCap = clamp(raw["fpsCap"], FPS_CAP, d.fpsCap),
                jpegQuality = clamp(raw["jpegQuality"], JPEG_QUALITY, d.jpegQuality),
                allowLocalhost = raw["allowLocalhost"].bool ?: d.allowLocalhost,
                allowLan = raw["allowLan"].bool ?: d.allowLan,
                allowPublicTunnel = raw["allowPublicTunnel"].bool ?: d.allowPublicTunnel,
                audio = raw["audio"].bool ?: d.audio,
                aiControl = raw["aiControl"].bool ?: d.aiControl,
                browserPath = path,
            )
        }
    }
}

data class WebBrowserQualityPreset(val fpsCap: Int, val jpegQuality: Int)

/** `WEB_BROWSER_QUALITY_PRESETS`, in the order Settings offers them after Auto. */
val WEB_BROWSER_QUALITY_PRESETS: Map<String, WebBrowserQualityPreset> = linkedMapOf(
    "saver" to WebBrowserQualityPreset(8, 45),
    "balanced" to WebBrowserQualityPreset(12, 55),
    "smooth" to WebBrowserQualityPreset(20, 65),
)

/** `AUTO_FPS_CAP`: the ceiling of the Auto picture mode. */
const val WEB_BROWSER_AUTO_FPS_CAP = 30

/** One Chrome or Edge PPM found on the host. */
data class WebBrowserBinary(val path: String, val name: String, val version: String)

/** `GET /api/web-browser/capabilities`. */
data class WebBrowserCapabilities(
    val available: Boolean,
    /** Null until the user decides (or on a server that has no browser at all). */
    val enabled: Boolean?,
    val browsers: List<WebBrowserBinary>,
    val installHint: String?,
    val publicRequest: Boolean,
    val state: String?,
    val settings: WebBrowserSettings,
) {
    /** `useWebBrowserAvailable`: the rail and the drawer offer "Browser" only then. */
    val offered: Boolean get() = available && enabled == true

    companion object {
        fun parse(json: JsonElement?): WebBrowserCapabilities = WebBrowserCapabilities(
            available = json["available"].bool == true,
            enabled = json["enabled"].bool,
            browsers = json["browsers"].array.orEmpty().mapNotNull { b ->
                val path = b["path"].string ?: return@mapNotNull null
                WebBrowserBinary(path, b["name"].string ?: path, b["version"].string.orEmpty())
            },
            installHint = json["installHint"].string,
            publicRequest = json["publicRequest"].bool == true,
            state = json["state"].string,
            settings = WebBrowserSettings.parse(json["settings"]),
        )
    }
}

/**
 * The tools an AI chat drives PPM's browser with (`src/shared/web-browser-tools.ts`), served on
 * `/api/tab-tools-mcp` (`ppm-tabs`).
 */
val BROWSER_TOOLS: List<String> = listOf(
    "browser_open", "browser_snapshot", "browser_screenshot", "browser_click", "browser_type",
    "browser_press", "browser_scroll", "browser_back", "browser_wait",
)

fun isBrowserTool(name: String): Boolean = name in BROWSER_TOOLS
