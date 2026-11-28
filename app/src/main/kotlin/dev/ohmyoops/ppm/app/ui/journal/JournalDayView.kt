package dev.ohmyoops.ppm.app.ui.journal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.journal
import dev.ohmyoops.ppm.app.ui.PpmTextField
import dev.ohmyoops.ppm.chat.LocalAppLinkHandler
import dev.ohmyoops.ppm.chat.MarkdownStyle
import dev.ohmyoops.ppm.chat.MarkdownView
import dev.ohmyoops.ppm.client.JournalHistoryItem
import dev.ohmyoops.ppm.client.JournalPage
import dev.ohmyoops.ppm.client.StaleJournalException
import dev.ohmyoops.ppm.client.journalDay
import dev.ohmyoops.ppm.client.journalHistory
import dev.ohmyoops.ppm.client.saveJournalPage
import dev.ohmyoops.ppm.client.undoJournalChange
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.journal.JOURNAL_ALL
import dev.ohmyoops.ppm.state.journal.journalChangeKindLabel
import dev.ohmyoops.ppm.state.journal.journalChangeTime
import dev.ohmyoops.ppm.state.journal.journalDayTitle
import dev.ohmyoops.ppm.state.journal.shiftJournalDay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** "Updated 14:05 by Claude", or null when the page names no writer. */
internal fun journalUpdatedLine(page: JournalPage?): String? {
    val at = page?.updatedAt ?: return null
    val by = page.updatedBy ?: return null
    return "Updated ${journalChangeTime(at)} by ${by.label.ifEmpty { "someone" }}"
}

/**
 * One day of a journal (`journal-day-view.tsx`). A project's journal shows its page; All projects
 * shows the cross-project summary, then each project's page of that day with a way into that
 * project's journal. The page of the journal being looked at can be edited as Markdown: the save
 * names the revision it read, so a chat line or the daily summary landing meanwhile is never
 * overwritten unseen — the edit is kept and the user chooses. History lists every change with Undo.
 * [onBack] (a phone) goes back to the list of days, and replaces the previous and next buttons.
 */
