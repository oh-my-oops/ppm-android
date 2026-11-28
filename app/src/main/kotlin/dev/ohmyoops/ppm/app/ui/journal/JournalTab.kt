package dev.ohmyoops.ppm.app.ui.journal

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.journal
import dev.ohmyoops.ppm.app.ui.NativeSelect
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.client.JournalDayEntry
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.state.journal.groupJournalByMonth
import dev.ohmyoops.ppm.state.journal.journalMonthTitle
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.coroutines.launch

/**
 * The journal tab (`journal-tab.tsx`): a project's journal (or All projects'), its days on the left
 * and the chosen day's page on the right. On a phone the list fills the screen and a day opens full
 * screen with a way back. A caller that opens the tab on a day (the sidebar, a tool card) leaves
 * that day in [dev.ohmyoops.ppm.app.AppJournal.requested], which the tab takes whether it was just
 * opened or already open.
 */
@Composable
fun JournalTabBody(model: AppModel, tab: WorkspaceTab) {
    val journal = tab.metadata["journalProject"].string
    val mobile = LocalPpmMobile.current
    val tokens = LocalPpmTokens.current
    if (journal == null) {
        JournalNote("This tab does not name a journal.", "journal-tab-unnamed", Modifier.padding(16.dp))
        return
    }
    val journalState = model.journal
    LaunchedEffect(model.api) { journalState.ensureToday() }
    val today = journalState.today
    val days = rememberJournalDays(model, journal)
    val requested = journalState.requested[journal]
    var selected by rememberSaveable(journal) { mutableStateOf<String?>(null) }
    var editing by remember(journal) { mutableStateOf(false) }

    // A day asked for from outside wins, then today (a tablet opens on a page; a phone on the list).
    LaunchedEffect(journal, requested) {
        if (requested != null) selected = journalState.take(journal)
    }
    LaunchedEffect(mobile, selected, today) {
        if (!mobile && selected == null && today != null) selected = today
    }

    fun pick(day: String) {
        if (editing) {
            model.toast(ErrorToastMessage("Save or cancel your edit first", kind = ErrorToastMessage.Kind.PLAIN))
            return
        }
        selected = day
    }

    val list: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize()) {
            days.error?.let { JournalError(it, "journal-tab-error", Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
            JournalDayList(
                days = days.withToday(today),
                today = today,
                selected = selected,
                onSelect = ::pick,
                hasOlder = days.nextBefore != null,
                onOlder = days::loadOlder,
            )
        }
    }

    if (mobile) {
        val shown = selected
        BackHandler(enabled = shown != null) { if (editing) pick(shown!!) else selected = null }
        Box(Modifier.fillMaxSize().background(tokens.panel.color).testTag("journal-tab:$journal")) {
            if (shown != null) {
                JournalDayView(
                    model = model,
                    journal = journal,
                    day = shown,
                    today = today,
                    onDay = ::pick,
                    onBack = { if (editing) pick(shown) else selected = null },
                    onEditing = { editing = it },
                )
            } else {
                list()
            }
        }
        return
    }

    Row(Modifier.fillMaxSize().background(tokens.panel.color).testTag("journal-tab:$journal")) {
        Box(Modifier.width(224.dp).fillMaxHeight()) { list() }
        Box(Modifier.width(1.dp).fillMaxHeight().background(tokens.border.color))
        Box(Modifier.weight(1f).fillMaxHeight()) {
            selected?.let { day ->
                JournalDayView(
                    model = model,
                    journal = journal,
                    day = day,
                    today = today,
                    onDay = ::pick,
                    onBack = null,
                    onEditing = { editing = it },
                )
            }
        }
    }
}

/**
 * A journal's days, newest first, grouped by month, with a month jump above them and older days
 * loaded on request (`journal-day-list.tsx`). Today is listed even before it has a page.
 */
@Composable
internal fun JournalDayList(
    days: List<JournalDayEntry>,
    today: String?,
    selected: String?,
    onSelect: (String) -> Unit,
    hasOlder: Boolean,
    onOlder: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val months = remember(days) { groupJournalByMonth(days) { it.day } }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().testTag("journal-days")) {
        if (months.size > 1) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicText("Jump to", style = ppmText(11.5f, lineHeight = 15f).copy(color = tokens.text3.color))
                NativeSelect(
                    value = "",
                    options = listOf(SelectOption("", "Month…")) + months.map { SelectOption(it.first, journalMonthTitle(it.first)) },
                    onChange = { month -> if (month.isNotEmpty()) scope.launch { jumpTo(listState, months, month) } },
                    modifier = Modifier.weight(1f).testTag("journal-jump"),
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(bottom = 8.dp)) {
            for ((month, list) in months) {
                item(key = "m:$month") {
                    JournalMonthHeading(
                        journalMonthTitle(month),
                        Modifier.fillMaxWidth().background(tokens.panel.color).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp).testTag("journal-month:$month"),
                    )
                }
                items(list, key = { it.day }) { d ->
                    DayRow(d, today, selected = d.day == selected, tag = "journal-day:${d.day}") { onSelect(d.day) }
                }
            }
            if (hasOlder) {
                item(key = "older") {
                    Box(Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
                        JournalButton("Older days", null, JournalButtonStyle.GHOST, "journal-older", onClick = onOlder)
                    }
                }
            }
        }
    }
}

/** Scrolls the list to [month]'s heading: each month takes its heading plus one row a day. */
private suspend fun jumpTo(state: LazyListState, months: List<Pair<String, List<JournalDayEntry>>>, month: String) {
    var index = 0
    for ((m, list) in months) {
        if (m == month) {
            state.scrollToItem(index)
            return
        }
        index += 1 + list.size
    }
}
