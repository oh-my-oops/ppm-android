package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.orgRules
import dev.ohmyoops.ppm.app.rulesChange
import dev.ohmyoops.ppm.app.ui.settings.assistant.AssistantSettingsTab
import dev.ohmyoops.ppm.client.OrgRuleScope
import dev.ohmyoops.ppm.client.rulesChangeReview
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.LoadedRulesChange
import dev.ohmyoops.ppm.protocol.RulesChangeReview
import dev.ohmyoops.ppm.protocol.RulesLine
import dev.ohmyoops.ppm.state.org.OrgRulesRequest
import kotlinx.coroutines.CancellationException

/*
 * A held rules change read whole (`rules-change-review.tsx`, `rules-change-line.tsx`,
 * `rules-change-viewer.tsx`): a card whose stored copy is not the whole change reads it from its layer
 * (`GET /api/assistant/cards/<id>/rules-change`) and shows it in place with Approve; when even that
 * cannot be shown, its button opens the screen where the change is decided. The `/rules-change/<id>`
 * link of a Telegram card opens the same card over the app.
 */

/**
 * One line of a change as a review shows it: a tinted row with the mark in its own coloured gutter and
 * the rule's text in the ordinary colour, so a rule that starts with "- " never reads as removed.
 */
@Composable
fun ChangeLine(line: RulesLine) {
    val tokens = LocalPpmTokens.current
    val tone = if (line.add) tokens.success else tokens.error
    Row(
        Modifier.fillMaxWidth().background(tone.opacity(0.1).color).padding(horizontal = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = (if (line.add) "Added: " else "Removed: ") + line.line }
            .testTag(if (line.add) "rules-diff-add" else "rules-diff-remove"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(
            if (line.add) "+" else "−",
            Modifier.width(12.dp),
            style = ppmText(12f, FontWeight.SemiBold, kind = FontKind.MONO).copy(color = tone.color, textAlign = TextAlign.Center),
        )
        BasicText(
            line.line,
            Modifier.weight(1f),
            style = ppmText(12f, kind = FontKind.MONO).copy(
                color = tokens.text.color,
                textDecoration = if (line.add) null else TextDecoration.LineThrough,
            ),
        )
    }
}

/** A change's lines in a bordered box that scrolls past [maxHeight] (`Lines` / the review's `pre`). */
@Composable
fun ChangeLines(lines: List<RulesLine>, maxHeight: Dp = 192.dp, modifier: Modifier = Modifier) {
    if (lines.isEmpty()) return
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier.fillMaxWidth().heightIn(max = maxHeight).background(tokens.panel2.color, shape).cssBorder(tokens.border.color, shape)
            .verticalScroll(rememberScrollState()).padding(vertical = 4.dp)
            .testTag("rules-card-diff"),
    ) {
        for (line in lines) ChangeLine(line)
    }
}

/** A card's held change as read from its layer: loading, the change, or the error that stopped it (`useRulesChangeReview`). */
@Stable
class RulesChangeReviewState internal constructor(private val cardId: String?) {
    var data by mutableStateOf<LoadedRulesChange?>(null)
        internal set
    var error by mutableStateOf<String?>(null)
        internal set
    internal var round by mutableIntStateOf(0)

    /** The loaded change, only when it is this card's: a slow answer for another card never lands here. */
    val current: LoadedRulesChange? get() = data?.takeIf { it.card.id == cardId }
    val loading: Boolean get() = cardId != null && current == null && error == null

    fun reload() {
        round += 1
    }
}