@Composable
internal fun JournalDayView(
    model: AppModel,
    journal: String,
    day: String,
    today: String?,
    onDay: (String) -> Unit,
    onBack: (() -> Unit)?,
    onEditing: (Boolean) -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val state = rememberJournalDay(model, journal, day)
    val data = state.data
    val all = journal == JOURNAL_ALL
    val page = if (all) data?.summary else data?.page
    val scope = rememberCoroutineScope()
    // A new day starts out of edit mode.
    var editing by remember(journal, day) { mutableStateOf(false) }
    val draft = remember(journal, day) { TextFieldState() }
    // The revision the draft was started from: the page re-reads on every `journal:changed` while
    // the user types, so saving at the page's own revision would silently write over a chat's line.
    var base by remember(journal, day) { mutableIntStateOf(0) }
    var stale by remember(journal, day) { mutableStateOf<Int?>(null) }
    var saving by remember(journal, day) { mutableStateOf(false) }
    var showHistory by remember(journal, day) { mutableStateOf(false) }
    LaunchedEffect(editing) { onEditing(editing) }

    fun fail(e: Exception) = model.toast(ErrorToastMessage(errorOf(e)))

    fun startEditing() {
        showHistory = false
        base = page?.revision ?: 0
        draft.setTextAndPlaceCursorAtEnd(page?.body.orEmpty())
        editing = true
    }

    fun cancel() {
        editing = false
        stale = null
    }

    fun loadNewer() {
        val api = model.api ?: return
        scope.launch {
            try {
                val fresh = api.journalDay(journal, day)
                val p = if (all) fresh.summary else fresh.page
                base = p?.revision ?: 0
                draft.setTextAndPlaceCursorAtEnd(p?.body.orEmpty())
                stale = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun save(revision: Int) {
        val api = model.api ?: return
        if (!editing) return
        saving = true
        scope.launch {
            try {
                api.saveJournalPage(journal, day, draft.text.toString(), revision)
                editing = false
                stale = null
                state.load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: StaleJournalException) {
                stale = e.revision ?: page?.revision ?: 0
            } catch (e: Exception) {
                fail(e)
            } finally {
                saving = false
            }
        }
    }

    val canGoNext = today == null || day < today
    val empty = page?.body?.isBlank() != false && !(all && !data?.pages.isNullOrEmpty())

    Column(Modifier.fillMaxSize().testTag("journal-day-view:$day")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (mobile) 8.dp else 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            onBack?.let { JournalIconButton(ProductIcon.ChevronLeft, "Back to days", "journal-back", onClick = it) }
            Column(Modifier.weight(1f)) {
                BasicText(
                    journalDayTitle(day),
                    style = ppmText(14f, FontWeight.SemiBold, lineHeight = 19f).copy(color = tokens.text.color),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("journal-day-title"),
                )
                BasicText(
                    (if (all) "All projects" else journal) + (journalUpdatedLine(page)?.let { " · $it" } ?: ""),
                    style = ppmText(11.5f, lineHeight = 15f).copy(color = tokens.text3.color),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("journal-day-sub"),
                )
            }
            if (onBack == null) {
                JournalIconButton(ProductIcon.ChevronLeft, "Previous day", "journal-prev", enabled = !editing) { onDay(shiftJournalDay(day, -1)) }
                JournalIconButton(ProductIcon.ChevronRight, "Next day", "journal-next", enabled = !editing && canGoNext) { onDay(shiftJournalDay(day, 1)) }
            }
            if (!editing) {
                JournalButton("History", ProductIcon.History, JournalButtonStyle.GHOST, "journal-history-toggle", enabled = (page?.revision ?: 0) > 0, pressed = showHistory) {
                    showHistory = !showHistory
                }
                JournalButton(if (page?.body?.isNotBlank() == true) "Edit" else "Write", ProductIcon.Pencil, JournalButtonStyle.OUTLINE, "journal-edit", enabled = data != null) {
                    startEditing()
                }
            } else {
                JournalButton("Cancel", ProductIcon.X, JournalButtonStyle.GHOST, "journal-cancel", enabled = !saving) { cancel() }
                JournalButton("Save", if (saving) ProductIcon.Loader2 else ProductIcon.Save, JournalButtonStyle.PRIMARY, "journal-save", enabled = !saving && stale == null, spinning = saving) {
                    save(base)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            Column(
                Modifier.fillMaxSize().then(if (editing) Modifier else Modifier.verticalScroll(rememberScrollState()))
                    .padding(horizontal = if (mobile) 12.dp else 16.dp, vertical = 12.dp),
            ) {
                state.error?.let { JournalError(it, "journal-day-error") }
                if (data == null && state.loading) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        PpmIcon(ProductIcon.Loader2, 20.dp, tokens.text3.color, spinning = true)
                    }
                }
                if (editing) {
                    stale?.let { theirs -> StaleBanner(onLoadNewer = ::loadNewer, onSaveMine = { save(theirs) }) }
                    PpmTextField(
                        draft,
                        placeholder = "",
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .heightIn(min = 240.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .cssBorder(tokens.border.color, RoundedCornerShape(6.dp))
                            .padding(12.dp)
                            .testTag("journal-editor"),
                        style = ppmText(13f, kind = FontKind.MONO, lineHeight = 21f),
                        lineLimits = TextFieldLineLimits.MultiLine(),
                    )
                    BasicText(
                        "Markdown. The Summary and Log sections are rewritten by PPM; anything else is yours.",
                        style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color),
                        modifier = Modifier.padding(top = 8.dp).testTag("journal-editor-hint"),
                    )
                } else if (data != null) {
                    if (empty) JournalNote("Nothing written for this day yet.", "journal-day-empty", Modifier.padding(vertical = 24.dp), center = true)
                    page?.body?.takeIf { it.isNotBlank() }?.let { JournalPageBody(model, it, "journal-body") }
                    if (all) {
                        data.pages.orEmpty().forEach { p ->
                            Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(1.dp).background(tokens.border.color))
                            Row(
                                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                BasicText(
                                    p.project,
                                    style = ppmText(13.5f, FontWeight.SemiBold, lineHeight = 18f).copy(color = tokens.text.color),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                JournalButton("Open", ProductIcon.ExternalLink, JournalButtonStyle.GHOST, "journal-open-project:${p.project}") {
                                    model.journal.open(p.project, day)
                                }
                            }
                            JournalPageBody(model, p.body, "journal-project-body:${p.project}")
                        }
                    }
                }
            }
            val revision = page?.revision ?: 0
            if (showHistory && !editing && revision > 0) {
                val panel = Modifier.background(tokens.panel.color).testTag("journal-history-panel")
                Row(Modifier.fillMaxSize()) {
                    if (!mobile) Box(Modifier.weight(1f))
                    if (!mobile) Box(Modifier.width(1.dp).fillMaxHeight().background(tokens.border.color))
                    Column(if (mobile) panel.fillMaxSize() else panel.width(288.dp).fillMaxHeight()) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            JournalMonthHeading("History", Modifier.weight(1f))
                            JournalIconButton(ProductIcon.X, "Close history", "journal-history-close", size = if (mobile) 44.dp else 24.dp) { showHistory = false }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
                        JournalHistory(model, journal, day, revision)
                    }
                }
            }
        }
    }
}

/** "This page changed while you were editing…": load theirs, or save mine over it. */
@Composable
private fun StaleBanner(onLoadNewer: () -> Unit, onSaveMine: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(shape)
            .background(tokens.warning.opacity(0.10).color, shape)
            .cssBorder(tokens.warning.opacity(0.40).color, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("journal-stale"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BasicText(
            "This page changed while you were editing (a chat or the daily summary wrote to it). Your text is still here.",
            style = ppmText(12.5f, lineHeight = 17f).copy(color = tokens.text.color),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            JournalButton("Load the newer page", null, JournalButtonStyle.OUTLINE, "journal-stale-load", onClick = onLoadNewer)
            JournalButton("Save mine over it", null, JournalButtonStyle.GHOST, "journal-stale-overwrite", onClick = onSaveMine)
        }
    }
}

/**
 * A page drawn as Markdown (`journal-page-body.tsx`). Its text was written by the user, by chats and
 * by the daily summary, so it is drawn as a card's text is (no raw HTML); the chat links PPM puts
 * in each line open the chat here.
 */
@Composable
internal fun JournalPageBody(model: AppModel, body: String, testTag: String) {
    val journal = model.journal
    val handler = remember(journal) { { href: String -> journal.openChatLink(href) } }
    CompositionLocalProvider(LocalAppLinkHandler provides handler) {
        MarkdownView(body, Modifier.fillMaxWidth().testTag(testTag), style = MarkdownStyle.chat, rawHtml = false)
    }
}

/**
 * A page's changes, newest first (`journal-history.tsx`): who made each one (you, a chat, the daily
 * summary) and what kind, with Undo, which puts the page back as it was before that change. An
 * undo is a change of its own, so it shows here and can be undone too.
 */
@Composable
internal fun JournalHistory(model: AppModel, project: String, day: String, revision: Int) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    var items by remember(project, day) { mutableStateOf<List<JournalHistoryItem>?>(null) }
    var busy by remember(project, day) { mutableStateOf<Long?>(null) }
    var reads by remember { mutableIntStateOf(0) }

    // The page's revision moves with every change, wherever it came from: re-read then.
    LaunchedEffect(project, day, revision, reads) {
        val api = model.api ?: return@LaunchedEffect
        try {
            items = api.journalHistory(project, day)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            model.toast(ErrorToastMessage(errorOf(e)))
        }
    }

    fun undo(item: JournalHistoryItem) {
        val api = model.api ?: return
        busy = item.id
        scope.launch {
            try {
                api.undoJournalChange(item.id)
                model.toast(ErrorToastMessage("Change undone", kind = ErrorToastMessage.Kind.SUCCESS))
                reads++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage(errorOf(e)))
            } finally {
                busy = null
            }
        }
    }

    val list = items
    when {
        list == null -> Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
            PpmIcon(ProductIcon.Loader2, 16.dp, tokens.text3.color, spinning = true)
        }
        list.isEmpty() -> JournalNote("No changes yet.", "journal-history-empty", Modifier.padding(12.dp))
        else -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("journal-history")) {
            list.forEachIndexed { i, item ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).testTag("journal-change:${item.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(
                            buildHistoryLabel(item),
                            style = ppmText(12.5f, lineHeight = 17f).copy(color = tokens.text2.color),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        BasicText(
                            journalChangeTime(item.at) + if (item.undoneBy != null) " · undone" else "",
                            style = ppmText(11.5f, lineHeight = 15f).copy(color = tokens.text3.color),
                        )
                    }
                    if (item.undoneBy == null) {
                        JournalButton(
                            "Undo",
                            if (busy == item.id) ProductIcon.Loader2 else ProductIcon.Undo2,
                            JournalButtonStyle.GHOST,
                            "journal-undo:${item.id}",
                            enabled = busy == null,
                            spinning = busy == item.id,
                            description = "Put the page back as it was before this change",
                        ) { undo(item) }
                    }
                }
            }
        }
    }
}

/** "Claude · Added a line", the actor in medium weight. */
@Composable
private fun buildHistoryLabel(item: JournalHistoryItem): androidx.compose.ui.text.AnnotatedString {
    val tokens = LocalPpmTokens.current
    return androidx.compose.ui.text.buildAnnotatedString {
        pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Medium, color = tokens.text.color))
        append(item.actor.label.ifEmpty { "Someone" })
        pop()
        append(" · " + journalChangeKindLabel(item.kind))
    }
}
