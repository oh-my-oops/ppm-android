package dev.ohmyoops.ppm.protocol.webbrowser

import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.int
import dev.ohmyoops.ppm.protocol.long
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * Messages on `/ws/web-browser` between a viewer and PPM's browser host
 * (`src/shared/web-browser-protocol.ts`). Control messages are JSON text; pictures and sound come
 * as binary messages ([WebBrowserFrames]). Pointer positions travel as fractions of the picture
 * (`xFrac`, `yFrac`), so the server alone turns them into page pixels at its current viewport.
 */

enum class PointerButton(val wire: String) { LEFT("left"), RIGHT("right"), MIDDLE("middle"), NONE("none") }

data class KeyModifiers(val alt: Boolean = false, val ctrl: Boolean = false, val meta: Boolean = false, val shift: Boolean = false) {
    internal fun json(): JsonObject = buildJsonObject {
        put("alt", alt)
        put("ctrl", ctrl)
        put("meta", meta)
        put("shift", shift)
    }
}

enum class TouchPhase(val wire: String) { START("start"), MOVE("move"), END("end"), CANCEL("cancel") }

data class TouchPoint(val id: Int, val xFrac: Double, val yFrac: Double)

/** What a viewer sends (`WebBrowserClientMessage`). [encode] is the JSON text that goes out. */
sealed interface WebBrowserClientMessage {
    val type: String
    fun json(): JsonObject
    fun encode(): String = json().toString()

    /** Typing, pointer, wheel and touch: what the round-trip chip times (`web-browser-client.ts`). */
    val isInput: Boolean get() = this is Pointer || this is Key || this is Wheel || this is Text || this is Touch

    data class Auth(val nonce: String) : WebBrowserClientMessage {
        override val type = "auth"
        override fun json() = obj(type) { put("nonce", nonce) }
    }

    data class Viewport(val cssWidth: Int, val cssHeight: Int, val dpr: Double, val mobile: Boolean) : WebBrowserClientMessage {
        override val type = "viewport"
        override fun json() = obj(type) {
            put("cssWidth", cssWidth)
            put("cssHeight", cssHeight)
            put("dpr", dpr)
            put("mobile", mobile)
        }
    }

    data class Visibility(val visible: Boolean) : WebBrowserClientMessage {
        override val type = "visibility"
        override fun json() = obj(type) { put("visible", visible) }
    }

    data class Navigate(val url: String) : WebBrowserClientMessage {
        override val type = "navigate"
        override fun json() = obj(type) { put("url", url) }
    }

    /** A message with no fields: back, forward, reload, stop, releaseAll, clipboard.copyRequest, takeover, ai.release, ai.return. */
    data class Bare(override val type: String) : WebBrowserClientMessage {
        override fun json() = obj(type) {}
    }

    data class TabOpen(val url: String? = null) : WebBrowserClientMessage {
        override val type = "tab.open"
        override fun json() = obj(type) { url?.let { put("url", it) } }
    }

    data class TabClose(val tabId: String) : WebBrowserClientMessage {
        override val type = "tab.close"
        override fun json() = obj(type) { put("tabId", tabId) }
    }

    data class TabActivate(val tabId: String) : WebBrowserClientMessage {
        override val type = "tab.activate"
        override fun json() = obj(type) { put("tabId", tabId) }
    }

    /** [down] null is a move with no button change. */
    data class Pointer(val xFrac: Double, val yFrac: Double, val button: PointerButton, val down: Boolean?, val clickCount: Int? = null) : WebBrowserClientMessage {
        override val type = "pointer"
        override fun json() = obj(type) {
            put("xFrac", xFrac)
            put("yFrac", yFrac)
            put("button", button.wire)
            put("down", down?.let(::JsonPrimitive) ?: JsonNull)
            clickCount?.let { put("clickCount", it) }
        }
    }

    data class Wheel(val xFrac: Double, val yFrac: Double, val dx: Double, val dy: Double) : WebBrowserClientMessage {
        override val type = "wheel"
        override fun json() = obj(type) {
            put("xFrac", xFrac)
            put("yFrac", yFrac)
            put("dx", dx)
            put("dy", dy)
        }
    }

    data class Key(
        val down: Boolean,
        val key: String,
        val code: String,
        val location: Int = 0,
        val modifiers: KeyModifiers = KeyModifiers(),
        val repeat: Boolean = false,
    ) : WebBrowserClientMessage {
        override val type = "key"
        override fun json() = obj(type) {
            put("down", down)
            put("key", key.take(WEB_BROWSER_MAX_KEY))
            put("code", code.take(WEB_BROWSER_MAX_KEY))
            put("location", location)
            put("modifiers", modifiers.json())
            put("repeat", repeat)
        }
    }

