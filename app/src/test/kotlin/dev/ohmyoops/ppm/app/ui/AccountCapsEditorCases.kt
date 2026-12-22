package dev.ohmyoops.ppm.app.ui

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AccountCaps
import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.protocol.UsageCaps
import dev.ohmyoops.ppm.state.CapsView
import dev.ohmyoops.ppm.state.capsView
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import java.io.File

/**
 * The usage caps form (ppm/236), the same cases on a phone (a bottom sheet) and a tablet (a centred dialog): what it opens
 * with, what a save sends (only the windows that changed, nothing at all when none did), and what it does with a refusal.
 * The two subclasses set the layout; the photographs go to `~/.cache/p236/shots`.
 */
abstract class AccountCapsEditorCases(private val asSheet: Boolean, private val layoutName: String) {
    protected val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val weekly90 = UsageCaps(mapOf(CapWindow.Weekly to 90))
    private val windows = listOf(CapWindow.Session, CapWindow.Weekly, CapWindow.DailyWeek, CapWindow.Daily5h)

    private fun view(caps: UsageCaps? = weekly90, name: String? = null, group: String? = null): CapsView =
        capsView(name, caps, AccountCaps().state, windows, group = group)

    private val saved = mutableListOf<Map<CapWindow, Int?>>()
    private var cancelled = 0

