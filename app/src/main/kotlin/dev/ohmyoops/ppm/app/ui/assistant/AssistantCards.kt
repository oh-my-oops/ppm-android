package dev.ohmyoops.ppm.app.ui.assistant

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.orgRules
import dev.ohmyoops.ppm.app.ui.contextMenuGesture
import dev.ohmyoops.ppm.chat.CardVoiceTarget
import dev.ohmyoops.ppm.chat.MarkdownView
import dev.ohmyoops.ppm.chat.MirroredQuestionForm
import dev.ohmyoops.ppm.chat.RememberApprovalControl
import dev.ohmyoops.ppm.client.designShot
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.Rgba
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.CardImage
import dev.ohmyoops.ppm.protocol.CardOption
import dev.ohmyoops.ppm.protocol.CardQuestion
import dev.ohmyoops.ppm.protocol.CardTeamChange
import dev.ohmyoops.ppm.protocol.DISMISSABLE_CARD_KINDS
import dev.ohmyoops.ppm.protocol.LoadedRulesChange
import dev.ohmyoops.ppm.protocol.MANAGER_REPLY_CARD_KINDS
import dev.ohmyoops.ppm.protocol.Question
import dev.ohmyoops.ppm.protocol.RulesLine
import dev.ohmyoops.ppm.state.assistant.AnsweredCardPreview
import dev.ohmyoops.ppm.state.assistant.FOLLOWUP_WAITING_LINE
import dev.ohmyoops.ppm.state.assistant.NO_MANAGER_CHAT_NOTE
import dev.ohmyoops.ppm.state.assistant.SendOutcome
import dev.ohmyoops.ppm.state.assistant.answerSummary
import dev.ohmyoops.ppm.state.assistant.answeredCardPreview
import dev.ohmyoops.ppm.state.assistant.cardStatusLine
import dev.ohmyoops.ppm.state.assistant.cardTakesAnswersHere
import dev.ohmyoops.ppm.state.assistant.cardTime
import dev.ohmyoops.ppm.state.assistant.cardVersion
import dev.ohmyoops.ppm.state.assistant.decideHeldRules
import dev.ohmyoops.ppm.state.assistant.escapeHiddenCharacters
import dev.ohmyoops.ppm.state.assistant.isAnsweredDecision
import dev.ohmyoops.ppm.state.assistant.isOvernightCard
import dev.ohmyoops.ppm.state.assistant.latestRoundAnswered
import dev.ohmyoops.ppm.state.assistant.multiSelectHint
import dev.ohmyoops.ppm.state.assistant.multiSelectLimits
import dev.ohmyoops.ppm.state.overnightOutcomeLook
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What kind of card it is, as its head chip says (`CardLook`). */
enum class CardTone { NEED, OK, FAIL, INFO, DIGEST }

class CardLook(val label: String, val icon: ProductIcon, val tone: CardTone)

/** One action at a time on a card, its error shown on the card (`useCardAction`). */
@Stable
class CardAction(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun run(block: suspend () -> String?) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                error = block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun rememberCardAction(): CardAction {
    val scope = rememberCoroutineScope()
    return remember(scope) { CardAction(scope) }
}

/** The chat a card came from: its manager chat, or the other chat of the project it names (`openCardManagerChat`). */
fun AppModel.openCardChat(card: AssistantCard) {
    val project = card.projectName
    val session = card.sessionId
    if (project == null || session == null) {
        toast(ErrorToastMessage("This card does not name a chat to open."))
        return
    }
    // A Design chat's card opens its design, on that chat: the card is answered beside the canvas.
    card.payload.designSlug?.let { slug ->
        openDesignTab(slug, slug, projectName = project, sessionId = session, providerId = card.payload.chatProvider)
        return
    }
    assistant.openManagerChat(project, session, card.payload.chatTitle, card.payload.chatProvider)
}

/** Whether a manager chat's Reply is offered on [card]. */
private fun replyOffered(card: AssistantCard) = card.sessionId != null && card.projectName != null && card.kind in MANAGER_REPLY_CARD_KINDS

/** One PPM Assistant card, drawn by its kind (`AssistantCard`). */
@Composable
fun AssistantCardView(model: AppModel, card: AssistantCard) {
    when (card.kind) {
        "needs_decision", "urgent" -> DecisionCardView(model, card)
        "approval" -> ApprovalMirrorCardView(model, card)
        "question" -> QuestionMirrorCardView(model, card)
        "done", "failed" -> OutcomeCardView(model, card)
        "budget" -> BudgetCardView(model, card)
        "digest" -> DigestFold(card)
        "rules_note" -> RulesNoteCard(
            card,
            onOpenRules = { model.orgRules.openProject(it) },
            onOpenChat = { t -> model.assistant.openManagerChat(t.project, t.agentSessionId, t.agentTitle, t.providerId ?: "claude") },
        )
        "rules_change" -> RulesChangeCard(model, card)
        "lesson" -> LessonKindCard(model, card)
    }
}

/**
 * How the Waiting screen draws the card it has open: the body scrolls, with the screen's own lines
 * above and below it, and the buttons stay pinned over the reply box. A card that is not framed is
 * the bordered card of a list.
 */
class WaitingCardFrame(
    val above: @Composable () -> Unit,
    val below: @Composable () -> Unit,
    val footer: @Composable () -> Unit,
)

val LocalWaitingCardFrame = compositionLocalOf<WaitingCardFrame?> { null }

/** The frame's head has written the title, so the card does not write it again. */
private val LocalCardTitleInHead = compositionLocalOf { false }

@Composable
private fun ColumnScope.CardPane(framed: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (framed) Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), content = content) else content()
}

/**
 * The frame every card shares (`CardShell`): the head (kind, project, time), the provenance line,
 * the body, the manager's answer to a reply, and the buttons while it waits or how it ended.
 * A long press opens its menu: Reply, Open manager chat, Dismiss.
 */
