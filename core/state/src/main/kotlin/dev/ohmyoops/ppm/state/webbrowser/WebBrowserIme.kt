package dev.ohmyoops.ppm.state.webbrowser

import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserClientMessage

/**
 * What the keyboard's editor calls become in the page (`use-web-browser-input.ts`: `beforeinput`,
 * `compositionupdate`, `compositionend`). The editor holds nothing: each commit goes to the page
 * and is gone, as the web clears its hidden text field after each message.
 *
 * While the keyboard composes (Gboard's underlined word, Laban Key's Telex), each update goes as
 * `compose` and the page shows it underlined; the commit goes as `text`.
 */
class WebBrowserIme(private val send: (WebBrowserClientMessage) -> Unit) {
    private var composing: String? = null

    val isComposing: Boolean get() = composing != null

    /** `compositionupdate`. */
    fun setComposing(text: String) {
        composing = text
        send(WebBrowserClientMessage.Compose(text, text.length, text.length))
    }

    /** `insertText`, or `compositionend` with the final text. A line break is Enter. */
    fun commit(text: String) {
        val was = composing
        composing = null
        when {
            text == "\n" -> {
                if (!was.isNullOrEmpty()) send(WebBrowserClientMessage.Text(was))
                webBrowserKeyTap("Enter").forEach(send)
            }
            text.isNotEmpty() -> send(WebBrowserClientMessage.Text(text))
            // A composition cancelled to nothing clears what the page shows underlined.
            was != null -> send(WebBrowserClientMessage.Compose("", 0, 0))
        }
    }

    /** The keyboard ended the word as it stands (`compositionend` with its data). */
    fun finish() {
        val was = composing ?: return
        composing = null
        if (was.isNotEmpty()) send(WebBrowserClientMessage.Text(was)) else send(WebBrowserClientMessage.Compose("", 0, 0))
    }

    /** `deleteContentBackward` / `deleteContentForward`, once per character. */
    fun delete(before: Int, after: Int) {
        if (composing != null) {
            // Deleting inside a word being composed: the keyboard follows with the shorter word.
            return
        }
        repeat(before.coerceIn(0, MAX_DELETES)) { webBrowserKeyTap("Backspace").forEach(send) }
        repeat(after.coerceIn(0, MAX_DELETES)) { webBrowserKeyTap("Delete").forEach(send) }
    }

    /** The field lost the focus: every held key and button is let go (`releaseAll`). */
    fun blur() {
        finish()
        send(WebBrowserClientMessage.RELEASE_ALL)
    }

    private companion object {
        const val MAX_DELETES = 64
    }
}
