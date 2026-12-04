package dev.ohmyoops.ppm.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged

/**
 * Something that owns the keyboard while the focus is inside it (`keyboard-owner.ts`): the remote
 * desktop viewer. A key typed while controlling a machine belongs to that machine, so
 * [KeyboardShortcuts] stands aside and Ctrl+N there does not also open a file in PPM.
 * Touched from the main thread only.
 */
object KeyboardOwner {
    private val owners = mutableSetOf<Any>()

    /** A viewer holds the focus. */
    val active: Boolean get() = owners.isNotEmpty()

    fun set(owner: Any, focused: Boolean) {
        if (focused) owners += owner else owners -= owner
    }
}

/**
 * Marks this element and everything inside it (the picture, its toolbar, the phone's keyboard
 * field) as owning the keyboard while one of them has the focus. Put it before the element's own
 * focus target.
 */
@Composable
fun Modifier.ownsKeyboard(): Modifier {
    val owner = remember { Any() }
    DisposableEffect(owner) { onDispose { KeyboardOwner.set(owner, false) } }
    return onFocusChanged { KeyboardOwner.set(owner, it.hasFocus) }
}
