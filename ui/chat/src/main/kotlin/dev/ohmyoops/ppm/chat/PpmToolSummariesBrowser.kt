package dev.ohmyoops.ppm.chat

import dev.ohmyoops.ppm.protocol.webbrowser.isBrowserTool
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs

/*
 * The header line of the `browser_*` tools an AI chat drives PPM's web browser with
 * (`ppm-tool-summaries-browser.ts`), read from the call's arguments and answer.
 */

/** `[ref=e12]` in a snapshot: one thing the AI can act on. */
private val REF = Regex("""\[ref=e\d+]""")
private val PAGE = Regex("""^Page: (.*?) — """)
private val BLANKS = Regex("""\s+""")

private fun text(v: JsonElement?): String? =
    (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

private fun line(text: String, max: Int): String {
    val flat = text.replace(BLANKS, " ").trim()
    return if (flat.length > max) flat.take(max - 1) + "…" else flat
}

/** A number as JavaScript prints it: `300`, not `300.0`. */
private fun jsNum(d: Double): String = if (d == Math.floor(d) && abs(d) < 1e15) d.toLong().toString() else d.toString()

internal fun browserToolSummary(ctx: PpmToolContext): PpmToolSummary? {
    if (!isBrowserTool(ctx.tool)) return null
    fun label(present: String, past: String) = if (ctx.ok) past else present
    return when (ctx.tool) {
        "browser_open" -> PpmToolSummary(label("Open in browser", "Opened in browser"), text(ctx.args["url"])?.let { line(it, 60) })
        "browser_snapshot" -> {
            val refs = if (ctx.ok) REF.findAll(ctx.text).count() else 0
            val page = if (ctx.ok) PAGE.find(ctx.text)?.groupValues?.get(1) else null
            PpmToolSummary(label("Read the page", "Read the page"), page?.let { line(it, 60) }, if (ctx.ok) "$refs elements" else null)
        }
        "browser_screenshot" -> PpmToolSummary(label("Take a picture of the page", "Took a picture of the page"))
        "browser_click" -> PpmToolSummary(label("Click", "Clicked"), text(ctx.args["ref"]))
        "browser_type" -> {
            val typed = text(ctx.args["text"])
            val submit = (ctx.args["submit"] as? JsonPrimitive)?.takeIf { !it.isString }?.content == "true"
            PpmToolSummary(label("Type", "Typed"), typed?.let { "“${line(it, 40)}”${if (submit) " ↵" else ""}" })
        }
        "browser_press" -> PpmToolSummary(label("Press", "Pressed"), text(ctx.args["key"]))
        "browser_scroll" -> {
            val dy = (ctx.args["dy"] as? JsonPrimitive)?.takeIf { !it.isString && it !is JsonNull }?.doubleOrNull?.takeIf { it.isFinite() }
            PpmToolSummary(label("Scroll", "Scrolled"), dy?.let { "${if (it > 0) "down" else "up"} ${jsNum(abs(it))} px" })
        }
        "browser_back" -> PpmToolSummary(label("Go back", "Went back"))
        "browser_wait" -> PpmToolSummary(label("Wait", "Waited"), text(ctx.args["text"])?.let { "for “${line(it, 40)}”" })
        else -> null
    }
}
