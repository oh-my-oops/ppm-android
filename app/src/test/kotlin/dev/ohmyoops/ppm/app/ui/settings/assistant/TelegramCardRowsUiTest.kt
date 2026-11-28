package dev.ohmyoops.ppm.app.ui.settings.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings → PPM Assistant → Telegram: the pinned card list and the unanswered-card reminder (`dddcfa0a2`, `9df31d304`). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h900dp-xhdpi")
class TelegramCardRowsUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test fun `minutes are a whole number from 1 to 240`() {
        assertEquals(5, parseReminderMinutes(" 5 "))
        assertEquals(240, parseReminderMinutes("240"))
        assertNull(parseReminderMinutes("0"))
        assertNull(parseReminderMinutes("241"))
        assertNull(parseReminderMinutes("2.5"))
        assertNull(parseReminderMinutes(""))
    }

    private fun check(mobile: Boolean) {
        var desk by mutableStateOf(false)
        var reminders by mutableStateOf(true)
        var minutes by mutableStateOf(CARD_REMINDER_DEFAULT)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column {
                    TelegramCardDeskRow(on = desk, saving = false, onSave = { desk = it })
                    TelegramCardReminderRows(
                        on = reminders,
                        storedMinutes = minutes,
                        quietWhileInPpm = false,
                        saving = false,
                        onSaveOn = { reminders = it },
                        onSaveMinutes = { minutes = it },
                    )
                }
            }
        }
        composeRule.onNodeWithText(CARD_DESK_LABEL, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText(CARD_REMINDERS_LABEL, useUnmergedTree = true).assertIsDisplayed()
        // With "Quiet while I'm at PPM" off every card rings, and the note says so.
        composeRule.onNodeWithText(
            "$CARD_REMINDERS_NOTE Quiet while I'm at PPM is off, so every card rings and none needs a reminder.",
            useUnmergedTree = true,
        ).assertExists()

        composeRule.onNode(hasTestTag("assistant-telegram-card-desk")).performClick()
        composeRule.waitForIdle()
        assertEquals(true, desk)

        composeRule.onNodeWithTag("assistant-telegram-card-reminder-minutes").performTextReplacement("300")
        composeRule.onNodeWithText("A whole number from 1 to 240.", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("assistant-telegram-card-reminder-minutes").performTextReplacement("15")
        composeRule.onNode(hasText("How long a card sent without a sound waits before its one reminder."), useUnmergedTree = true).assertExists()
        composeRule.onNodeWithTag("assistant-telegram-card-reminder-save").performClick()
        composeRule.waitForIdle()
        assertEquals(15, minutes)
        // Saved: nothing left to save.
        assertEquals(0, composeRule.onAllNodes(hasTestTag("assistant-telegram-card-reminder-save")).fetchSemanticsNodes().size)

        // Off: the minutes cannot be changed.
        composeRule.onNode(hasTestTag("assistant-telegram-card-reminders")).performClick()
        composeRule.waitForIdle()
        assertEquals(false, reminders)
        composeRule.onNodeWithTag("assistant-telegram-card-reminder-minutes").performTextReplacement("30")
        assertEquals(0, composeRule.onAllNodes(hasTestTag("assistant-telegram-card-reminder-save")).fetchSemanticsNodes().size)
        assertEquals(15, minutes)
    }

    @Test fun `tablet - the card list and reminder rows save what is set`() = check(mobile = false)

    @Config(qualifiers = "w400dp-h860dp-xxhdpi")
    @Test fun `phone - the card list and reminder rows save what is set`() = check(mobile = true)
}