@Composable
fun CardShell(
    model: AppModel,
    card: AssistantCard,
    look: CardLook,
    error: String? = null,
    meta: String? = null,
    actions: (@Composable RowScope.() -> Unit)? = null,
    secondary: (@Composable RowScope.() -> Unit)? = null,
    /** The buttons stay under the status line of a card that no longer waits. */
    keepActions: Boolean = false,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val status = cardStatusLine(card)
    val waiting = card.status == "open" && look.tone == CardTone.NEED
    val host = LocalCardReplyHost.current
    val frame = LocalWaitingCardFrame.current
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    // A card's buttons are the app's standard: 28 dp, the chip row's 26 dp on a phone.
    // The frame is this card's alone: a card drawn inside it is an ordinary one.
    CompositionLocalProvider(LocalCardButtonPhoneHeight provides 26.dp, LocalCardButtonStandard provides true, LocalWaitingCardFrame provides null, LocalCardTitleInHead provides (frame != null)) {
    Column(
        (
            if (frame != null) Modifier.fillMaxSize()
            else Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(tokens.panel.color, shape)
                .cssBorder((if (waiting) tokens.error.opacity(0.35) else tokens.border).color, shape)
            )
            .contextMenuGesture { menu = true }
            .testTag("assistant-card-${card.kind}"),
    ) {
        CardPane(frame != null) {
        if (frame != null) frame.above()
        else Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val (fill, ink) = toneColors(look.tone)
            TonePill(look.label, look.icon, fill, ink)
            if (card.projectName != null) ProjectPill(card.projectName!!, Modifier.weight(1f, fill = false))
            else if (meta != null) BasicText(meta, Modifier.weight(1f, fill = false), style = ppmText(12f).copy(color = tokens.text2.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.weight(1f))
            BasicText(cardTime(card.createdAt), style = ppmText(11f).copy(color = tokens.text3.color))
        }
        card.provenance?.let {
            BasicText(it, Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp), style = ppmText(11f, italic = true).copy(color = tokens.text3.color))
        }
        if (content != null || card.openChat != null) {
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                content?.invoke(this)
                // The chat doing the work the report is about: a row with Open chat.
                CardWorkingChat(model, card)
                CardReplacesLine(card)
                CardTaskClosedLine(card)
            }
        }
        frame?.below?.invoke()
        // Each reply the user gave on this card, with the manager's answer under it, in order.
        CardFollowUpThread(model, card)
        val note = card.answer?.note
        if (card.status == "open" && note != null) {
            BasicText(
                note,
                Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp).fillMaxWidth().background(tokens.error.opacity(0.1).color, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                style = ppmText(12f).copy(color = tokens.error.color),
            )
        }
        }
        // The screen's own bar holds Open chat and Dismiss, so a framed card leaves them out.
        val lesser = secondary.takeIf { frame == null }
        if (status != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            BasicText(status, Modifier.padding(horizontal = 14.dp, vertical = 8.dp).testTag("assistant-card-status"), style = ppmText(12f).copy(color = tokens.text3.color))
            if (card.withdrawal != null) WithdrawnCardActions(model, card)
            if (error != null && !keepActions) CardError(error, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp))
        }
        if ((status == null || keepActions) && (actions != null || lesser != null)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (error != null) CardError(error)
                // On a phone the lesser actions sit above, the answers under the thumb, first on the right.
                if (mobile) {
                    if (lesser != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = lesser)
                    if (actions != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), content = actions)
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (actions != null) actions()
                        Spacer(Modifier.weight(1f))
                        if (lesser != null) lesser()
                    }
                }
            }
        } else if (status == null && error != null) {
            CardError(error, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp))
        }
        frame?.footer?.invoke()
    }
    }
    if (menu) CardMenuSheet(model, card, host, onDismiss = { menu = false })
}

@Composable
internal fun toneColors(tone: CardTone): Pair<Rgba, Rgba> {
    val tokens = LocalPpmTokens.current
    return when (tone) {
        CardTone.NEED, CardTone.FAIL -> tokens.error.opacity(0.1) to tokens.error
        CardTone.OK -> tokens.success.opacity(0.1) to tokens.success
        CardTone.INFO -> tokens.panel2 to tokens.text2
        CardTone.DIGEST -> tokens.accentWash to tokens.accent
    }
}

@Composable
private fun CardError(text: String, modifier: Modifier = Modifier) {
    BasicText(text, modifier.testTag("assistant-card-error"), style = ppmText(12f).copy(color = LocalPpmTokens.current.error.color))
}

