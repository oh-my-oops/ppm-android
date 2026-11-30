package dev.ohmyoops.ppm.state.remotedesktop

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * What the phone's soft keyboard typed, turned into messages for the host (web
 * `remote-desktop-soft-keyboard.ts`). The hidden field is a *mirror*: whatever its value becomes,
 * the host is sent the difference (Backspaces for what went, text for what came) on every change,
 * composing or not. Waiting for a composition to end held each Gboard word back until the space
 * bar, and a Telex or autocorrect rewrite inside it never reached the host as such; diffing sends
 * each letter as it appears and turns a rewrite ("vieet" → "viêt") into the few Backspaces and
 * characters that make the host match.
 *
 * The value always starts with [KEYBOARD_PADDING], so a Backspace in a field that looks empty
 * still deletes something the diff can see. The buffer is only rewritten while no composition is
 * open (doing it inside one resets the IME), and only when the padding runs low or it grows long.
 *
 * Printable characters go as text, never as key codes — except while a sticky Ctrl/Alt/Win from
 * the key bar is down ([comboHeld]): then a single letter or digit becomes its key code, so
 * Ctrl+C is Ctrl+C rather than Ctrl plus the character "c". A line break (Android only: the IME's
 * newline lands in the field) goes as an Enter key.
 */

/** Zero-width spaces before the caret: something for Backspace to delete, and a word boundary
 *  so the keyboard never composes or autocorrects across it. */
val KEYBOARD_PADDING: String = "​".repeat(8)

/** Refill the padding once fewer than this many are left. */
private const val REFILL_BELOW = 4

/** Start over once the buffer is this long, so the keyboard's view of the text stays short. */
private const val RESET_ABOVE = 200

/** The host key code for a character a chord can use, or null for anything else. */
fun codeForChar(ch: String): String? = when {
    ch.length == 1 && ch[0] in 'a'..'z' -> "Key${ch.uppercase()}"
    ch.length == 1 && ch[0] in 'A'..'Z' -> "Key$ch"
    ch.length == 1 && ch[0] in '0'..'9' -> "Digit$ch"
    ch == " " -> "Space"
    else -> null
}

data class TextDiff(val backspaces: Int, val text: String)

/** How to get from [prev] to [next] by typing at the end: Backspaces (one per code point, as a
 *  host deletes an emoji in one press) then text. The split never cuts a surrogate pair. */
fun textDiff(prev: String, next: String): TextDiff {
    var p = 0
    val limit = minOf(prev.length, next.length)
    while (p < limit && prev[p] == next[p]) p++
    // The strings share a high surrogate but not the low half after it: the whole pair changed.
    if (p > 0 && prev[p - 1].isHighSurrogate()) p--
    val gone = prev.substring(p)
    return TextDiff(gone.codePointCount(0, gone.length), next.substring(p))
}

private fun leadingPadding(value: String): Int {
    var n = 0
    while (n < value.length && value[n] == '​') n++
    return n
}

class SoftKeyboardForwarder(
    private val send: (JsonElement) -> Unit,
    private val comboHeld: () -> Boolean = { false },
) {
    /** What the host has been told the field holds. */
    private var value: String = KEYBOARD_PADDING

    /** Start over: the value the field should be given now. Sends nothing. */
    fun reset(): String {
        value = KEYBOARD_PADDING
        return value
    }

    private fun tap(code: String) {
        for (m in keyTapMessages(code)) send(m)
    }

    private fun sendText(text: String) {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        for ((i, line) in lines.withIndex()) {
            for (chunk in chunkByCodePoints(line)) send(buildJsonObject { put("type", "text"); put("text", chunk) })
            if (i < lines.lastIndex) tap("Enter")
        }
    }

    /**
     * The field's value is now [next]. Sends the difference at once; returns a value to write back
     * into the field when the buffer should start over, which is only ever done outside a
     * composition.
     */
    fun input(next: String, composing: Boolean): String? {
        val (backspaces, text) = textDiff(value, next)
        value = next
        repeat(backspaces) { tap("Backspace") }
        if (text.isNotEmpty()) {
            val single = text.codePointCount(0, text.length) == 1
            val code = if (backspaces == 0 && single && comboHeld()) codeForChar(text) else null
            if (code != null) tap(code) else sendText(text)
        }
        if (composing) return null
        if (leadingPadding(next) < REFILL_BELOW || next.length > RESET_ABOVE) return reset()
        return null
    }
}
