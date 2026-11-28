package dev.ohmyoops.ppm.app.ui.settings.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.PpmSwitch
import dev.ohmyoops.ppm.app.ui.SettingsButton
import dev.ohmyoops.ppm.app.ui.SettingsTextInput
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ppmText

/*
 * Settings → PPM Assistant → Telegram: the pinned list of waiting cards (`clawbot.card_desk`,
 * `dddcfa0a2`) and the one reminder for a card nobody answered (`clawbot.card_reminders`,
 * `clawbot.card_reminder_minutes`, `telegram-card-reminder-settings.tsx`). Rows of the same bordered
 * list as "Quiet while I'm at PPM". An older server answers none of these keys: the rows then stay hidden.
 */

internal const val CARD_DESK_LABEL = "Pinned list of cards waiting for you"
internal const val CARD_DESK_NOTE =
    "One pinned message lists every card still waiting and shows one whole, with its buttons, so you can answer them in turn. " +
        "New cards still arrive as their own messages; /cards brings the list to the bottom."
internal const val CARD_REMINDERS_LABEL = "Remind me about unanswered cards"
internal const val CARD_REMINDERS_NOTE =
    "A card sent without a sound while you were at PPM gets one reminder, with a sound, if nobody answers it in time. " +
        "Cards due together come as one message. Never sent in quiet hours: what is still waiting comes once they end."
internal const val CARD_REMINDER_MIN = 1
internal const val CARD_REMINDER_MAX = 240
internal const val CARD_REMINDER_DEFAULT = 5

/** The minutes typed, when the server would take them (`parseReminderMinutes`). */
internal fun parseReminderMinutes(text: String): Int? {
    val t = text.trim()
    if (!Regex("^\\d+$").matches(t)) return null
    return t.toIntOrNull()?.takeIf { it in CARD_REMINDER_MIN..CARD_REMINDER_MAX }
}

/** The card options the server keeps under `clawbot`; null fields: an older server that has none. */
internal data class TelegramCardOptions(val cardDesk: Boolean?, val cardReminders: Boolean?, val cardReminderMinutes: Int?)

@Composable
internal fun TelegramCardDeskRow(on: Boolean, saving: Boolean, onSave: (Boolean) -> Unit) {
    AsstDivider()
    AsstLine(CARD_DESK_LABEL, CARD_DESK_NOTE) {
        Box(Modifier.testTag("assistant-telegram-card-desk")) { PpmSwitch(on, onSave, enabled = !saving) }
    }
}

@Composable
internal fun TelegramCardReminderRows(
    on: Boolean,
    storedMinutes: Int,
    quietWhileInPpm: Boolean,
    saving: Boolean,
    onSaveOn: (Boolean) -> Unit,
    onSaveMinutes: (Int) -> Unit,
) {
    val tokens = LocalPpmTokens.current
    var text by remember { mutableStateOf(storedMinutes.toString()) }
    LaunchedEffect(storedMinutes) { text = storedMinutes.toString() }
    val minutes = parseReminderMinutes(text)
    val changed = minutes != storedMinutes
    AsstDivider()
    AsstLine(
        CARD_REMINDERS_LABEL,
        if (quietWhileInPpm) CARD_REMINDERS_NOTE else "$CARD_REMINDERS_NOTE Quiet while I'm at PPM is off, so every card rings and none needs a reminder.",
    ) {
        Box(Modifier.testTag("assistant-telegram-card-reminders")) { PpmSwitch(on, onSaveOn, enabled = !saving) }
    }
    AsstDivider()
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText("Remind after (minutes)", style = if (on) asstBody() else asstBody().copy(color = tokens.text3.color))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsTextInput(
                text,
                // Disabled while the reminder is off, as the web's field is.
                { if (on && !saving) text = it },
                "",
                Modifier.width(80.dp).testTag("assistant-telegram-card-reminder-minutes"),
                keyboardType = KeyboardType.Number,
            )
            if (changed && on) {
                SettingsButton(
                    "Save",
                    primary = true,
                    enabled = !saving && minutes != null,
                    modifier = Modifier.testTag("assistant-telegram-card-reminder-save"),
                ) { minutes?.let(onSaveMinutes) }
            }
        }
        BasicText(
            if (minutes == null) {
                "A whole number from $CARD_REMINDER_MIN to $CARD_REMINDER_MAX."
            } else {
                "How long a card sent without a sound waits before its one reminder."
            },
            style = ppmText(12f).copy(color = (if (minutes == null) tokens.error else tokens.text3).color),
        )
    }
}
