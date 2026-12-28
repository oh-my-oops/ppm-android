package dev.ohmyoops.ppm.app.ui.assistant

import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.BottomSheet
import dev.ohmyoops.ppm.app.ui.tasks.pickDay
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.CardSnoozeChoice
import dev.ohmyoops.ppm.protocol.CardSnoozeOffer
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import dev.ohmyoops.ppm.state.assistant.snoozeUntilPhrase
import dev.ohmyoops.ppm.state.assistant.snoozedToastText
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A time past the card's deadline: a choice the server offered, or one picked by hand (no id). */
private data class PastDeadline(val choiceId: String?, val at: Long, val detail: String)

/**
 * "Remind me again…" for one request (`card-snooze-menu.tsx`). A sheet at every width: the times the
 * server offers, one picked by hand, and the question before a time after the card's deadline.
 */
@Composable
internal fun WaitingSnoozeMenu(model: AppModel, store: AssistantStore, card: AssistantCard, now: Long, onClose: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val context = LocalContext.current
    var offer by remember { mutableStateOf<CardSnoozeOffer?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var past by remember { mutableStateOf<PastDeadline?>(null) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(card.id) {
        val answer = try {
            Result.success(store.snoozeOffer(card.id))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        // Written on the main thread: an effect can resume on the worker that read, and the sheet then never draws it.
        withContext(Dispatchers.Main) {
            answer.onSuccess { offer = it }.onFailure { failed = it.message ?: "Could not load the times" }
        }
    }

    // On the app's scope: a snoozed card leaves the list, and this sheet with it, before the answer is read.
    fun send(choice: String?, until: Long?, confirm: Boolean = false) {
        if (busy) return
        busy = true
        val zone = offer?.zone
        model.scope.launch {
            val refusal = store.snooze(card.id, choice, until, card.payload.rev, confirm)
            busy = false
            if (refusal != null) {
                model.toast(ErrorToastMessage(refusal))
                return@launch
            }
            onClose()
            val at = until ?: offer?.choices?.firstOrNull { it.id == choice }?.at ?: return@launch
            model.toast(
                ErrorToastMessage(
                    snoozedToastText(at, now, zone),
                    action = ErrorToastMessage.Action("Undo") {
                        model.scope.launch { store.unsnooze(card.id)?.let { model.toast(ErrorToastMessage(it)) } }
                    },
                    kind = ErrorToastMessage.Kind.SUCCESS,
                ),
            )
        }
    }

    fun choose(choice: CardSnoozeChoice) {
        if (choice.afterDeadline) past = PastDeadline(choice.id, choice.at, choice.detail) else send(choice.id, null)
    }

    fun picked(at: Long) {
        val expires = offer?.expiresAt
        when {
            at < System.currentTimeMillis() + 60_000 -> model.toast(ErrorToastMessage("Pick a time at least a minute from now."))
            expires != null && at > expires -> past = PastDeadline(null, at, snoozeUntilPhrase(at, now, offer?.zone))
            else -> send(null, at)
        }
    }

    BottomSheet(onDismiss = onClose) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp).testTag("waiting-snooze-sheet")) {
            val loaded = offer
            val confirm = past
            when {
                loaded == null -> SheetLine(failed ?: "Loading\u2026")
                confirm != null -> PastDeadlineAsk(loaded, confirm, now, busy, onBack = { past = null }, onBefore = { send(it.id, null) }) {
                    send(confirm.choiceId, confirm.at.takeIf { confirm.choiceId == null }, confirm = true)
                }
                else -> {
                    BasicText("Remind me again\u2026", style = ppmText(14f, FontWeight.SemiBold).copy(color = tokens.text.color))
                    loaded.zone?.let { SheetLine(it) }
                    val expires = loaded.expiresAt
                    if (expires != null) {
                        val what = if (card.kind == "question") "question" else "request"
                        SheetLine(
                            "This " + what + " expires at " + snoozeUntilPhrase(expires, now, loaded.zone) +
                                ". Its chat stays stopped until then, and it is refused when it expires. Times after that are marked.",
                        )
                    } else if (card.kind == "urgent") {
                        SheetLine((card.provenance ?: "Marked urgent by its manager") + ".")
                    }
                    loaded.choices.forEach { choice ->
                        SnoozeRow(
                            icon = when (choice.id) {
                                "evening" -> ProductIcon.Moon
                                "tomorrow" -> ProductIcon.Sun
                                else -> ProductIcon.Clock
                            },
                            label = choice.label,
                            detail = choice.detail + if (choice.afterDeadline) " \u00B7 after expiry" else "",
                            danger = choice.afterDeadline,
                            tag = "waiting-snooze-" + choice.id,
                            enabled = !busy,
                        ) { choose(choice) }
                    }
                    SnoozeRow(ProductIcon.Clock, "Pick a date and time\u2026", null, false, "waiting-snooze-pick", !busy) {
                        pickInstant(context, loaded.zone, ::picked)
                    }
                }
            }
        }
    }
}