/** A card's menu (`cardMenuItems`): Reply, Open manager chat, Dismiss. */
@Composable
private fun CardMenuSheet(model: AppModel, card: AssistantCard, host: CardReplyHost?, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val items = buildList<Pair<String, () -> Unit>> {
        val hasManager = card.sessionId != null && card.projectName != null
        if (replyOffered(card)) add("Reply" to { (host?.replyTo ?: { c -> model.assistant.store?.replyTo(c) })(card) })
        if (hasManager && host?.inManagerChat != true) add("Open manager chat" to { model.openCardChat(card) })
        if (card.status == "open" && card.kind in DISMISSABLE_CARD_KINDS) {
            add("Dismiss" to {
                scope.launch {
                    model.assistant.store?.dismiss(card)?.let { model.toast(dev.ohmyoops.ppm.app.ErrorToastMessage(it)) }
                }
                Unit
            })
        }
    }
    if (items.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    AssistantSheet(title = card.title, onDismiss = onDismiss) {
        val tokens = LocalPpmTokens.current
        for ((label, run) in items) {
            BasicText(
                label,
                Modifier.fillMaxWidth().heightIn(min = 48.dp).ppmClickable { onDismiss(); run() }.padding(horizontal = 16.dp, vertical = 14.dp),
                style = ppmText(15f).copy(color = (if (label == "Dismiss") tokens.error else tokens.text).color),
            )
        }
    }
}

/** A card's long text as Markdown, no HTML; one that no longer waits folds past about eight lines (`CardText`). */
@Composable
fun CardText(text: String, fold: Boolean) {
    val tokens = LocalPpmTokens.current
    val long = remember(text) { text.lines().size > 8 || text.length > 640 }
    var open by remember(text) { mutableStateOf(false) }
    val folded = fold && long && !open
    Column {
        Box(if (folded) Modifier.heightIn(max = 180.dp).clip(RoundedCornerShape(0.dp)) else Modifier) {
            MarkdownView(text, rawHtml = false)
        }
        if (fold && long) {
            BasicText(
                if (open) "Show less" else "Show more",
                // A text button: 28 dp, 26 on a phone (design guidelines rule 3; no 44 dp minimum).
                Modifier.padding(top = 4.dp).heightIn(min = if (LocalPpmMobile.current) 26.dp else 28.dp).ppmClickable { open = !open }.wrapContentHeight().testTag("assistant-card-more"),
                style = ppmText(12f, FontWeight.Medium).copy(color = tokens.accent.color),
            )
        }
    }
}

@Composable
private fun CardTitle(text: String) {
    if (LocalCardTitleInHead.current) return
    BasicText(text, Modifier.testTag("assistant-card-title"), style = ppmText(15f, FontWeight.SemiBold, lineHeight = 20f).copy(color = LocalPpmTokens.current.text.color))
}

@Composable
private fun Subtle(text: String, warning: Boolean = false) {
    val tokens = LocalPpmTokens.current
    BasicText(text, style = ppmText(12f, lineHeight = 16f).copy(color = (if (warning) tokens.warning else tokens.text3).color))
}

/** The design screenshots on a report card (`CardImages`), fetched with the sign-in. */
@Composable
fun CardImages(model: AppModel, images: List<CardImage>) {
    if (images.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        images.forEachIndexed { i, image -> CardImageTile(model, image, i) }
    }
}

private val shots = mutableStateMapOf<String, ImageBitmap?>()

@Composable
private fun CardImageTile(model: AppModel, image: CardImage, index: Int) {
    val tokens = LocalPpmTokens.current
    var failed by remember(image.id) { mutableStateOf(false) }
    val bitmap = shots[image.id]
    LaunchedEffect(image.id) {
        if (shots.containsKey(image.id)) return@LaunchedEffect
        val api = model.api ?: return@LaunchedEffect
        try {
            val bytes = api.designShot(image.id)
            shots[image.id] = withContext(Dispatchers.Default) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    val name = if (image.label.isNotEmpty()) "${image.file} · ${image.label}" else image.file
    Column(
        Modifier.width(180.dp).clip(RoundedCornerShape(6.dp)).background(tokens.panel2.color).cssBorder(tokens.border.color, RoundedCornerShape(6.dp)),
    ) {
        Box(Modifier.fillMaxWidth().height(128.dp), contentAlignment = Alignment.Center) {
            if (bitmap != null) {
                Image(bitmap, "${index + 1}. ${image.designTitle} — $name", Modifier.fillMaxWidth().height(128.dp), contentScale = ContentScale.Crop, alignment = Alignment.TopCenter)
            } else {
                BasicText(if (failed) "Picture no longer kept" else "Loading…", style = ppmText(12f).copy(color = tokens.text2.color))
            }
        }
        BasicText("${index + 1}. $name", Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = ppmText(12f).copy(color = tokens.text2.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A manager's draft, whole and verbatim, hidden characters made visible (`CardDraft`). */
@Composable
fun CardDraftView(draft: dev.ohmyoops.ppm.protocol.CardDraft) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(tokens.panel2.color).cssBorder(tokens.border.color, shape).testTag("assistant-card-draft")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            PpmIcon(ProductIcon.Send, 12.dp, tokens.text3.color)
            BasicText("DRAFT", style = ppmText(11f, FontWeight.Medium).copy(color = tokens.text3.color))
            BasicText("to ${escapeHiddenCharacters(draft.to)}", style = ppmText(11f).copy(color = tokens.text3.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
        BasicText(escapeHiddenCharacters(draft.text), Modifier.padding(horizontal = 12.dp, vertical = 10.dp), style = ppmText(12.5f, kind = FontKind.MONO, lineHeight = 19f).copy(color = tokens.text.color))
    }
}

/** A decision card's choices, one button each, numbered as Telegram numbers them (`CardChoices`). */
@Composable
fun CardChoices(
    options: List<CardOption>,
    pressable: Boolean,
    chosenIds: Set<String>,
    disabled: Boolean,
    /** The heading of a card that takes several choices; its marks are boxes to tick. */
    several: String? = null,
    onChoose: (String) -> Unit,
) {
    val tokens = LocalPpmTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(if (!pressable) "CHOICES" else several?.uppercase() ?: "CHOOSE ONE", style = ppmText(11f, FontWeight.Medium).copy(color = tokens.text3.color))
        options.forEachIndexed { i, o ->
            val chosen = o.id in chosenIds
            val shape = RoundedCornerShape(8.dp)
            // At least the chip row's height (28 dp, 26 on a phone), taller when the words need it.
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (LocalPpmMobile.current) 26.dp else 28.dp)
                    .background((if (chosen) tokens.accentWash else tokens.panel).color, shape)
                    .cssBorder((if (chosen) tokens.accent else tokens.border).color, shape)
                    .ppmClickable(enabled = pressable && !disabled, shape = shape) { onChoose(o.id) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("assistant-card-choice-${o.id}"),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier.size(24.dp).background((if (chosen) tokens.accent else tokens.panel2).color, if (several == null) CircleShape else RoundedCornerShape(5.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (chosen) PpmIcon(ProductIcon.Check, 14.dp, tokens.accentFg.color)
                    else if (several == null) BasicText("${i + 1}", style = ppmText(11f, FontWeight.SemiBold).copy(color = tokens.text2.color))
                }
                Column(Modifier.weight(1f)) {
                    BasicText(escapeHiddenCharacters(o.label), style = ppmText(14f, FontWeight.Medium).copy(color = tokens.text.color))
                    o.description?.let { BasicText(escapeHiddenCharacters(it), style = ppmText(13f, lineHeight = 19f).copy(color = tokens.text2.color)) }
                    CardEffects(o.irreversible, o.effectsText)
                }
            }
        }
    }
}

/**
 * What an answer changes, whenever the card says so, with the mark on one that cannot be undone.
 * The server takes such a press only from a client that names the card's `rev`, and so shows this.
 */
@Composable
internal fun CardEffects(irreversible: Boolean, effects: String?) {
    if (irreversible) Subtle("Cannot be undone: asks again.", warning = true)
    effects?.let { Subtle(escapeHiddenCharacters(it)) }
}

/** What a lone OK does, when the card says so (`data-card-ok-does`). */
@Composable
private fun OkDoes(card: AssistantCard, label: String) {
    card.payload.okDoes?.let { Subtle("$label: ${escapeHiddenCharacters(it)}") }
    CardEffects(card.payload.okIrreversible, card.payload.effectsText)
}

/** A manager asking the user to decide (`DecisionCard`). */
@Composable
fun DecisionCardView(model: AppModel, card: AssistantCard) {
    val action = rememberCardAction()
    val host = LocalCardReplyHost.current
    val store = model.assistant.store
    val urgent = card.kind == "urgent"
    val draft = card.payload.draft
    val options = card.payload.options
    val open = card.status == "open"
    // An OK or a choice goes to the manager chat; with none, the server refuses it whatever okOffered says.
    val pressable = card.okOffered && cardTakesAnswersHere(card)
    val limits = multiSelectLimits(card.payload)
    // On the Waiting screen a press only picks and Send sends, as on the web.
    val pickFirst = LocalWaitingCardFrame.current != null
    // The server's question about an answer that cannot be undone, with the choices it was asked for
    // (none for OK). Kept for this version of the card only: a changed card is pressed again.
    var asking by remember(card.id, cardVersion(card)) { mutableStateOf<Pair<List<String>, String>?>(null) }
    var ticked by remember(card.id, cardVersion(card)) { mutableStateOf(emptyList<String>()) }
    fun press(ids: List<String>, confirmed: Boolean = false) = action.run {
        val answers = store ?: return@run null
        val outcome = when {
            ids.isEmpty() -> answers.ok(card, confirmed)
            limits != null -> answers.chooseMany(card, ids, confirmed)
            else -> answers.choose(card, ids.single(), confirmed)
        }
        asking = (outcome as? SendOutcome.Confirm)?.let { ids to it.question }
        when (outcome) {
            is SendOutcome.Sent, is SendOutcome.Confirm -> null
            is SendOutcome.Elsewhere -> outcome.message
            is SendOutcome.Changed -> outcome.message
            is SendOutcome.Failed -> outcome.message
        }
    }
    CardShell(
        model, card,
        CardLook(if (urgent) "Urgent" else "Needs your decision", if (urgent) ProductIcon.TriangleAlert else ProductIcon.BellRing, CardTone.NEED),
        error = action.error,
        actions = {
            if (pressable && options.isEmpty()) {
                val danger = card.payload.okIrreversible
                CardButton(
                    if (draft != null) "OK, send" else "OK",
                    { press(emptyList()) },
                    icon = if (danger) ProductIcon.TriangleAlert else ProductIcon.Check,
                    variant = if (danger) CardButtonVariant.DANGER else CardButtonVariant.PRIMARY,
                    enabled = !action.busy,
                )
            }
            // An Overnight card takes no words: there is no chat to send them to.
            if (!isOvernightCard(card)) CardButton("Reply", { (host?.replyTo ?: { c -> store?.replyTo(c) })(card) }, icon = ProductIcon.Undo2, enabled = card.sessionId != null)
        },
        secondary = {
            if (host?.inManagerChat != true) CardButton("Open chat", { model.openCardChat(card) }, icon = ProductIcon.ExternalLink, variant = CardButtonVariant.GHOST, secondary = true, enabled = card.sessionId != null)
            CardButton("Dismiss", { action.run { store?.dismiss(card) } }, icon = ProductIcon.X, variant = CardButtonVariant.GHOST, secondary = true, enabled = !action.busy)
        },
    ) {
        CardTitle(card.title)
        if (card.body.isNotEmpty()) CardText(card.body, fold = card.status != "open")
        CardImages(model, card.payload.images)
        CardFiles(model, card.payload.files)
        if (open && !cardTakesAnswersHere(card)) Subtle(NO_MANAGER_CHAT_NOTE)
        if (options.isNotEmpty()) {
            val canPress = open && pressable
            if (limits == null && pickFirst && canPress) {
                CardChoices(options, true, ticked.toSet(), action.busy) { id ->
                    asking = null
                    ticked = listOf(id)
                }
                CardButton(
                    "Send",
                    { press(ticked) },
                    Modifier.testTag("assistant-card-choices-send"),
                    variant = CardButtonVariant.PRIMARY,
                    enabled = !action.busy && ticked.size == 1,
                )
            } else if (limits == null) {
                CardChoices(options, canPress, setOfNotNull(card.answer?.choice?.id), action.busy) { id -> press(listOf(id)) }
            } else {
                val on = if (canPress) ticked else card.answer?.choices.orEmpty().map { it.id }
                CardChoices(options, canPress, on.toSet(), action.busy, several = multiSelectHint(limits, options.size)) { id ->
                    asking = null
                    ticked = options.map { it.id }.filter { if (it == id) it !in ticked else it in ticked }
                }
                if (canPress) CardButton(
                    "Send (${ticked.size})",
                    { press(ticked) },
                    Modifier.testTag("assistant-card-choices-send"),
                    variant = CardButtonVariant.PRIMARY,
                    enabled = !action.busy && ticked.size in limits.min..limits.max,
                )
            }
            if (!card.okOffered && open && cardTakesAnswersHere(card)) Subtle("These choices are too long or hold a hidden value, so they cannot be pressed here. Answer with Reply, or open the manager chat.")
        }
        if (draft != null) {
            CardDraftView(draft)
            if (!card.okOffered && open) Subtle("This draft is too long or holds a hidden value, so it cannot be approved here. Answer with Reply, or open the manager chat.")
        }
        if (options.isEmpty()) OkDoes(card, if (draft != null) "OK, send" else "OK")
        asking?.takeIf { open }?.let { (ids, question) ->
            Subtle(question, warning = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardButton("Yes, do it", { press(ids, confirmed = true) }, Modifier.testTag("assistant-card-confirm"), variant = CardButtonVariant.DANGER, enabled = !action.busy)
                CardButton("Cancel", { asking = null }, Modifier.testTag("assistant-card-confirm-cancel"), variant = CardButtonVariant.GHOST)
            }
        }
        if (card.payload.urgentCapped) Subtle("Held for the morning: this manager already raised its urgent reports tonight.")
    }
}

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** Who is asking: a manager chat, or another chat of the project (`Asker`). */
private fun asker(card: AssistantCard): String {
    val project = card.projectName ?: "project"
    val chat = card.payload.chatTitle ?: return "The $project manager chat"
    return "Chat “${escapeHiddenCharacters(chat)}” in $project"
}

@Composable
private fun OpenChatButton(model: AppModel, card: AssistantCard, primary: Boolean = false) {
    CardButton(
        if (primary) "Open in PPM" else if (card.payload.designSlug != null) "Open design" else "Open chat",
        { model.openCardChat(card) },
        icon = ProductIcon.ExternalLink,
        variant = if (primary) CardButtonVariant.PRIMARY else CardButtonVariant.GHOST,
        secondary = !primary,
        enabled = card.sessionId != null,
    )
}

/** What a card answered only in PPM says it waits for, by why (`IN_PPM_LABELS`). */
private fun inPpmLabel(why: String): String = when (why) {
    "design" -> "Needs you in the design"
    "mcp_sign_in" -> "Needs a sign-in"
    "review_in_ppm" -> "Allow it in the chat in PPM"
    else -> "Needs you in PPM"
}

private fun clockTime(ms: Long): String = CLOCK.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))

/**
 * A card left unanswered long enough that its chat counts as stopped says since when, loudly
 * (`WaitingSince`); a schedule's turn is named, since its schedule is stuck behind the card too.
 */
@Composable
fun CardWaitingSince(card: AssistantCard) {
    val since = card.payload.waitingSince ?: return
    if (card.status != "open") return
    BasicText(
        (if (card.payload.scheduledTurn) "A scheduled run of this chat has" else "This chat has") + " stood still waiting since " + clockTime(since) + ".",
        Modifier.testTag("assistant-card-waiting-since"),
        style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = LocalPpmTokens.current.error.color),
    )
}

/** Whether the card reached the phone; nothing is said while that is still being decided (`OutboundNote`). */
@Composable
fun CardOutboundNote(card: AssistantCard) {
    if (card.status != "open" || card.payload.queued) return
    val text = when (card.outbound) {
        "sent" -> "Sent to Telegram"
        "held" -> "Held for the end of quiet hours"
        "skipped" -> "Not sent to Telegram: no Telegram chat was reachable"
        else -> return
    }
    BasicText(text, Modifier.testTag("assistant-card-outbound"), style = ppmText(11f).copy(color = LocalPpmTokens.current.text3.color))
}

/** A card behind another of its chat: shown so the user knows, answered once it is in front. */
@Composable
private fun QueuedNote(card: AssistantCard) {
    if (!card.payload.queued || card.status != "open") return
    BasicText(
        "Waits behind another card of this chat: answer that one first.",
        Modifier.testTag("assistant-card-queued"),
        style = ppmText(12f, lineHeight = 16f).copy(color = LocalPpmTokens.current.warning.color),
    )
}

/** A card that gives up by itself says when, while it still waits. */
@Composable
private fun Deadline(card: AssistantCard) {
    val at = card.payload.expiresAt ?: return
    if (card.status != "open") return
    Subtle("Expires at " + clockTime(at) + ": if nobody answers by then, nothing is done.", warning = true)
}

/** A chat's approval, mirrored (`ApprovalMirrorCard`): Allow only when the card shows everything that would run. */
@Composable
fun ApprovalMirrorCardView(model: AppModel, card: AssistantCard) {
    val tokens = LocalPpmTokens.current
    val action = rememberCardAction()
    val store = model.assistant.store
    val d = card.payload.deciding
    val complete = d?.complete == true
    val inPpm = card.payload.answerInPpm
    // A database change or a vault unlock takes a password typed into PPM: there is nothing to press here.
    if (inPpm != null) {
        CardShell(model, card, CardLook(inPpmLabel(inPpm), ProductIcon.ShieldAlert, CardTone.NEED), error = action.error, actions = { OpenChatButton(model, card, primary = true) }) {
            BasicText(
                buildAnnotatedString {
                    append(asker(card) + " waits: ")
                    withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.SemiBold)) { append(card.title) }
                    append(".")
                },
                style = ppmText(13f).copy(color = tokens.text2.color),
            )
            if (inPpm == "design") Subtle("Answer it in the design: a Design chat is answered beside its canvas.")
            else d?.incompleteReason?.let { Subtle(it) }
            CardWaitingSince(card)
            CardOutboundNote(card)
        }
        return
    }
    val queued = card.payload.queued
    CardShell(
        model, card, CardLook(if (queued) "Waiting behind another card" else "Needs your approval", ProductIcon.ShieldAlert, CardTone.NEED),
        error = action.error,
        actions = if (queued) null else {
            {
                if (complete) CardButton("Allow", { action.run { store?.answer(card, true) } }, icon = ProductIcon.Check, variant = CardButtonVariant.PRIMARY, enabled = !action.busy)
                CardButton("Deny", { action.run { store?.answer(card, false) } }, icon = ProductIcon.X, variant = CardButtonVariant.DANGER, enabled = !action.busy)
            }
        },
        secondary = { OpenChatButton(model, card) },
    ) {
        BasicText(
            buildAnnotatedString {
                append(asker(card) + " wants to use ")
                withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.SemiBold)) { append(d?.title ?: card.title) }
                append(":")
            },
            style = ppmText(13f).copy(color = tokens.text2.color),
        )
        if (d != null && d.facts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (f in d.facts) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BasicText(f.label, style = ppmText(12f).copy(color = tokens.text3.color))
                        BasicText(f.value, Modifier.weight(1f), style = ppmText(12f).copy(color = tokens.text.color))
                    }
                }
            }
        }
        if (!d?.text.isNullOrEmpty()) {
            val shape = RoundedCornerShape(8.dp)
            BasicText(
                d!!.text,
                Modifier.fillMaxWidth().heightIn(max = 192.dp).background(tokens.panel2.color, shape).cssBorder(tokens.border.color, shape).padding(horizontal = 12.dp, vertical = 8.dp),
                style = ppmText(12f, kind = FontKind.MONO).copy(color = tokens.text.color),
            )
        }
        if (!complete && !queued) Subtle(d?.incompleteReason ?: "Open the ${if (card.payload.chatTitle != null) "chat" else "manager chat"} to see all of it before allowing.", warning = true)
        val remember = card.payload.remember
        if (complete && !queued && card.status == "open" && remember != null) {
            RememberApprovalControl(remember.label, remember.suggest, enabled = !action.busy, onRemember = { action.run { store?.answer(card, true, remember = true) } })
        }
        QueuedNote(card)
        CardWaitingSince(card)
        Deadline(card)
        CardOutboundNote(card)
    }
}