/** Loads [cardId]'s held change while it is set; [initial] skips the first request (the viewer already has it). */
@Composable
fun rememberRulesChangeReview(model: AppModel, cardId: String?, initial: LoadedRulesChange? = null): RulesChangeReviewState {
    val state = remember(cardId) { RulesChangeReviewState(cardId).also { s -> if (initial?.card?.id == cardId) s.data = initial } }
    LaunchedEffect(cardId, state.round) {
        if (cardId == null) return@LaunchedEffect
        if (state.round == 0 && initial != null && initial.card.id == cardId) return@LaunchedEffect
        val api = model.api ?: return@LaunchedEffect
        state.error = null
        try {
            state.data = api.rulesChangeReview(cardId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.error = e.message ?: e.toString()
        }
    }
    return state
}

/** Every line the change adds and removes, in file order; or the whole proposed text when it cannot be compared. */
@Composable
fun RulesChangeFull(change: RulesChangeReview) {
    val tokens = LocalPpmTokens.current
    val note = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color)
    Column(Modifier.fillMaxWidth().testTag("rules-change-full"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val changes = change.changes
        if (changes != null) {
            val n = changes.size
            BasicText("The whole change: $n line${if (n == 1) "" else "s"}, in file order.", Modifier.testTag("rules-change-count"), style = note)
            ChangeLines(changes, maxHeight = 320.dp)
        } else {
            BasicText("Too large to compare line by line. Approve replaces the rules in force with this whole file:", style = note)
            val shape = RoundedCornerShape(8.dp)
            Column(
                Modifier.fillMaxWidth().heightIn(max = 320.dp).background(tokens.panel2.color, shape).cssBorder(tokens.border.color, shape)
                    .verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp).testTag("rules-change-proposed"),
            ) {
                BasicText(change.proposed.orEmpty(), style = ppmText(12f, kind = FontKind.MONO).copy(color = tokens.text.color))
            }
        }
        if (change.hiddenCharacters) {
            BasicText(
                "⟨U+…⟩ marks a character that draws nothing. Approve puts the lines in force as they are written, with those characters.",
                Modifier.testTag("rules-change-hidden-characters"),
                style = ppmText(12f, lineHeight = 16f).copy(color = tokens.warning.color),
            )
        }
    }
}

/** Where the change is decided when the card cannot show it whole: the button's words. */
fun rulesChangeScreenLabel(card: AssistantCard): String = if (card.payload.rulesScope != null) "Open in Rules" else "Open in Settings"

/**
 * Opens the screen where [card]'s change is decided: a layer of the agent org chart on the Rules
 * screen, with its held change open; a managed project's own change in Settings → PPM Assistant →
 * Manager chats, with that project's rules dialog open.
 */
fun openRulesChangeScreen(model: AppModel, card: AssistantCard) {
    val scope = card.payload.rulesScope
    if (scope != null) {
        val layer = OrgRuleScope(scope.kind, scope.id)
        model.orgRules.open(
            if (scope.kind == "self") OrgRulesRequest(sessionId = scope.id, layer = layer)
            else OrgRulesRequest(project = card.projectName, layer = layer),
        )
        return
    }
    card.projectName?.let { AssistantSettingsTab.rulesProject = it }
    AssistantSettingsTab.tab = "managers"
    model.openSettings("assistant")
}

/** The `/rules-change/<id>` card over the app: a centred dialog on a tablet, a bottom sheet on a phone. */
@Composable
fun RulesChangeViewerHost(model: AppModel) {
    val id = model.rulesChange.openId ?: return
    AssistantSheet(title = "Rules change", onDismiss = { model.rulesChange.close() }, modifier = Modifier.testTag("rules-change-viewer")) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp)) {
            RulesChangeViewerBody(model, id)
        }
    }
}

@Composable
private fun RulesChangeViewerBody(model: AppModel, cardId: String) {
    val tokens = LocalPpmTokens.current
    val review = rememberRulesChangeReview(model, cardId)
    val loaded = review.current
    val error = review.error
    when {
        error != null -> BasicText(
            "Could not open the change: $error",
            Modifier.testTag("rules-change-viewer-error"),
            style = ppmText(14f).copy(color = tokens.error.color),
        )
        loaded == null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PpmIcon(ProductIcon.Loader2, 14.dp, tokens.text3.color, spinning = true)
            BasicText("Loading the change…", style = ppmText(14f).copy(color = tokens.text3.color))
        }
        // After a decision the card is read again, so it shows who decided and the change is gone.
        else -> androidx.compose.runtime.key(loaded.card.id) {
            RulesChangeCard(model, loaded.card, initialReview = loaded, onDecided = review::reload)
        }
    }
}
