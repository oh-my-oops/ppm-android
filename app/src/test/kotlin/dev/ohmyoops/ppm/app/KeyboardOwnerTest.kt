package dev.ohmyoops.ppm.app

import android.app.Application
import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A remote desktop viewer with the focus owns the keyboard (`keyboard-owner.ts`): a key typed
 * while controlling a machine belongs to that machine, so Ctrl+N there does not also open a file
 * in PPM, a digit does not run a shortcut, and two Shifts do not open the palette.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeyboardOwnerTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val viewer = Any()

    @After
    fun releaseAll() {
        KeyboardOwner.set(viewer, false)
    }

    private fun shortcuts() = KeyboardShortcuts(AppModel(ApplicationProvider.getApplicationContext<Application>()))

    private fun down(code: Int, meta: Int = 0, at: Long = 0) = KeyEvent(at, at, KeyEvent.ACTION_DOWN, code, 0, meta)

    private fun up(code: Int, meta: Int = 0, at: Long = 0) = KeyEvent(at, at, KeyEvent.ACTION_UP, code, 0, meta)

    private fun tapShift(shortcuts: KeyboardShortcuts, at: Long) {
        shortcuts.dispatch(down(KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.META_SHIFT_ON, at))
        shortcuts.dispatch(up(KeyEvent.KEYCODE_SHIFT_LEFT, 0, at + 50))
    }

    @Test
    fun `a shortcut runs with no viewer holding the keyboard`() {
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        assertTrue(KeyboardShortcuts(model).dispatch(down(KeyEvent.KEYCODE_F1)))
        assertEquals("", model.paletteQuery)
    }

    @Test
    fun `with a viewer holding the keyboard every key goes on to it`() {
        val model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        val shortcuts = KeyboardShortcuts(model)
        KeyboardOwner.set(viewer, true)
        assertFalse(shortcuts.dispatch(down(KeyEvent.KEYCODE_F1)))
        assertFalse(shortcuts.dispatch(down(KeyEvent.KEYCODE_N, KeyEvent.META_CTRL_ON)))
        assertFalse(shortcuts.dispatch(up(KeyEvent.KEYCODE_N, KeyEvent.META_CTRL_ON)))
        tapShift(shortcuts, 1_000)
        tapShift(shortcuts, 1_200)
        assertNull(model.paletteQuery)
    }

    @Test
    fun `a key whose press ran a shortcut keeps its release from the viewer`() {
        val shortcuts = shortcuts()
        assertTrue(shortcuts.dispatch(down(KeyEvent.KEYCODE_F1)))
        KeyboardOwner.set(viewer, true)
        assertTrue(shortcuts.dispatch(up(KeyEvent.KEYCODE_F1)))
    }

    @Test
    fun `the viewer holds the keyboard while the focus is anywhere inside it, and lets go when it leaves`() {
        var shown by mutableStateOf(true)
        val inside = FocusRequester()
        val outside = FocusRequester()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                Box {
                    if (shown) {
                        Box(Modifier.size(200.dp).ownsKeyboard().focusable().testTag("viewer")) {
                            // The phone's keyboard field and the toolbar sit inside the viewer too.
                            BasicTextField(TextFieldState(), Modifier.size(40.dp).focusRequester(inside).testTag("keys"))
                        }
                    }
                    Box(Modifier.size(20.dp).focusRequester(outside).focusable())
                }
            }
        }
        assertFalse(KeyboardOwner.active)
        composeRule.runOnIdle { inside.requestFocus() }
        composeRule.runOnIdle { assertTrue(KeyboardOwner.active) }
        composeRule.runOnIdle { outside.requestFocus() }
        composeRule.runOnIdle { assertFalse(KeyboardOwner.active) }
        composeRule.onNodeWithTag("keys").performClick()
        composeRule.runOnIdle { assertTrue(KeyboardOwner.active) }
        // Closed with the focus still inside: it never keeps the keyboard from PPM afterwards.
        shown = false
        composeRule.runOnIdle { assertFalse(KeyboardOwner.active) }
    }
}