/**
 * Whether every question can be answered on the card: each has options or takes typed text, and
 * none asks for a secret (a secret is typed in the chat, never on a card other screens show).
 */
fun answerableOnCard(questions: List<CardQuestion>): Boolean =
    questions.isNotEmpty() && questions.all { (it.options.isNotEmpty() || it.allowsFreeText) && !it.secret }

/**
 * A chat's question, mirrored (`QuestionMirrorCard`): answered with the very form the chat that
 * asked shows — the same options, "Other" where it takes typed text, several choices where
 * allowed, Submit and Skip (a deny) — sending the answers by question id. Only the frame is the
 * card's own. A question asking for a secret is answered in the chat itself.
 */
@Composable
fun QuestionMirrorCardView(model: AppModel, card: AssistantCard) {
    val tokens = LocalPpmTokens.current
    val action = rememberCardAction()
    val store = model.assistant.store
    val questions = card.payload.questions
    val open = card.status == "open"
    val queued = card.payload.queued
    val answerHere = open && !queued && answerableOnCard(questions)
    val many = questions.size > 1
    CardShell(
        model, card, CardLook(if (many) "${questions.size} questions" else "Needs your answer", ProductIcon.CircleHelp, CardTone.NEED),
        error = action.error,
        secondary = { OpenChatButton(model, card) },
    ) {
        if (answerHere) {
            val asked = remember(questions) {
                questions.map { q -> Question(q.question, q.header, q.options.map { Question.Option(it.label, it.description) }, q.multiSelect, id = q.id) }
            }
            Box(Modifier.testTag("assistant-card-question-form")) {
                MirroredQuestionForm(
                    asked,
                    freeText = questions.map { it.allowsFreeText },
                    onSubmit = { answers -> if (!action.busy) action.run { store?.answerQuestions(card, answers) } },
                    onSkip = { if (!action.busy) action.run { store?.answer(card, false) } },
                    voice = remember(card.id) { card.sessionId?.let { CardVoiceTarget(card.projectName, it, card.payload.chatProvider ?: "claude") } },
                )
            }
        } else {
            // No longer waiting, or answered in the chat: what was asked, as text.
            questions.forEachIndexed { i, q ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (q.header != null || many) {
                        BasicText(
                            listOfNotNull(if (many) "${i + 1}/${questions.size}" else null, q.header?.let(::escapeHiddenCharacters)).joinToString("  ").uppercase(),
                            style = ppmText(11f, FontWeight.SemiBold).copy(color = tokens.text3.color),
                        )
                    }
                    BasicText(escapeHiddenCharacters(q.question), style = ppmText(14f, FontWeight.Medium).copy(color = tokens.text.color))
                    for (o in q.options) {
                        BasicText("•  " + escapeHiddenCharacters(o.label), Modifier.padding(start = 8.dp), style = ppmText(13f).copy(color = tokens.text2.color))
                    }
                }
            }
        }
        if (open && !answerHere && !queued) Subtle("Answer it in the ${if (card.payload.chatTitle != null) "chat" else "manager chat"}.")
        if (card.payload.chatTitle != null) Subtle("Asked by ${asker(card)}.")
        QueuedNote(card)
        CardWaitingSince(card)
        CardOutboundNote(card)
    }
}