    private fun open(
        view: CapsView = view(),
        accountName: String = "Lan",
        onSave: suspend (Map<CapWindow, Int?>) -> Unit = { saved += it },
    ) = composeRule.setContent {
        PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = asSheet) {
            AccountCapsEditor(accountName, view, asSheet, onSave = onSave, onCancel = { cancelled++ })
        }
    }

    private fun tag(t: String): SemanticsNodeInteraction = composeRule.onNodeWithTag(t, useUnmergedTree = true)

    private fun type(window: String, text: String) {
        tag("cap-input-$window").performScrollTo().performTextReplacement(text)
        composeRule.waitForIdle()
    }

    private fun press(t: String) {
        tag(t).performClick()
        composeRule.waitForIdle()
    }

    /** A control inside the form's scrolling part: brought into view first, as a thumb would. */
    private fun pick(t: String) {
        tag(t).performScrollTo().performClick()
        composeRule.waitForIdle()
    }

    private fun shoot(name: String) {
        val dir = File(System.getProperty("user.home"), ".cache/p236/shots").apply { mkdirs() }
        // A dialog is a window of its own: the page's root does not hold it.
        val target = if (asSheet) composeRule.onRoot() else tag("cap-editor")
        File(dir, "$layoutName-$name.png").outputStream().use { target.captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `it opens on the caps in force, one field per window, with presets`() {
        open()
        tag("cap-input-session").assertTextContains("100")
        tag("cap-input-weekly").assertTextContains("90")
        tag("cap-input-daily5h").assertTextContains("")
        shoot("form")
        tag("cap-preset-weekly-95").performScrollTo().assertIsDisplayed()
        tag("cap-preset-daily5h-off").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Weekly cap").assertIsDisplayed()
    }

    @Test
    fun `a save sends only the window that changed`() {
        open()
        type("session", "80")
        press("cap-save")
        assertEquals(listOf<Map<CapWindow, Int?>>(mapOf(CapWindow.Session to 80)), saved)
    }

    @Test
    fun `a preset fills its field and counts as a change`() {
        open()
        pick("cap-preset-dailyWeek-20")
        press("cap-save")
        assertEquals(listOf<Map<CapWindow, Int?>>(mapOf(CapWindow.DailyWeek to 20)), saved)
    }

    @Test
    fun `saving with nothing changed closes the form and sends nothing`() {
        open()
        press("cap-save")
        assertTrue(saved.isEmpty())
        assertEquals(1, cancelled)
    }

    @Test
    fun `an entry that is the same number written another way is no change`() {
        open()
        type("weekly", " 090 ")
        press("cap-save")
        assertTrue(saved.isEmpty())
        assertEquals(1, cancelled)
    }

    @Test
    fun `a wrong entry is named and Save is off until it is fixed`() {
        open()
        type("session", "5.0")
        tag("cap-error-session").assertIsDisplayed()
        tag("cap-error-session").assertTextContains("Enter a whole number from 1 to 100")
        shoot("invalid")
        press("cap-save")
        assertTrue("Save does nothing while an entry is wrong", saved.isEmpty() && cancelled == 0)
        type("session", "50")
        tag("cap-error-session").assertDoesNotExist()
        press("cap-save")
        assertEquals(listOf<Map<CapWindow, Int?>>(mapOf(CapWindow.Session to 50)), saved)
    }

    @Test
    fun `5-hour per day may be emptied and sends null`() {
        open(view(UsageCaps(mapOf(CapWindow.Daily5h to 150))))
        pick("cap-preset-daily5h-off")
        press("cap-save")
        assertEquals(listOf<Map<CapWindow, Int?>>(mapOf(CapWindow.Daily5h to null)), saved)
    }

    @Test
    fun `the server's refusal stays on screen with what was typed, and Save works again`() {
        var tries = 0
        open(onSave = { tries++; error("usageCaps.session must be a whole number from 1 to 100") })
        type("session", "80")
        press("cap-save")
        tag("cap-save-error").assertIsDisplayed()
        tag("cap-save-error").assertTextContains("usageCaps.session must be a whole number from 1 to 100")
        tag("cap-input-session").assertTextContains("80")
        assertEquals(0, cancelled)
        shoot("server-refusal")
        press("cap-save")
        assertEquals(2, tries)
    }

    @Test
    fun `a dead connection is an error on screen, not a form stuck on Saving`() {
        open(onSave = { throw java.io.IOException("Cannot reach the server") })
        type("session", "80")
        press("cap-save")
        tag("cap-save-error").assertTextContains("Cannot reach the server")
        composeRule.onNodeWithText("Save").assertIsDisplayed()
    }

    @Test
    fun `while it saves the button says so and nothing can be pressed or typed`() {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        open(onSave = { calls++; gate.await(); saved += it })
        type("session", "80")
        press("cap-save")
        composeRule.onNodeWithText("Saving…").assertIsDisplayed()
        shoot("saving")
        press("cap-save")
        press("cap-cancel")
        type("session", "10")
        assertEquals("a second press sends nothing", 1, calls)
        assertEquals("Cancel is locked while it saves", 0, cancelled)
        gate.complete(Unit)
        composeRule.waitForIdle()
        assertEquals(listOf<Map<CapWindow, Int?>>(mapOf(CapWindow.Session to 80)), saved)
    }

    @Test
    fun `an Antigravity group is titled with its account and sends that group's windows only`() {
        open(view(name = "Gemini", group = "gemini"), accountName = "Ann")
        composeRule.onNodeWithText("Ann · Gemini").assertIsDisplayed()
        type("weekly", "70")
        press("cap-save")
        assertEquals(listOf<Map<CapWindow, Int?>>(mapOf(CapWindow.Weekly to 70)), saved)
    }

    @Test
    fun `Codex's weekly-only plan has no 5-hour field`() {
        open(view(windows = listOf(CapWindow.Weekly, CapWindow.DailyWeek, CapWindow.Daily5h)))
        tag("cap-input-session").assertDoesNotExist()
        tag("cap-input-weekly").assertIsDisplayed()
    }

    private fun view(windows: List<CapWindow>): CapsView = capsView(null, weekly90, null, windows)

    @Test
    fun `an account with no caps opens on 100 everywhere and a first cap can be set`() {
        open(view(caps = null))
        tag("cap-input-weekly").assertTextContains("100")
        type("weekly", "95")
        press("cap-save")
        assertEquals(listOf<Map<CapWindow, Int?>>(mapOf(CapWindow.Weekly to 95)), saved)
    }
}