    data class Text(val text: String) : WebBrowserClientMessage {
        override val type = "text"
        override fun json() = obj(type) { put("text", text) }
    }

    data class Compose(val text: String, val selStart: Int, val selEnd: Int) : WebBrowserClientMessage {
        override val type = "compose"
        override fun json() = obj(type) {
            put("text", text)
            put("selStart", selStart)
            put("selEnd", selEnd)
        }
    }

    data class Touch(val phase: TouchPhase, val points: List<TouchPoint>) : WebBrowserClientMessage {
        override val type = "touch"
        override fun json() = obj(type) {
            put("phase", phase.wire)
            put(
                "points",
                buildJsonArray {
                    for (p in points.take(WEB_BROWSER_MAX_TOUCH_POINTS)) {
                        add(
                            buildJsonObject {
                                put("id", p.id)
                                put("xFrac", p.xFrac)
                                put("yFrac", p.yFrac)
                            },
                        )
                    }
                },
            )
        }
    }

    data class FrameAck(val seq: Long) : WebBrowserClientMessage {
        override val type = "frame.ack"
        override fun json() = obj(type) { put("seq", seq) }
    }

    data class ClipboardPaste(val text: String) : WebBrowserClientMessage {
        override val type = "clipboard.paste"
        override fun json() = obj(type) { put("text", text) }
    }

    data class DialogAnswer(val id: String, val accept: Boolean, val text: String? = null) : WebBrowserClientMessage {
        override val type = "dialog.answer"
        override fun json() = obj(type) {
            put("id", id)
            put("accept", accept)
            text?.let { put("text", it) }
        }
    }

    data class FileChoose(val chooserId: String, val uploadIds: List<String>) : WebBrowserClientMessage {
        override val type = "file.choose"
        override fun json() = obj(type) {
            put("chooserId", chooserId)
            put("uploadIds", buildJsonArray { uploadIds.forEach { add(JsonPrimitive(it)) } })
        }
    }

    data class FileCancel(val chooserId: String) : WebBrowserClientMessage {
        override val type = "file.cancel"
        override fun json() = obj(type) { put("chooserId", chooserId) }
    }

    companion object {
        val BACK = Bare("back")
        val FORWARD = Bare("forward")
        val RELOAD = Bare("reload")
        val STOP = Bare("stop")
        val RELEASE_ALL = Bare("releaseAll")
        val COPY_REQUEST = Bare("clipboard.copyRequest")
        val TAKEOVER = Bare("takeover")
        val AI_RELEASE = Bare("ai.release")
        val AI_RETURN = Bare("ai.return")
    }
}

private inline fun obj(type: String, fields: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit): JsonObject =
    buildJsonObject {
        put("type", type)
        fields()
    }

/** `WEB_BROWSER_MESSAGE_LIMITS.key`: the server drops a longer key or code. */
const val WEB_BROWSER_MAX_KEY = 64

/** `WEB_BROWSER_MESSAGE_LIMITS.touchPoints`. */
const val WEB_BROWSER_MAX_TOUCH_POINTS = 10

/** `WEB_BROWSER_MESSAGE_LIMITS.paste`: what one paste may carry. */
const val WEB_BROWSER_MAX_PASTE = 1024 * 1024

/** One of the browser's own tabs (`WebBrowserTabInfo`). [ai]: opened by an AI chat's browser tools. */
data class WebBrowserTabInfo(
    val id: String,
    val url: String,
    val title: String,
    val loading: Boolean,
    val canBack: Boolean,
    val canForward: Boolean,
    val ai: Boolean,
) {
    companion object {
        fun from(json: JsonElement?): WebBrowserTabInfo? {
            val id = json["id"].string ?: return null
            return WebBrowserTabInfo(
                id = id,
                url = json["url"].string.orEmpty(),
                title = json["title"].string.orEmpty(),
                loading = json["loading"].bool == true,
                canBack = json["canBack"].bool == true,
                canForward = json["canForward"].bool == true,
                ai = json["ai"].bool == true,
            )
        }
    }
}

/** `WebBrowserLimits`, sent in `hello`. */
data class WebBrowserLimits(val maxTabs: Int, val idleStopMinutes: Int, val fpsCap: Int, val audio: Boolean)

/** `WebBrowserState`: "starting", "running", "stopping", "stopped" or "crashed" (kept as the wire word). */
object WebBrowserStates {
    const val STARTING = "starting"
    const val RUNNING = "running"
    const val STOPPING = "stopping"
    const val STOPPED = "stopped"
    const val CRASHED = "crashed"
}