/** A manager's done or failed report (`OutcomeCard`). */
@Composable
fun OutcomeCardView(model: AppModel, card: AssistantCard) {
    val action = rememberCardAction()
    val store = model.assistant.store
    val host = LocalCardReplyHost.current
    // The Waiting screen's own bar holds Open chat, and names "read" as web's waiting window does.
    val framed = LocalWaitingCardFrame.current != null
    val report: @Composable RowScope.() -> Unit = {
        CardButton(
            if (framed) "Mark as read" else "OK (read)",
            { action.run { store?.dismiss(card) } },
            icon = if (framed) ProductIcon.Check else null,
            variant = CardButtonVariant.PRIMARY,
            enabled = !action.busy,
            modifier = Modifier.testTag("assistant-card-read"),
        )
        // An Overnight report takes no words: PPM wrote it and there is no chat to send them to.
        if (card.payload.overnight == null) {
            CardButton(
                "Reply",
                { (host?.replyTo ?: { c -> store?.replyTo(c) })(card) },
                icon = if (framed) ProductIcon.Undo2 else null,
                enabled = !action.busy && card.sessionId != null,
                modifier = Modifier.testTag("assistant-card-reply"),
            )
        }
    }
    val openChat: @Composable RowScope.() -> Unit = {
        CardButton("Open chat", { model.openCardChat(card) }, icon = ProductIcon.ExternalLink, enabled = card.sessionId != null)
    }
    CardShell(
        model, card,
        outcomeLook(card),
        error = action.error,
        actions = if (framed) report else openChat,
        secondary = report.takeUnless { framed },
        keepActions = framed,
    ) {
        CardTitle(card.title)
        val changes = card.payload.taskChanges
        if (card.body.isNotEmpty() && changes.isEmpty()) CardText(card.body, fold = true)
        if (changes.isNotEmpty()) {
            Subtle("Made in a turn PPM started, not one you wrote in.")
            for (c in changes) {
                BasicText(listOfNotNull(c.ref, c.summary).joinToString("  "), style = ppmText(13f).copy(color = LocalPpmTokens.current.text.color))
            }
        }
        CardImages(model, card.payload.images)
        CardFiles(model, card.payload.files)
        if (card.payload.taskChangesMore > 0) Subtle("…and ${card.payload.taskChangesMore} more: see each task's History in PPM.")
        if (card.payload.overnight != null) Subtle("Written by PPM Overnight.")
        else if (card.payload.detected) Subtle("Seen by PPM: the manager chat has not reported on it.")
    }
}

