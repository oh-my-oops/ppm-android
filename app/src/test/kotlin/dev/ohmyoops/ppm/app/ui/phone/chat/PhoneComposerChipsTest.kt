package dev.ohmyoops.ppm.app.ui.phone.chat

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The model and permission-mode chips sit in the composer's own bar, beside Send, as on the web. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w390dp-h844dp")
class PhoneComposerChipsTest {

    private val composeRule = createComposeRule()

    @get:Rule
    val rules: org.junit.rules.RuleChain = dev.ohmyoops.ppm.app.withComposeActivity(composeRule)

    @Test
    fun theBarHoldsPlusMicModelAndASmallSend_andThePermissionModeMovedIntoThePlusSheet() {
        var modelSheet = 0
        var attachSheet = 0
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneChatScreen(
                    composerState = TextFieldState("hi"),
                    modelLabel = "Sonnet 5.5",
                    effortLabel = "High",
                    permissionModeId = "bypassPermissions",
                    onOpenAttachSheet = { attachSheet++ },
                    onToggleVoiceRecording = {},
                    onSendMessage = {},
                    onStopTurn = {},
                    onScrollToWaitingCard = null,
                    onOpenModelEffortSheet = { modelSheet++ },
                )
            }
        }

        val model = composeRule.onNodeWithText("Sonnet 5.5").assertIsDisplayed().getBoundsInRoot()
        val send = composeRule.onNodeWithContentDescription("Send message").assertIsDisplayed().getBoundsInRoot()
        assertTrue("model chip shares Send's row", model.top < send.bottom && model.bottom > send.top)
        assertTrue("model chip before Send", model.right <= send.left)

        // As Claude's app: no permission chip in the bar; the + says when Bypass is on.
        assertTrue(composeRule.onAllNodes(hasContentDescription("Permission mode", substring = true)).fetchSemanticsNodes().isEmpty())
        composeRule.onNode(hasContentDescription("Attach") and hasStateDescription("Bypass permissions on")).assertIsDisplayed()

        // Send is drawn as small as + and the mic (36 dp), with the same 48 dp touch target.
        val circle = composeRule.onNodeWithTag("phone-send-circle", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(36f, (circle.right - circle.left).value, 0.5f)
        assertEquals(48f, (send.right - send.left).value, 0.5f)

        composeRule.onNodeWithText("Sonnet 5.5").performClick()
        composeRule.onNodeWithContentDescription("Attach").performClick()
        assertEquals(1, modelSheet)
        assertEquals(1, attachSheet)
    }

    @Test
    fun thePlusSheetIsAddToChat_withCameraPhotosFiles_andThePermissionModeRow() {
        var modeOpened = 0
        var dismissed = 0
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneAttachSheet(
                    onPickPhotos = {},
                    onOpenCamera = {},
                    onPickFiles = {},
                    onDismiss = { dismissed++ },
                    permissionModeLabel = "Bypass",
                    permissionModeAlert = true,
                    onOpenPermissionMode = { modeOpened++ },
                )
            }
        }
        composeRule.onNodeWithText("Add to Chat").assertIsDisplayed()
        val camera = composeRule.onNodeWithText("Camera").getBoundsInRoot()
        val photos = composeRule.onNodeWithText("Photos").getBoundsInRoot()
        val files = composeRule.onNodeWithText("Files").getBoundsInRoot()
        assertTrue("Camera, Photos, Files in that order", camera.right <= photos.left && photos.right <= files.left)

        composeRule.onNodeWithText("Permission mode").assertIsDisplayed()
        composeRule.onNodeWithText("Bypass").assertIsDisplayed()
        composeRule.onNodeWithTag("phone-attach-permission-mode").performClick()
        assertEquals(1, modeOpened)
        assertEquals(1, dismissed)
    }

    @Test
    fun longTextWrapsAndTheComposerGrows() {
        val state = TextFieldState("")
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneChatScreen(
                    composerState = state,
                    modelLabel = "Sonnet 5.5",
                    onSendMessage = {},
                    onStopTurn = {},
                    onScrollToWaitingCard = null,
                )
            }
        }
        composeRule.onNodeWithTag("phone-composer-collapsed").performClick()
        val field = composeRule.onNode(hasSetTextAction())
        val oneLine = field.getBoundsInRoot().let { it.bottom - it.top }
        // Robolectric does not measure glyph widths, so a long line never wraps here (it does on a device);
        // lines a single-line field would keep on one line show the same difference.
        composeRule.runOnIdle {
            state.setTextAndPlaceCursorAtEnd("first line\nsecond line\nthird line")
        }
        val wrapped = field.getBoundsInRoot().let { it.bottom - it.top }
        assertTrue("the field grows when the text wraps ($oneLine -> $wrapped)", wrapped > oneLine + 10.dp)
    }

    @Test
    fun anEmptyUnfocusedComposerIsOneRow_aTapOpensItFocused_andLeavingItEmptyFoldsItBack() {
        val state = TextFieldState("")
        lateinit var focusManager: FocusManager
        composeRule.setContent {
            focusManager = LocalFocusManager.current
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneChatScreen(
                    composerState = state,
                    modelLabel = "Sonnet 5.5",
                    onOpenAttachSheet = {},
                    onToggleVoiceRecording = {},
                    onSendMessage = {},
                    onStopTurn = {},
                    onScrollToWaitingCard = null,
                )
            }
        }

        // Folded, as Claude's app: +, the placeholder and the mic on one row; no field, chip or Send yet.
        val plus = composeRule.onNodeWithContentDescription("Attach").assertIsDisplayed().getBoundsInRoot()
        val row = composeRule.onNodeWithTag("phone-composer-collapsed").assertIsDisplayed().getBoundsInRoot()
        val mic = composeRule.onNodeWithContentDescription("Voice input").assertIsDisplayed().getBoundsInRoot()
        assertTrue("one row", plus.top < row.bottom && row.top < plus.bottom && mic.top < row.bottom && row.top < mic.bottom)
        composeRule.onNodeWithText("Message Sonnet 5.5…").assertIsDisplayed()
        assertTrue(composeRule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodes(hasContentDescription("Send message")).fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Sonnet 5.5").fetchSemanticsNodes().isEmpty())

        // A tap opens the full box with the field focused (the keyboard comes up with it).
        composeRule.onNodeWithTag("phone-composer-collapsed").performClick()
        composeRule.onNode(hasSetTextAction()).assertIsFocused()
        composeRule.onNodeWithText("Sonnet 5.5").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Send message").assertIsDisplayed()

        // Typed text keeps it open when the focus leaves; an empty box folds back.
        composeRule.runOnIdle { state.setTextAndPlaceCursorAtEnd("draft") }
        composeRule.runOnIdle { focusManager.clearFocus() }
        composeRule.onNode(hasSetTextAction()).assertIsDisplayed()
        composeRule.runOnIdle { state.setTextAndPlaceCursorAtEnd("") }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("phone-composer-collapsed").assertIsDisplayed()
    }
}