@Composable
private fun PastDeadlineAsk(
    offer: CardSnoozeOffer,
    past: PastDeadline,
    now: Long,
    busy: Boolean,
    onBack: () -> Unit,
    onBefore: (CardSnoozeChoice) -> Unit,
    onAnyway: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    Column(Modifier.testTag("waiting-snooze-confirm"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText("Snooze past the deadline?", style = ppmText(14f, FontWeight.SemiBold).copy(color = tokens.text.color))
        val expires = offer.expiresAt?.let { snoozeUntilPhrase(it, now, offer.zone) }.orEmpty()
        SheetLine("It expires at " + expires + ", before " + past.detail + ". When it expires PPM refuses it and the chat goes on without it.")
        val before = offer.choices.firstOrNull { it.id == "before_deadline" }
        if (before != null) {
            CardButton("Remind me at " + before.detail, { onBefore(before) }, Modifier.fillMaxWidth().testTag("waiting-snooze-instead"), enabled = !busy)
        } else {
            CardButton("Back", onBack, Modifier.fillMaxWidth(), enabled = !busy)
        }
        CardButton(
            "Snooze to " + past.detail,
            onAnyway,
            Modifier.fillMaxWidth().testTag("waiting-snooze-anyway"),
            variant = CardButtonVariant.PRIMARY,
            enabled = !busy,
        )
    }
}

@Composable
private fun SheetLine(text: String) {
    BasicText(text, Modifier.padding(vertical = 4.dp), style = ppmText(12f).copy(color = LocalPpmTokens.current.text3.color))
}

@Composable
private fun SnoozeRow(icon: ProductIcon, label: String, detail: String?, danger: Boolean, tag: String, enabled: Boolean, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    Row(
        Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = if (LocalPpmMobile.current) 44.dp else 32.dp)
            .ppmClickable(enabled = enabled, shape = RoundedCornerShape(8.dp), onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PpmIcon(icon, 16.dp, tokens.text2.color)
        BasicText(label, Modifier.weight(1f), style = ppmText(13f).copy(color = tokens.text.color))
        if (detail != null) BasicText(detail, style = ppmText(12f).copy(color = if (danger) tokens.error.color else tokens.text3.color))
    }
}

/** The system's date picker, then its time picker, a day ahead on the whole hour, in the offer's zone. */
private fun pickInstant(context: Context, zone: String?, onPick: (Long) -> Unit) {
    val id = zone?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()
    val start = ZonedDateTime.ofInstant(Instant.now(), id).plusDays(1).truncatedTo(ChronoUnit.HOURS)
    pickDay(context, start.toLocalDate().toString(), LocalDate.now().toString()) { day ->
        TimePickerDialog(context, { _, hour, minute ->
            onPick(LocalDate.parse(day).atTime(hour, minute).atZone(id).toInstant().toEpochMilli())
        }, start.hour, start.minute, true).show()
    }
}