/** The pill: an Overnight report follows how the night went, not the card's kind ("0 of 1 done" is not Done). */
private fun outcomeLook(card: AssistantCard): CardLook {
    if (card.kind == "failed") return CardLook("Failed", ProductIcon.XCircle, CardTone.FAIL)
    val (label, tone) = overnightOutcomeLook(card.payload.overnight?.outcome)
    return when (tone) {
        "need" -> CardLook(label, ProductIcon.Clock, CardTone.NEED)
        "info" -> CardLook(label, ProductIcon.TriangleAlert, CardTone.INFO)
        "fail" -> CardLook(label, ProductIcon.TriangleAlert, CardTone.FAIL)
        else -> CardLook(label, ProductIcon.CircleCheckIcon, CardTone.OK)
    }
}

/** The Assistant pausing its own messages (`BudgetCard`). */
@Composable
fun BudgetCardView(model: AppModel, card: AssistantCard) {
    val action = rememberCardAction()
    CardShell(
        model, card, CardLook("Assistant paused messaging", ProductIcon.Pause, CardTone.NEED),
        error = action.error,
        actions = { CardButton("Dismiss", { action.run { model.assistant.store?.dismiss(card) } }, icon = ProductIcon.X, variant = CardButtonVariant.GHOST, enabled = !action.busy) },
    ) {
        BasicText(card.body.ifEmpty { card.title }, style = ppmText(14f).copy(color = LocalPpmTokens.current.text2.color))
    }
}

private fun plural(n: Int, word: String) = "$n $word${if (n == 1) "" else "s"}"

/** "3 projects, 4 items" (`digestSummary`). */
fun digestSummary(card: AssistantCard): String {
    val projects = card.payload.projects
    if (projects.isEmpty()) return "${plural(1, "project")}, ${plural(card.payload.items.size, "item")}"
    return "${plural(projects.size, "project")}, ${plural(projects.sumOf { it.items.size }, "item")}"
}

/** The morning digest as one line that opens into its per-project lists (`DigestFold`). */
@Composable
fun DigestFold(card: AssistantCard) {
    val tokens = LocalPpmTokens.current
    var open by remember(card.id) { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (LocalPpmMobile.current) 44.dp else 36.dp)
                .background(tokens.panel.opacity(0.6).color, shape)
                .cssBorder(tokens.border.color, shape)
                .ppmClickable(shape = shape) { open = !open }
                .padding(horizontal = 12.dp)
                .testTag("assistant-digest-fold"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PpmIcon(ProductIcon.Coffee, 14.dp, tokens.text2.color)
            BasicText("Morning digest · ${digestSummary(card)}", Modifier.weight(1f), style = ppmText(12f).copy(color = tokens.text2.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(cardTime(card.createdAt), style = ppmText(11f).copy(color = tokens.text3.color))
            BasicText(if (open) "Fold" else "Open", style = ppmText(12f).copy(color = tokens.text3.color))
        }
        if (open) DigestCardBody(card)
    }
}

@Composable
private fun DigestCardBody(card: AssistantCard) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().background(tokens.panel.color, shape).cssBorder(tokens.border.color, shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (card.payload.resurfaced.isNotEmpty()) {
            BasicText("Back from snooze today", style = ppmText(13f, FontWeight.SemiBold).copy(color = tokens.text.color))
            for ((_, ref, title) in card.payload.resurfaced) BasicText("$ref  $title", style = ppmText(13f).copy(color = tokens.text.color))
        }
        val projects = card.payload.projects
        if (projects.isEmpty()) {
            BasicText(card.projectName ?: "project", style = ppmText(13f, FontWeight.SemiBold).copy(color = tokens.text.color))
            card.payload.items.forEachIndexed { i, item -> BasicText("${i + 1}. $item", style = ppmText(13f).copy(color = tokens.text.color)) }
        }
        for (p in projects) {
            BasicText(p.name, style = ppmText(13f, FontWeight.SemiBold).copy(color = tokens.text.color))
            when {
                !p.answered -> BasicText("No answer yet (busy)", style = ppmText(13f, italic = true).copy(color = tokens.text3.color))
                p.items.isEmpty() -> BasicText("Nothing new", style = ppmText(13f).copy(color = tokens.text2.color))
                else -> p.items.forEachIndexed { i, item -> BasicText("${i + 1}. $item", style = ppmText(13f).copy(color = tokens.text.color)) }
            }
            p.waitingSummary?.let { BasicText("$it · from Tasks", style = ppmText(12f, FontWeight.Medium).copy(color = tokens.text2.color)) }
        }
        val waiting = card.payload.learningWaiting
        if (waiting > 0) {
            BasicText(
                androidx.compose.ui.text.buildAnnotatedString {
                    withStyle(androidx.compose.ui.text.SpanStyle(color = tokens.text.color, fontWeight = FontWeight.Medium)) { append("Learning:") }
                    append(" $waiting lesson" + (if (waiting == 1) "" else "s") + " waiting")
                },
                Modifier.testTag("digest-learning"),
                style = ppmText(14f).copy(color = tokens.text2.color),
            )
        }
    }
}

