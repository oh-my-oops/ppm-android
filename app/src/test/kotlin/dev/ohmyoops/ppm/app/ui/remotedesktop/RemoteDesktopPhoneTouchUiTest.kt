package dev.ohmyoops.ppm.app.ui.remotedesktop

import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.state.remotedesktop.LONG_PRESS_MS
import dev.ohmyoops.ppm.state.remotedesktop.PointerMoveCoalescer
import dev.ohmyoops.ppm.state.remotedesktop.RdFraction
import dev.ohmyoops.ppm.state.remotedesktop.RdTimers
import dev.ohmyoops.ppm.state.remotedesktop.RemoteDesktopCapabilities
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Remote Desktop on a phone: key bar, Right click chip, pointer size, long press (web ppm/107, ppm/113). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-xxhdpi")
class RemoteDesktopPhoneTouchUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private fun keys(sent: List<JsonElement>): List<Pair<String?, Boolean?>> =
        sent.map { it.jsonObject["code"].string to it.jsonObject["down"].bool }

    /** The key bar scrolls sideways on a narrow phone: bring a key into view, then press it. */
    private fun tap(tag: String) {
        composeRule.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun keyBarSendsTheWebsKeys(mobile: Boolean) {
        val sent = mutableListOf<JsonElement>()
        var held: Set<String> = emptySet()
        var copies = 0
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                RemoteDesktopMobileKeyBarView(
                    onSendMessage = { sent += it },
                    onCopyCombo = { copies++ },
                    onHeldChange = { held = it },
                )
            }
        }
        // Buttons take the phone's 26 dp text-control height
        composeRule.onNodeWithTag("rd-key-Esc").assertHeightIsEqualTo(26.dp)

        // Fn swaps Esc/Tab/arrows for F1–F12
        tap("rd-key-Fn")
        composeRule.onNodeWithTag("rd-key-Fn").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        tap("rd-key-F5")
        assertEquals(listOf("F5" to true, "F5" to false), keys(sent))
        composeRule.onNodeWithTag("rd-key-F12").performScrollTo().assertIsDisplayed()
        tap("rd-key-Fn")
        composeRule.onNodeWithTag("rd-key-Esc").performScrollTo().assertIsDisplayed()
        sent.clear()

        tap("rd-combo-Alt+F4")
        assertEquals(listOf("AltLeft" to true, "F4" to true, "F4" to false, "AltLeft" to false), keys(sent))
        sent.clear()
        tap("rd-combo-PrtSc")
        assertEquals(listOf("PrintScreen" to true, "PrintScreen" to false), keys(sent))
        sent.clear()
        tap("rd-combo-Ctrl+Shift+Esc")
        assertEquals(
            listOf(
                "ControlLeft" to true, "ShiftLeft" to true, "Escape" to true,
                "Escape" to false, "ShiftLeft" to false, "ControlLeft" to false,
            ),
            keys(sent),
        )
        sent.clear()
        tap("rd-combo-Ctrl+C")
        assertEquals(1, copies)
        sent.clear()

        // Sticky Ctrl: held down on the host and reported, so typed letters become a chord
        tap("rd-key-Ctrl")
        assertEquals(listOf("ControlLeft" to true), keys(sent))
        assertEquals(setOf("ControlLeft"), held)
        tap("rd-key-Ctrl")
        assertEquals(listOf("ControlLeft" to true, "ControlLeft" to false), keys(sent))
        assertEquals(emptySet<String>(), held)
    }

    @Test
    fun `phone key bar has Fn with F1-F12, Alt+F4, PrtSc and Ctrl+Shift+Esc, and reports sticky modifiers`() =
        keyBarSendsTheWebsKeys(mobile = true)

    @Test
    fun `key bar sends the same keys under the tablet theme`() = keyBarSendsTheWebsKeys(mobile = false)

    @Test
    fun `key bar going away lets go of a held modifier and reports none held`() {
        val sent = mutableListOf<JsonElement>()
        var held: Set<String> = emptySet()
        var show by mutableStateOf(true)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                if (show) RemoteDesktopMobileKeyBarView(onSendMessage = { sent += it }, onHeldChange = { held = it })
            }
        }
        composeRule.onNodeWithTag("rd-key-Alt").performClick()
        assertEquals(setOf("AltLeft"), held)
        show = false
        composeRule.waitForIdle()
        assertEquals(listOf("AltLeft" to true, "AltLeft" to false), keys(sent))
        assertEquals(emptySet<String>(), held)
    }

    @Test
    fun `phone toolbar Right click chip arms and reads Next tap right-clicks`() {
        var armed by mutableStateOf(false)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                RemoteDesktopMobileToolbarView(
                    displayLabel = null,
                    onNextDisplay = {},
                    qualityLabel = "Auto",
                    onNextQuality = {},
                    mode = "mouse",
                    onToggleMode = {},
                    onOpenKeyboard = {},
                    onResetZoom = {},
                    settingsOpen = false,
                    onToggleSettings = {},
                    onClose = {},
                    rightClickArmed = armed,
                    onToggleRightClick = { armed = !armed },
                )
            }
        }
        composeRule.onNodeWithText("Right click").assertIsDisplayed()
        composeRule.onNodeWithTag("remote-desktop-right-click-button").assertHeightIsEqualTo(26.dp)
        composeRule.onNodeWithTag("remote-desktop-right-click-button").performClick()
        assertTrue(armed)
        composeRule.onNodeWithText("Next tap right-clicks").assertIsDisplayed()
        composeRule.onNodeWithTag("remote-desktop-right-click-button").performClick()
        assertFalse(armed)
        composeRule.onNodeWithTag("remote-desktop-mobile-toolbar").assertIsDisplayed()
    }

    private fun settingsPanel(mobile: Boolean, size: () -> String?, onSet: (String) -> Unit) {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                RemoteDesktopMobileSettingsPanel(
                    caps = RemoteDesktopCapabilities(platform = "linux", videoReady = true, inputReady = true),
                    statsVisible = false,
                    onToggleStats = {},
                    showCursor = true,
                    onSetShowCursor = {},
                    clipboardEnabled = true,
                    onSetClipboardEnabled = {},
                    audioOn = false,
                    onSetAudioOn = {},
                    privacyOn = false,
                    privacyError = null,
                    onSetPrivacyOn = {},
                    hostModeId = null,
                    hostOriginalModeId = null,
                    resolutionError = null,
                    onSetHostMode = {},
                    recording = false,
                    onToggleRecording = {},
                    onScreenshot = {},
                    cursorSize = size(),
                    onSetCursorSize = onSet,
                )
            }
        }
    }

    private val selected = { on: Boolean -> SemanticsMatcher.expectValue(SemanticsProperties.Selected, on) }

    @Test
    fun `phone More panel Pointer size row picks Small Medium Large and marks the choice`() {
        var size by mutableStateOf("small")
        settingsPanel(mobile = true, size = { size }) { size = it }
        composeRule.onNodeWithText("Pointer size (Mouse mode)").assertIsDisplayed()
        composeRule.onNodeWithTag("remote-desktop-mobile-cursor-size-small").assert(selected(true))
        composeRule.onNodeWithTag("remote-desktop-mobile-cursor-size-medium").assertHeightIsEqualTo(26.dp)
        composeRule.onNodeWithTag("remote-desktop-mobile-cursor-size-medium").performClick()
        assertEquals("medium", size)
        composeRule.onNodeWithTag("remote-desktop-mobile-cursor-size-medium").assert(selected(true))
        composeRule.onNodeWithTag("remote-desktop-mobile-cursor-size-small").assert(selected(false))
        composeRule.onNodeWithTag("remote-desktop-mobile-cursor-size-large").performClick()
        assertEquals("large", size)
    }

    @Test
    fun `settings panel without a pointer size (tablet has no virtual cursor) shows no Pointer size row`() {
        settingsPanel(mobile = false, size = { null }) {}
        composeRule.onNodeWithTag("remote-desktop-mobile-settings").assertIsDisplayed()
        composeRule.onNodeWithTag("remote-desktop-mobile-cursor-size").assertDoesNotExist()
    }

    @Test
    fun `phone viewer draws the virtual cursor at the saved pointer size and the size persists`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val model = AppModel(context)
        model.setRemoteDesktopCursorSizePref("large")
        assertEquals("large", AppModel(context).remoteDesktopCursorSize)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                Box(Modifier.size(width = 400.dp, height = 800.dp)) {
                    RemoteDesktopViewer(model = model)
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("remote-desktop-virtual-cursor").assertWidthIsEqualTo(32.dp)
        composeRule.onNodeWithTag("remote-desktop-right-click-button").assertIsDisplayed()
        model.setRemoteDesktopCursorSizePref("bogus")
        assertEquals("small", AppModel(context).remoteDesktopCursorSize)
    }

    // ── Long press through real MotionEvents (StageInputController → RdTouchEngine) ──

    private class ManualTimers : RdTimers {
        val pending = mutableListOf<() -> Unit>()
        override fun schedule(delayMs: Long, block: () -> Unit): () -> Unit {
            pending += block
            return { pending.remove(block) }
        }
        fun fireAll() {
            val now = pending.toList()
            pending.clear()
            now.forEach { it() }
        }
    }

    private fun finger(action: Int, x: Float, y: Float): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
        val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y })
        return MotionEvent.obtain(0L, 0L, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
    }

    private fun holdOneFinger(mobile: Boolean, mode: String): Triple<List<JsonElement>, List<Pair<RdFraction, Boolean>>, Int> {
        val sent = mutableListOf<JsonElement>()
        val timers = ManualTimers()
        var clock = 0L
        val controller = StageInputController(
            moveCoalescer = PointerMoveCoalescer(send = { sent += it }),
            timers = timers,
            clock = { clock },
        )
        val clicks = mutableListOf<Pair<RdFraction, Boolean>>()
        var buzzes = 0
        controller.onRightClick = { at, used -> clicks += at to used }
        controller.onLongPress = { buzzes++ }
        val size = IntSize(1600, 900)
        finger(MotionEvent.ACTION_DOWN, 400f, 225f).also {
            controller.onMotionEvent(
                it, size, mobile = mobile, inputMode = mode,
                virtualCursor = RdFraction(0.9, 0.1),
            )
            it.recycle()
        }
        clock = LONG_PRESS_MS
        timers.fireAll()
        finger(MotionEvent.ACTION_UP, 400f, 225f).also {
            controller.onMotionEvent(it, size, mobile = mobile, inputMode = mode, virtualCursor = RdFraction(0.9, 0.1))
            it.recycle()
        }
        return Triple(sent, clicks, buzzes)
    }

    @Test
    fun `phone mouse mode long press right-clicks once at the cursor`() {
        val (sent, clicks, buzzes) = holdOneFinger(mobile = true, mode = "mouse")
        assertEquals(listOf("right" to true, "right" to false), sent.map { it.jsonObject["button"].string to it.jsonObject["down"].bool })
        assertEquals(0.9, sent[0].jsonObject["xFrac"].double!!, 1e-9)
        assertEquals(listOf(RdFraction(0.9, 0.1) to false), clicks)
        assertEquals(1, buzzes)
    }

    @Test
    fun `tablet touch long press right-clicks where the finger is`() {
        val (sent, _, buzzes) = holdOneFinger(mobile = false, mode = "mouse")
        assertEquals(listOf("right" to true, "right" to false), sent.map { it.jsonObject["button"].string to it.jsonObject["down"].bool })
        // 1920x1080 in a 1600x900 stage fills it: (400, 225) is a quarter of the way in
        assertEquals(0.25, sent[0].jsonObject["xFrac"].double!!, 1e-9)
        assertEquals(0.25, sent[0].jsonObject["yFrac"].double!!, 1e-9)
        assertEquals(1, buzzes)
    }
}