/** What the server sends (`WebBrowserServerMessage`). A type this app does not know is [Unknown]. */
sealed interface WebBrowserServerMessage {
    data class Hello(val tabs: List<WebBrowserTabInfo>, val activeTabId: String?, val limits: WebBrowserLimits) : WebBrowserServerMessage
    data class Tabs(val list: List<WebBrowserTabInfo>, val activeTabId: String?) : WebBrowserServerMessage
    data class Status(val state: String, val ramMB: Long?, val tabCount: Int, val idleStopAt: Long?, val message: String?) : WebBrowserServerMessage
    data class ClipboardCopy(val text: String) : WebBrowserServerMessage

    /** [kind]: alert, confirm, prompt or beforeunload. */
    data class Dialog(val id: String, val kind: String, val origin: String, val message: String, val defaultText: String) : WebBrowserServerMessage
    data class DialogClosed(val id: String) : WebBrowserServerMessage
    data class FileChooser(val chooserId: String, val multiple: Boolean, val accept: String) : WebBrowserServerMessage

    /** [state]: progress, done or canceled. */
    data class Download(val id: String, val name: String, val sizeBytes: Long?, val receivedBytes: Long, val state: String) : WebBrowserServerMessage
    data class Blocked(val url: String, val reason: String) : WebBrowserServerMessage
    data class Controller(val isYou: Boolean) : WebBrowserServerMessage
    data class Ai(val active: Boolean, val sessionTitle: String?, val heldByUser: Boolean) : WebBrowserServerMessage
    data class Error(val code: String, val message: String) : WebBrowserServerMessage
    data class Unknown(val type: String?) : WebBrowserServerMessage

    companion object {
        /** A text message as one of these, or null when it is not JSON at all. Never throws. */
        fun parse(text: String): WebBrowserServerMessage? {
            val json = WireJson.parseOrNull(text) as? JsonObject ?: return null
            return from(json)
        }

        fun from(json: JsonObject): WebBrowserServerMessage {
            fun tabs(key: String) = json[key].array.orEmpty().mapNotNull(WebBrowserTabInfo::from)
            val type = json["type"].string
            return when (type) {
                "hello" -> {
                    val limits = json["limits"]
                    Hello(
                        tabs("tabs"),
                        json["activeTabId"].string,
                        WebBrowserLimits(
                            maxTabs = limits["maxTabs"].int ?: 4,
                            idleStopMinutes = limits["idleStopMinutes"].int ?: 10,
                            fpsCap = limits["fpsCap"].int ?: 12,
                            audio = limits["audio"].bool == true,
                        ),
                    )
                }
                "tabs" -> Tabs(tabs("list"), json["activeTabId"].string)
                "status" -> Status(
                    state = json["state"].string ?: return Unknown(type),
                    ramMB = json["ramMB"].double?.toLong(),
                    tabCount = json["tabCount"].int ?: 0,
                    idleStopAt = json["idleStopAt"].double?.toLong(),
                    message = json["message"].string,
                )
                "clipboard.copy" -> ClipboardCopy(json["text"].string ?: return Unknown(type))
                "dialog" -> Dialog(
                    id = json["id"].string ?: return Unknown(type),
                    kind = json["kind"].string ?: "alert",
                    origin = json["origin"].string.orEmpty(),
                    message = json["message"].string.orEmpty(),
                    defaultText = json["defaultText"].string.orEmpty(),
                )
                "dialog.closed" -> DialogClosed(json["id"].string ?: return Unknown(type))
                "fileChooser" -> FileChooser(
                    chooserId = json["chooserId"].string ?: return Unknown(type),
                    multiple = json["multiple"].bool == true,
                    accept = json["accept"].string.orEmpty(),
                )
                "download" -> Download(
                    id = json["id"].string ?: return Unknown(type),
                    name = json["name"].string.orEmpty(),
                    sizeBytes = json["sizeBytes"].long,
                    receivedBytes = json["receivedBytes"].long ?: 0,
                    state = json["state"].string ?: "progress",
                )
                "blocked" -> Blocked(json["url"].string.orEmpty(), json["reason"].string.orEmpty())
                "controller" -> Controller(json["isYou"].bool == true)
                "ai" -> Ai(json["active"].bool == true, json["sessionTitle"].string, json["heldByUser"].bool == true)
                "error" -> Error(json["code"].string.orEmpty(), json["message"].string.orEmpty())
                else -> Unknown(type)
            }
        }
    }
}