/**
 * A manager rules note (`RulesNoteCard`): the head reads like every other card's (the kind and the
 * project on one line, the time at its end), what happened whole on its own line below, and the lines
 * it quotes behind a disclosure. A note about the team (an agent an AI created or changed without
 * asking) says "Team changed", lists each field as it was and as it is, and opens that agent's chat.
 * A note that points at the agent org chart's Rules screen carries Open rules.
 */
@Composable
fun RulesNoteCard(card: AssistantCard, onOpenRules: ((project: String) -> Unit)? = null, onOpenChat: ((CardTeamChange) -> Unit)? = null) {
    val tokens = LocalPpmTokens.current
    var open by remember(card.id) { mutableStateOf(false) }
    val team = card.payload.teamChange
    val lines = card.payload.removed.map { RulesLine(false, it) } + card.payload.added.map { RulesLine(true, it) }
    val muted = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color)
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp).testTag("assistant-card-rules_note")) {
        Row(Modifier.fillMaxWidth().testTag("note-head"), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            PpmIcon(if (team != null) ProductIcon.Users else ProductIcon.ScrollText, 14.dp, tokens.text3.color)
            BasicText(if (team != null) "Team changed" else "Rules updated", style = ppmText(12f, FontWeight.Medium).copy(color = tokens.text3.color), maxLines = 1)
            card.projectName?.let { ProjectPill(it, Modifier.weight(1f, fill = false).testTag("note-project")) }
            Spacer(Modifier.weight(1f))
            BasicText(cardTime(card.createdAt), style = muted)
        }
        BasicText(card.title, Modifier.padding(start = 20.dp, top = 2.dp).testTag("note-title"), style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text2.color))
        if (card.body.isNotEmpty()) BasicText(card.body, Modifier.padding(start = 20.dp), style = muted)
        if (team != null) {
            Column(Modifier.padding(start = 20.dp, top = 2.dp).testTag("team-note-facts")) {
                for (f in team.facts) {
                    BasicText(
                        androidx.compose.ui.text.buildAnnotatedString {
                            withStyle(androidx.compose.ui.text.SpanStyle(color = tokens.text3.color)) { append(f.label + ": ") }
                            if (f.from == null) {
                                append(f.to)
                            } else {
                                append(f.from)
                                withStyle(androidx.compose.ui.text.SpanStyle(color = tokens.text3.color)) { append(" → ") }
                                append(f.to)
                            }
                        },
                        style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color),
                    )
                }
            }
            if (onOpenChat != null) {
                Box(Modifier.padding(start = 20.dp, top = 4.dp)) {
                    CardButton("Open chat", { onOpenChat(team) }, Modifier.testTag("team-note-open-chat"), icon = ProductIcon.MessageCircle)
                }
            }
        }
        val rulesProject = card.payload.openRulesProject
        if (rulesProject != null && onOpenRules != null) {
            Box(Modifier.padding(start = 20.dp, top = 4.dp)) {
                CardButton("Open rules", { onOpenRules(rulesProject) }, Modifier.testTag("rules-note-open-rules"), icon = ProductIcon.Layers)
            }
        }
        if (lines.isNotEmpty()) {
            BasicText(
                if (open) "Hide the lines" else "Show the lines",
                Modifier.padding(start = 20.dp, top = 4.dp).heightIn(min = if (LocalPpmMobile.current) 26.dp else 28.dp)
                    .ppmClickable { open = !open }.wrapContentHeight().testTag("rules-note-lines"),
                style = muted,
            )
            if (open) ChangeLines(lines, modifier = Modifier.padding(start = 20.dp))
        }
    }
}

/**
 * A held rules change waiting on the user (`RulesChangeCard`): every line it adds and removes, in
 * file order. When the card's stored copy is the whole change ([CardPayload.rulesComplete]), Approve
 * acts on it; otherwise the card reads the whole change from its layer and shows it with Approve, and
 * only when that cannot be read does it send the user to the screen where the change is decided.
 * Revert is always offered: it keeps the rules in force.
 */
@Composable
fun RulesChangeCard(
    model: AppModel,
    card: AssistantCard,
    /** The change already loaded (the `/rules-change/<id>` viewer), so the card does not ask again. */
    initialReview: LoadedRulesChange? = null,
    /** Called once Approve or Revert went through. */
    onDecided: (() -> Unit)? = null,
) {
    val action = rememberCardAction()
    val hash = card.payload.rulesHash
    val whole = card.payload.rulesComplete
    val scope = card.payload.rulesScope
    val review = rememberRulesChangeReview(model, if (!whole && card.status == "open" && hash != null) card.id else null, initialReview)
    val fresh = review.current?.change
    val shown = fresh?.takeIf { it.showable }
    val canApprove = whole || shown != null
    val screen = rulesChangeScreenLabel(card)
    val screenIcon = if (scope != null) ProductIcon.Layers else ProductIcon.Settings
    fun decide(approve: Boolean) {
        action.run {
            val refused = decideRulesCard(model, card, approve)
            if (refused == null) onDecided?.invoke()
            refused
        }
    }
    CardShell(
        model, card, CardLook("Rules change waiting", ProductIcon.ScrollText, CardTone.NEED),
        error = action.error,
        actions = {
            if (canApprove || review.loading) {
                CardButton(
                    "Approve change", { decide(true) }, Modifier.testTag("rules-change-approve"),
                    icon = if (review.loading) ProductIcon.Loader2 else ProductIcon.Check,
                    variant = CardButtonVariant.PRIMARY, enabled = !action.busy && hash != null && canApprove,
                )
            } else {
                CardButton(screen, { openRulesChangeScreen(model, card) }, Modifier.testTag("rules-change-open-screen"), icon = screenIcon, variant = CardButtonVariant.PRIMARY)
            }
            CardButton("Revert", { decide(false) }, Modifier.testTag("rules-change-revert"), icon = ProductIcon.Undo2, variant = CardButtonVariant.DANGER, enabled = !action.busy && hash != null)
        },
        secondary = if (canApprove && !whole) {
            { CardButton(screen, { openRulesChangeScreen(model, card) }, Modifier.testTag("rules-change-open-screen"), icon = screenIcon, secondary = true) }
        } else null,
    ) {
        BasicText(card.title, style = ppmText(14f, FontWeight.SemiBold).copy(color = LocalPpmTokens.current.text.color))
        if (card.body.isNotEmpty()) BasicText(card.body, style = ppmText(14f).copy(color = LocalPpmTokens.current.text2.color))
        if (shown != null) RulesChangeFull(shown) else ChangeLines(card.payload.changes)
        if (!whole && card.status == "open" && shown == null) {
            val error = review.error
            val text = when {
                review.loading -> "Loading the whole change…"
                error != null -> "The card shows part of the change and the rest could not be loaded ($error). $screen to see it whole and decide."
                fresh != null && !fresh.waiting -> "This change is no longer waiting: it was decided, replaced or edited."
                fresh?.baseChanged == true -> "The rules in force changed after this was proposed, so approving it would undo that change unseen. Revert it and have it proposed again."
                fresh != null && fresh.changes == null && fresh.proposed == null -> "The proposed file has no rule lines left: approving it would remove every rule. $screen to look at it."
                else -> "The card shows part of the change. $screen to see it whole and decide."
            }
            BasicText(text, Modifier.testTag("rules-incomplete"), style = ppmText(12f, lineHeight = 16f).copy(color = LocalPpmTokens.current.text2.color))
        }
        Subtle("The rules in force stay as they are until you choose.")
    }
}

