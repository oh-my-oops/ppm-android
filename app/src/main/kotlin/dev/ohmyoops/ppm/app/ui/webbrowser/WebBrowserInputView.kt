package dev.ohmyoops.ppm.app.ui.webbrowser

import android.content.Context
import android.graphics.Rect
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import dev.ohmyoops.ppm.protocol.webbrowser.WEB_BROWSER_MAX_PASTE
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserClientMessage
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserIme
import dev.ohmyoops.ppm.state.webbrowser.webBrowserKeyAction
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserKeyAction

/**
 * The page's keyboard (the hidden `<textarea>` of `use-web-browser-input.ts`): a view the soft
 * keyboard and an IME type into, which holds nothing — every commit goes to the page as text, every
 * composing update as `compose`, and only keys with no character (Enter, Backspace, arrows,
 * shortcuts) as keys. A hardware keyboard's keys arrive here too while it has the focus.
 */
internal class WebBrowserInputView(context: Context) : View(context) {
    /** Where messages go; set by the composable that shows the page. */
    var send: (WebBrowserClientMessage) -> Unit = {}

    /** Ctrl/Cmd+C or X reached the page: fetch what it copied a moment later. */
    var onCopy: () -> Unit = {}

    /** Ctrl/Cmd+V: the text on this device's clipboard, null when there is none. */
    var clipboardText: () -> String? = { null }

    /** False while input must not reach the page (another device controls it, or it is not running). */
    var acceptsInput = false

    private val ime = WebBrowserIme { if (acceptsInput) send(it) }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        contentDescription = "Type into the page"
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // Like the web's field: no capitals, no autocorrect, a line break is Enter.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        outAttrs.initialSelStart = 0
        outAttrs.initialSelEnd = 0
        return Connection()
    }

    /** Shows the soft keyboard for the page (the phone toolbar's Keyboard). */
    fun showKeyboard() {
        requestFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(this, 0)
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus) ime.blur()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = key(event, true) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean = key(event, false) || super.onKeyUp(keyCode, event)

    private fun key(event: KeyEvent, down: Boolean): Boolean {
        val action = webBrowserKeyAction(
            keyCode = event.keyCode,
            down = down,
            char = event.unicodeChar,
            baseChar = event.getUnicodeChar(event.metaState and KeyEvent.META_SHIFT_MASK),
            ctrl = event.isCtrlPressed,
            alt = event.isAltPressed,
            meta = event.isMetaPressed,
            shift = event.isShiftPressed,
            repeat = event.repeatCount > 0,
        ) ?: return false
        if (!acceptsInput) return true
        when (action) {
            is WebBrowserKeyAction.Send -> {
                send(action.message)
                if (action.copies) postDelayed({ onCopy() }, COPY_DELAY_MS)
            }
            is WebBrowserKeyAction.Type -> ime.commit(action.text)
            WebBrowserKeyAction.Paste -> clipboardText()?.takeIf { it.isNotEmpty() }?.let { text ->
                send(WebBrowserClientMessage.ClipboardPaste(text.take(WEB_BROWSER_MAX_PASTE)))
            }
        }
        return true
    }

    /** The editor the keyboard talks to: always empty, so nothing accumulates in it. */
    private inner class Connection : BaseInputConnection(this@WebBrowserInputView, false) {
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            ime.commit(text?.toString().orEmpty())
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            ime.setComposing(text?.toString().orEmpty())
            return true
        }

        override fun finishComposingText(): Boolean {
            ime.finish()
            return true
        }

        override fun setComposingRegion(start: Int, end: Int): Boolean = true

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            ime.delete(beforeLength, afterLength)
            return true
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence = ""

        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence = ""

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_DOWN) key(event, true) else if (event.action == KeyEvent.ACTION_UP) key(event, false)
            return true
        }
    }

    private companion object {
        const val COPY_DELAY_MS = 120L
    }
}
