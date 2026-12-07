package dev.ohmyoops.ppm.app.ui.phone.chat

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The model chip in the phone composer's bar yields width, as the web's `[data-model-slot]`: its name is cut
 * with "…" and never runs under Send. On anh's Oppo (360 dp, larger font) the bar scrolled sideways instead,
 * so "Opus 5.5 High ⌄" was drawn under Send with its right end cut (2026-12-07).
 *
 * Native graphics: the legacy mode measures text far too narrow to overflow anything.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xxhdpi")
class PhoneComposerModelChipWidthTest {

    private val composeRule = createComposeRule()

    @get:Rule
    val rules: org.junit.rules.RuleChain = dev.ohmyoops.ppm.app.withComposeActivity(composeRule)

    @Test
    fun aLongModelChipShrinksWithAnEllipsis_neverRunningUnderSend() {
        RuntimeEnvironment.setFontScale(1.3f)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                PhoneChatScreen(
                    // A draft keeps the full composer open (an empty one folds to one line, no chips).
                    composerState = TextFieldState("hi"),
                    modelLabel = "Opus 5.5",
                    effortLabel = "High",
                    effortNotice = PhoneEffortNotice("Effort set by settings", "detail"),
                    onOpenAttachSheet = {},
                    onToggleVoiceRecording = {},
                    onSendMessage = {},
                    onStopTurn = {},
                    onScrollToWaitingCard = null,
                )
            }
        }
        val chip = composeRule.onNode(hasContentDescription("Model Opus 5.5", substring = true)).fetchSemanticsNode()
        val send = composeRule.onNodeWithContentDescription("Send message").assertIsDisplayed().getBoundsInRoot()
        val sendLeftPx = with(composeRule.density) { send.left.toPx() }
        // Unclipped: a chip scrolled past the row's edge still reports its whole width here.
        val chipRightPx = chip.positionInRoot.x + chip.size.width
        assertTrue("model chip ends at $chipRightPx px, Send starts at $sendLeftPx px", chipRightPx <= sendLeftPx + 0.5f)
        // Only the name is cut: the effort label stays whole inside the chip.
        val high = composeRule.onNodeWithText("High", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue("effort label inside the chip", high.positionInRoot.x + high.size.width <= chipRightPx)
    }
}