/**
 * Approve or Revert a held change by its hash: a layer of the agent org chart through the org rules,
 * a manager's own change through its project. Null when it went through, else the refusal. Works
 * without the Assistant's store too (the `/rules-change/<id>` viewer).
 */
private suspend fun decideRulesCard(model: AppModel, card: AssistantCard, approve: Boolean): String? {
    val api = model.api ?: return "Not connected"
    return decideHeldRules(api, card, approve)
}

/** Cards opened again from their fold, by id: the stream re-places a card as messages arrive. */
private val unfolded = mutableStateMapOf<String, Boolean>()

/** A decision the user no longer has to make: one line that opens the card again (`AnsweredCardFold`). */
@Composable
fun AnsweredCardFold(model: AppModel, card: AssistantCard) {
    val tokens = LocalPpmTokens.current
    val open = unfolded[card.id] == true
    val setAside = card.status == "dismissed" || card.status == "gone"
    val shape = RoundedCornerShape(12.dp)
    // Folded, the start of the reply and its answer are read in place; opened, the card shows them whole.
    val preview = remember(open, card.followUp, card.followUps) { if (open) null else answeredCardPreview(card.followUp, card.followUps) }
    // "manager answered" only while the latest reply has its answer: a newer one may still wait.
    val answered = latestRoundAnswered(card.followUpRounds)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // A list row, sized by what it holds (no 44 dp minimum: design guidelines rule 3).
        Row(
            Modifier
                .fillMaxWidth()
                .background(tokens.panel.opacity(0.6).color, shape)
                .cssBorder(tokens.border.color, shape)
                .ppmClickable(shape = shape) { if (open) unfolded.remove(card.id) else unfolded[card.id] = true }
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("assistant-answered-${card.id}"),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = if (preview != null) Alignment.Top else Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(24.dp).background((if (setAside) tokens.panel2 else tokens.success.opacity(0.1)).color, CircleShape),
                contentAlignment = Alignment.Center,
            ) { PpmIcon(if (setAside) ProductIcon.X else ProductIcon.Check, 14.dp, (if (setAside) tokens.text2 else tokens.success).color) }
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(card.title, Modifier.weight(1f, fill = false), style = ppmText(13f, FontWeight.Medium).copy(color = tokens.text.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    card.projectName?.let { ProjectPill(it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    BasicText(answerSummary(card), Modifier.weight(1f, fill = false), style = ppmText(12f).copy(color = tokens.text2.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (answered) BasicText("manager answered", Modifier.testTag("assistant-answered-followup"), style = ppmText(12f).copy(color = tokens.accent.color))
                }
                preview?.let { AnsweredCardPreviewLines(it) }
            }
            BasicText(
                cardTime(card.answer?.at ?: card.updatedAt),
                if (preview != null) Modifier.padding(top = 2.dp) else Modifier,
                style = ppmText(11f).copy(color = tokens.text3.color),
            )
            PpmIcon(
                if (open) ProductIcon.ChevronUp else ProductIcon.ChevronDown,
                16.dp,
                tokens.text3.color,
                modifier = if (preview != null) Modifier.padding(top = 2.dp) else Modifier,
            )
        }
        if (open) AssistantCardView(model, card)
    }
}

/**
 * Under a folded card's summary: one line of the user's reply and at most two of the manager's
 * answer, as plain text (`data-answered-preview`), behind a 2 dp rule on the left.
 */
@Composable
private fun AnsweredCardPreviewLines(preview: AnsweredCardPreview) {
    val tokens = LocalPpmTokens.current
    val rule = tokens.border.color
    Column(
        Modifier
            .padding(top = 4.dp)
            .drawBehind { drawRect(rule, size = androidx.compose.ui.geometry.Size(2.dp.toPx(), size.height)) }
            .padding(start = 8.dp)
            .testTag("assistant-answered-preview"),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val style = ppmText(12f, lineHeight = 16.5f)
        if (preview.reply.isNotEmpty()) {
            BasicText(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append("You: ") }
                    append(preview.reply)
                },
                Modifier.testTag("assistant-answered-reply"),
                style = style.copy(color = tokens.text3.color),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (preview.waiting) {
            Row(Modifier.testTag("assistant-answered-waiting"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                WaitingDot()
                BasicText(FOLLOWUP_WAITING_LINE, style = style.copy(color = tokens.accent.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (preview.answer.isNotEmpty()) {
            BasicText(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append("Manager: ") }
                    append(preview.answer)
                },
                Modifier.testTag("assistant-answered-answer"),
                style = style.copy(color = tokens.text2.color),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Where a waiting decision sits in the stream: one line that leads to the set (`DecisionSetStub`). */
@Composable
fun DecisionSetStub(model: AppModel, card: AssistantCard) {
    val tokens = LocalPpmTokens.current
    val urgent = card.kind == "urgent"
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .background(tokens.warning.opacity(0.05).color, shape)
            .cssBorder(tokens.warning.opacity(0.4).color, shape)
            .ppmClickable(shape = shape) { model.assistant.store?.jumpTo(card.id) }
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("assistant-decision-stub-${card.id}"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (urgent) tokens.error else tokens.warning
        Box(Modifier.size(24.dp).background(ink.opacity(0.1).color, CircleShape), contentAlignment = Alignment.Center) {
            PpmIcon(if (urgent) ProductIcon.TriangleAlert else ProductIcon.BellRing, 14.dp, ink.color)
        }
        Column(Modifier.weight(1f)) {
            BasicText(card.title, style = ppmText(13f, FontWeight.Medium).copy(color = tokens.text.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(
                "${card.projectName?.let { "$it · " }.orEmpty()}${if (urgent) "urgent · " else ""}waiting in the set below",
                style = ppmText(12f).copy(color = tokens.text2.color), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        BasicText(cardTime(card.createdAt), style = ppmText(11f).copy(color = tokens.text3.color))
        if (!LocalPpmMobile.current) BasicText("Answer ↓", style = ppmText(11.5f, FontWeight.Medium).copy(color = tokens.warning.color))
    }
}

/** A wake turn answered `[no reply]`, folded to one muted line (`WakeTurnLine`). */
@Composable
fun WakeTurnLine(text: String) {
    val tokens = LocalPpmTokens.current
    Row(Modifier.padding(horizontal = 4.dp).testTag("assistant-wake-turn"), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        PpmIcon(ProductIcon.Bot, 14.dp, tokens.text3.color)
        BasicText(text, style = ppmText(12f).copy(color = tokens.text3.color))
    }
}

/** A card in the stream as it should show: whole while it waits, folded once answered. */
@Composable
fun StreamCard(model: AppModel, card: AssistantCard) {
    if (isAnsweredDecision(card)) AnsweredCardFold(model, card) else AssistantCardView(model, card)
}
