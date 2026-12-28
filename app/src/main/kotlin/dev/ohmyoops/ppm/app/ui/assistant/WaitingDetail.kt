package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.client.assistantCard
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.DISMISSABLE_CARD_KINDS
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import dev.ohmyoops.ppm.state.assistant.AssistantView
import dev.ohmyoops.ppm.state.assistant.canSnooze
import dev.ohmyoops.ppm.state.assistant.cardTime
import dev.ohmyoops.ppm.state.assistant.escapeHiddenCharacters
import dev.ohmyoops.ppm.state.assistant.handedToLabel
import dev.ohmyoops.ppm.state.assistant.heldBehindLine
import dev.ohmyoops.ppm.state.assistant.isAwaitingCard
import dev.ohmyoops.ppm.state.assistant.previousLink
import dev.ohmyoops.ppm.state.assistant.typedOnCard
import dev.ohmyoops.ppm.state.assistant.userSaidSummary
import dev.ohmyoops.ppm.state.assistant.waitedLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The open request: a bar of the screen's own actions over the card. */
@Composable
internal fun WaitingDetail(
    model: AppModel,
    store: AssistantStore,
    view: AssistantView,
    pick: WaitingPick,
    current: AssistantCard,
    index: Int,
    rows: List<AssistantCard>,
    narrow: Boolean,
    now: Long,
) {
    val tokens = LocalPpmTokens.current
    Column(Modifier.fillMaxSize().testTag("waiting-detail")) {
        key(current.id) {
            DetailBar(model, store, pick, current, index, rows, narrow, now)
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            if (pick.linkId != null && current.status != "open") {
                BasicText(
                    if (isAwaitingCard(current)) "You answered this card \u00B7 the manager's answer comes as a new card" else "Finished request",
                    Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    style = ppmText(12f).copy(color = tokens.text3.color),
                )
            }
            val above: @Composable () -> Unit = { DetailHead(view, current, now) }
            val below: @Composable () -> Unit = { DetailContext(model, pick, current, rows) }
            val footer: @Composable () -> Unit = {
                if (pick.reply == current.id) CardReplyBar(model, current) { pick.reply = null }
            }
            val host = CardReplyHost(inManagerChat = false) { pick.reply = if (pick.reply == it.id) null else it.id }
            // These two draw their own shell, not the shared one, so the screen's lines go around them.
            val ownShell = current.kind == "digest" || current.kind == "rules_note"
            Box(Modifier.fillMaxWidth().weight(1f)) {
                CompositionLocalProvider(
                    LocalWaitingCardFrame provides if (ownShell) null else WaitingCardFrame(above, below, footer),
                    LocalCardReplyHost provides host,
                ) {
                    if (ownShell) {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            above()
                            Box(Modifier.padding(14.dp)) { AssistantCardView(model, current) }
                            below()
                            footer()
                        }
                    } else {
                        AssistantCardView(model, current)
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailBar(
    model: AppModel,
    store: AssistantStore,
    pick: WaitingPick,
    current: AssistantCard,
    index: Int,
    rows: List<AssistantCard>,
    narrow: Boolean,
    now: Long,
) {
    val tokens = LocalPpmTokens.current
    var snoozing by remember { mutableStateOf(false) }
    val action = rememberCardAction()
    val dismissable = current.status != "open" || current.kind in DISMISSABLE_CARD_KINDS
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (narrow) {
            BarButton(ProductIcon.ArrowLeft, "Back to the list", "waiting-back") {
                pick.showCard = false
                pick.reply = null
            }
        }
        if (index >= 0) {
            BasicText("${index + 1} of ${rows.size}", Modifier.padding(horizontal = 6.dp), style = ppmText(12f).copy(color = tokens.text3.color))
            BarButton(ProductIcon.ChevronUp, "Previous request", "waiting-prev", enabled = index > 0) { pick.select(rows[index - 1].id) }
            BarButton(ProductIcon.ChevronDown, "Next request", "waiting-next", enabled = index < rows.lastIndex) { pick.select(rows[index + 1].id) }
        }
        Spacer(Modifier.weight(1f))
        BarButton(ProductIcon.ExternalLink, "Open chat", "waiting-open-chat", enabled = current.sessionId != null, text = !narrow) {
            model.openCardChat(current)
        }
        BarButton(ProductIcon.Clock, "Snooze", "waiting-snooze", enabled = canSnooze(current) && !action.busy, text = !narrow) {
            snoozing = true
        }
        BarButton(ProductIcon.X, "Dismiss", "waiting-dismiss", enabled = dismissable && !action.busy, text = !narrow) {
            action.run { store.dismiss(current) }
        }
    }
    if (snoozing) WaitingSnoozeMenu(model, store, current, now) { snoozing = false }
    val note = action.error ?: "This request is answered, not dismissed".takeUnless { dismissable }
    if (note != null) {
        BasicText(
            note,
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 6.dp).testTag("waiting-bar-note"),
            style = ppmText(11f).copy(color = if (action.error != null) tokens.error.color else tokens.text3.color, textAlign = TextAlign.End),
        )
    }
}

@Composable
private fun BarButton(icon: ProductIcon, label: String, tag: String, enabled: Boolean = true, text: Boolean = false, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val size = if (LocalPpmMobile.current) 44.dp else 32.dp
    val ink = if (enabled) tokens.text2.color else tokens.text3.color.copy(alpha = 0.5f)
    Row(
        Modifier
            .defaultMinSize(minWidth = size, minHeight = size)
            .ppmClickable(enabled = enabled, shape = RoundedCornerShape(8.dp), onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .testTag(tag)
            .padding(horizontal = if (text) 8.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PpmIcon(icon, 16.dp, ink)
        if (text) BasicText(label, style = ppmText(12f).copy(color = ink))
    }
}

/** What it is, how long it has waited, the title and who it is from (`waiting-detail-head.tsx`). */
@Composable
private fun DetailHead(view: AssistantView, card: AssistantCard, now: Long) {
    val tokens = LocalPpmTokens.current
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val look = waitingLook(card)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            val (fill, ink) = toneColors(look.tone)
            TonePill(look.label, look.icon, fill, ink)
            card.projectName?.let { ProjectPill(it, Modifier.weight(1f, fill = false)) }
            Spacer(Modifier.weight(1f))
            waitedLabel(card, now)?.let { BasicText(it, style = ppmText(11f).copy(color = tokens.text3.color)) }
        }
        BasicText(card.title, style = ppmText(18f, FontWeight.SemiBold, lineHeight = 24f).copy(color = tokens.text.color))
        val time = cardTime(card.createdAt)
        val chat = card.payload.chatTitle
        val from = when {
            chat != null -> "From chat \u201C${escapeHiddenCharacters(chat)}\u201D in ${card.projectName ?: "PPM"} \u00B7 $time"
            card.projectName != null -> "From the ${card.projectName} manager \u00B7 $time"
            else -> "From PPM \u00B7 $time"
        }
        BasicText(from, style = ppmText(12f).copy(color = tokens.text3.color))
        handedToLabel(card.payload.handedTo, view.shortName)?.let {
            val warn = card.payload.handedTo?.state == "not_handed"
            BasicText(it, Modifier.testTag("waiting-handed-to"), style = ppmText(12f).copy(color = if (warn) tokens.warning.color else tokens.text2.color))
        }
    }
}

/** What the user said before, what waits behind this card and the card it follows. */
@Composable
private fun DetailContext(model: AppModel, pick: WaitingPick, card: AssistantCard, rows: List<AssistantCard>) {
    val tokens = LocalPpmTokens.current
    val quiet = ppmText(12f).copy(color = tokens.text2.color)
    val said = userSaidSummary(card.payload.userSaid)
    val held = heldBehindLine(card)
    val link = previousLink(card)
    if (said == null && held == null && link == null) return
    Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (said != null) {
            var open by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxWidth().ppmClickable { open = !open }.testTag("waiting-user-said")) {
                BasicText(said, style = quiet)
                if (open) {
                    card.payload.userSaid.forEach {
                        BasicText("${cardTime(it.at)} \u00B7 ${it.text}", Modifier.padding(top = 4.dp), style = quiet)
                    }
                }
            }
        }
        if (held != null) BasicText(held, Modifier.testTag("waiting-held-behind"), style = quiet)
        if (link != null) {
            var open by remember { mutableStateOf(false) }
            var previous by remember { mutableStateOf<AssistantCard?>(null) }
            var failed by remember { mutableStateOf(false) }
            var attempt by remember { mutableStateOf(0) }
            LaunchedEffect(open, attempt) {
                if (!open || previous != null) return@LaunchedEffect
                failed = false
                val answer = try {
                    model.api?.assistantCard(link.cardId)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    null
                }
                // On the main thread: an effect can resume on the worker that read, and the write is then never drawn.
                withContext(Dispatchers.Main) {
                    previous = answer
                    failed = answer == null
                }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(
                    listOfNotNull("Previous card", link.title).joinToString(" \u00B7 "),
                    Modifier.fillMaxWidth().ppmClickable { open = !open }.testTag("waiting-previous"),
                    style = quiet,
                )
                if (open) {
                    val before = previous
                    if (before != null) {
                        BasicText(before.title, style = ppmText(13f, FontWeight.SemiBold).copy(color = tokens.text.color))
                        val status = before.status.takeUnless { it == "open" }
                        BasicText(listOfNotNull(cardTime(before.createdAt), status).joinToString(" \u00B7 "), style = quiet)
                        if (before.body.isNotEmpty()) BasicText(before.body, style = quiet)
                        typedOnCard(before, link.replyId).forEach {
                            BasicText("Your reply \u00B7 ${cardTime(it.at)}\n${it.text}", style = quiet)
                        }
                        CardButton("Go to previous", {
                            if (rows.any { it.id == before.id }) pick.select(before.id) else pick.link(before.id)
                        })
                    } else if (failed) {
                        BasicText("The previous card could not be loaded.", style = quiet)
                        CardButton("Retry", { attempt++ })
                    } else {
                        BasicText("Loading\u2026", style = quiet)
                    }
                }
            }
        }
    }
}

/** Nothing is open: the request is still loading, or there is none to show. */
@Composable
internal fun WaitingEmpty(pick: WaitingPick, loaded: Boolean, empty: Boolean, footer: (@Composable () -> Unit)? = null) {
    val tokens = LocalPpmTokens.current
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp).testTag("waiting-empty"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        val linked = pick.linkId != null
        PpmIcon(ProductIcon.CheckCircle, 32.dp, tokens.text3.color, Modifier.size(32.dp))
        val title = when {
            linked -> pick.linkError ?: "Loading card"
            !loaded -> "Loading\u2026"
            empty -> "You're all caught up"
            else -> "Nothing matches these filters"
        }
        BasicText(title, style = ppmText(15f, FontWeight.SemiBold).copy(color = tokens.text.color, textAlign = TextAlign.Center))
        if (!linked && loaded) {
            BasicText(
                if (empty) "New requests from your managers will show up here." else "Clear the filters to see what is waiting.",
                style = ppmText(12f).copy(color = tokens.text3.color, textAlign = TextAlign.Center),
            )
        }
        if (pick.project != null || pick.kind != null) CardButton("Show everything", { pick.narrow(null, null) })
        footer?.invoke()
    }
}
