package dev.ohmyoops.ppm.state.webbrowser

import dev.ohmyoops.ppm.protocol.webbrowser.KeyModifiers
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserClientMessage

/*
 * Keys of this device → messages for the page (`web-browser-keyboard.ts`). A character goes to the
 * page as text — committed by the keyboard (or the IME, composing Vietnamese) — and only keys with
 * no character of their own travel as keys: Enter, Backspace, arrows, Tab, Escape, function keys,
 * and anything held with Ctrl/Cmd/Alt as a shortcut. Ctrl/Cmd+V is never forwarded: it pastes this
 * device's clipboard instead.
 *
 * Key codes are Android's (`android.view.KeyEvent.KEYCODE_*`), written out so this stays plain JVM.
 */

/** What one key press does. */
sealed interface WebBrowserKeyAction {
    data class Send(val message: WebBrowserClientMessage.Key, val copies: Boolean = false) : WebBrowserKeyAction
    data class Type(val text: String) : WebBrowserKeyAction
    data object Paste : WebBrowserKeyAction
}

/** A key's DOM `key` and `code`, and its `location` (1 left, 2 right, 3 numpad). */
private data class Dom(val key: String, val code: String, val location: Int = 0)

private val NAMED: Map<Int, Dom> = buildMap {
    put(19, Dom("ArrowUp", "ArrowUp")); put(20, Dom("ArrowDown", "ArrowDown"))
    put(21, Dom("ArrowLeft", "ArrowLeft")); put(22, Dom("ArrowRight", "ArrowRight"))
    put(66, Dom("Enter", "Enter")); put(160, Dom("Enter", "NumpadEnter", 3))
    put(67, Dom("Backspace", "Backspace")); put(112, Dom("Delete", "Delete"))
    put(61, Dom("Tab", "Tab")); put(111, Dom("Escape", "Escape"))
    put(122, Dom("Home", "Home")); put(123, Dom("End", "End"))
    put(92, Dom("PageUp", "PageUp")); put(93, Dom("PageDown", "PageDown"))
    put(124, Dom("Insert", "Insert"))
    put(59, Dom("Shift", "ShiftLeft", 1)); put(60, Dom("Shift", "ShiftRight", 2))
    put(113, Dom("Control", "ControlLeft", 1)); put(114, Dom("Control", "ControlRight", 2))
    put(57, Dom("Alt", "AltLeft", 1)); put(58, Dom("Alt", "AltRight", 2))
    put(117, Dom("Meta", "MetaLeft", 1)); put(118, Dom("Meta", "MetaRight", 2))
    put(115, Dom("CapsLock", "CapsLock"))
    for (i in 0 until 12) put(131 + i, Dom("F${i + 1}", "F${i + 1}"))
}

/** `code` of a key that has a character: letters, digits, space and punctuation. */
private fun charCode(keyCode: Int): String? = when (keyCode) {
    in 29..54 -> "Key" + ('A' + (keyCode - 29))
    in 7..16 -> "Digit" + (keyCode - 7)
    62 -> "Space"
    69 -> "Minus"; 70 -> "Equal"; 71 -> "BracketLeft"; 72 -> "BracketRight"; 73 -> "Backslash"
    74 -> "Semicolon"; 75 -> "Quote"; 76 -> "Slash"; 55 -> "Comma"; 56 -> "Period"; 68 -> "Backquote"
    else -> null
}

private const val KEYCODE_V = 50
private const val KEYCODE_C = 31
private const val KEYCODE_X = 52

/**
 * What a hardware or soft key does in the page (`keyMessage`), or null when it does nothing
 * there. [char] is the character the key types with its modifiers (Android's `unicodeChar`, 0 for
 * none), [baseChar] the one it types with Shift alone, which a shortcut names.
 */
fun webBrowserKeyAction(
    keyCode: Int,
    down: Boolean,
    char: Int,
    baseChar: Int,
    ctrl: Boolean,
    alt: Boolean,
    meta: Boolean,
    shift: Boolean,
    repeat: Boolean,
): WebBrowserKeyAction? {
    val mods = KeyModifiers(alt = alt, ctrl = ctrl, meta = meta, shift = shift)
    if ((ctrl || meta) && !alt && keyCode == KEYCODE_V) return if (down) WebBrowserKeyAction.Paste else null
    NAMED[keyCode]?.let { dom ->
        return WebBrowserKeyAction.Send(WebBrowserClientMessage.Key(down, dom.key, dom.code, dom.location, mods, repeat))
    }
    val shortcut = ctrl || meta || alt
    if (!shortcut) {
        // A character: typed as text when the key goes down, as the text field's `beforeinput` sends it.
        return if (down && char > 0 && !Character.isISOControl(char)) WebBrowserKeyAction.Type(String(Character.toChars(char))) else null
    }
    val code = charCode(keyCode) ?: return null
    val key = when {
        baseChar > 0 -> String(Character.toChars(baseChar))
        code.startsWith("Key") -> code.removePrefix("Key").let { if (shift) it else it.lowercase() }
        code.startsWith("Digit") -> code.removePrefix("Digit")
        code == "Space" -> " "
        else -> return null
    }
    val copies = down && (ctrl || meta) && !alt && (keyCode == KEYCODE_C || keyCode == KEYCODE_X)
    return WebBrowserKeyAction.Send(WebBrowserClientMessage.Key(down, key, code, 0, mods, repeat), copies)
}

/** A key pressed and released, as `beforeinput` sends Enter or Backspace (`tap`). */
fun webBrowserKeyTap(key: String): List<WebBrowserClientMessage.Key> = listOf(
    WebBrowserClientMessage.Key(true, key, key),
    WebBrowserClientMessage.Key(false, key, key),
)
