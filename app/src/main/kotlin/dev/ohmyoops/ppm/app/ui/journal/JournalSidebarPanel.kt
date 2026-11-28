package dev.ohmyoops.ppm.app.ui.journal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.journal
import dev.ohmyoops.ppm.client.JournalDayEntry
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.journal.JOURNAL_ALL
import dev.ohmyoops.ppm.state.journal.journalDayLabel
import dev.ohmyoops.ppm.state.journal.journalMonthOf
import dev.ohmyoops.ppm.state.journal.journalMonthTitle

private const val RECENT_DAYS = 30

/**
 * The Journal section of the sidebar, on a tablet and as the phone's Journal area
 * (`journal-sidebar-panel.tsx`): this project's journal or every project's, its most recent days
 * (today first, even before it has a page), and a tap on a day opening the journal tab on that day.
 */
@Composable
fun JournalSidebarPanel(model: AppModel, onNavigate: (() -> Unit)? = null) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val context = LocalContext.current
    val journalState = model.journal
    remember(journalState) { journalState.attachPrefs(PrefsStore(context)) }
    val activeProject = model.selectedProject
    val journal = journalState.sidebarJournal(activeProject)
    LaunchedEffect(model.api) { journalState.ensureToday() }
    val today = journalState.today
    val state = rememberJournalDays(model, journal, RECENT_DAYS)
    val days = state.withToday(today)

    fun open(day: String? = null) {
        journalState.open(journal, day)
        onNavigate?.invoke()
    }

    Column(Modifier.fillMaxSize().testTag("journal-sidebar")) {
        Row(
            Modifier.fillMaxWidth().height(if (mobile) 48.dp else 36.dp).padding(start = if (mobile) 16.dp else 12.dp, end = if (mobile) 4.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            PpmIcon(ProductIcon.BookOpen, 14.dp, tokens.text2.color)
            BasicText(
                if (mobile) "Journal" else "JOURNAL",
                style = if (mobile) {
                    ppmText(16f, FontWeight.SemiBold, lineHeight = 22f).copy(color = tokens.text.color)
                } else {
                    ppmText(11f, FontWeight.SemiBold, lineHeight = 14f).copy(color = tokens.text2.color, letterSpacing = 0.5.sp)
                },
                modifier = Modifier.weight(1f),
            )
            JournalIconButton(ProductIcon.ExternalLink, "Open journal", "journal-sidebar-open") { open() }
        }
        ScopeTabs(
            projectLabel = activeProject ?: "This project",
            projectEnabled = activeProject != null,
            all = journal == JOURNAL_ALL,
            onPick = journalState::pickScope,
        )
        state.error?.let { JournalError(it, "journal-sidebar-error", Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) }
        if (state.error == null && !state.loading && days.isEmpty()) {
            JournalNote(
                "No pages yet. Chats add lines as they work, and a summary is written each evening.",
                "journal-sidebar-empty",
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 8.dp)) {
            itemsIndexed(days, key = { _, d -> d.day }) { i, d ->
                val newMonth = i > 0 && journalMonthOf(days[i - 1].day) != journalMonthOf(d.day)
                if (newMonth) {
                    JournalMonthHeading(
                        journalMonthTitle(journalMonthOf(d.day)),
                        Modifier.padding(start = if (mobile) 16.dp else 12.dp, end = 12.dp, top = 8.dp, bottom = 2.dp),
                    )
                }
                DayRow(d, today, selected = false, tag = "journal-sidebar-day:${d.day}") { open(d.day) }
            }
        }
    }
}

/** This project's journal or all projects' (the web's pill tabs). */
@Composable
private fun ScopeTabs(projectLabel: String, projectEnabled: Boolean, all: Boolean, onPick: (String) -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val outer = RoundedCornerShape(50)
    Row(
        Modifier
            .padding(start = if (mobile) 16.dp else 12.dp, end = if (mobile) 16.dp else 12.dp, bottom = 8.dp)
            .fillMaxWidth()
            .clip(outer)
            .background(tokens.panel2.color, outer)
            .padding(2.dp)
            .testTag("journal-scope"),
    ) {
        for ((value, label) in listOf("project" to projectLabel, "all" to "All projects")) {
            val on = (value == "all") == all
            val enabled = value != "project" || projectEnabled
            val shape = RoundedCornerShape(50)
            Box(
                Modifier
                    .weight(1f)
                    .height(if (mobile) 26.dp else 28.dp)
                    .alpha(if (enabled) 1f else 0.4f)
                    .clip(shape)
                    .background(if (on) tokens.panel.color else Color.Transparent, shape)
                    .ppmClickable(enabled = enabled, shape = shape, role = Role.Tab, onClickLabel = label) { onPick(value) }
                    .semantics { selected = on }
                    .testTag("journal-scope:$value"),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    label,
                    style = ppmText(11.5f, if (on) FontWeight.Medium else FontWeight.Normal, lineHeight = 15f)
                        .copy(color = if (on) tokens.text.color else tokens.text2.color, textAlign = TextAlign.Center),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
            }
        }
    }
}

/** One day of a list: "Today" / "Yesterday" / "Thu 27", then the projects that wrote that day (or the date). */
@Composable
internal fun DayRow(d: JournalDayEntry, today: String?, selected: Boolean, tag: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) tokens.surfaceHover.color else Color.Transparent)
            .ppmClickable(role = Role.Button, onClickLabel = journalDayLabel(d.day, today), onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = if (mobile) 16.dp else 12.dp, vertical = if (mobile) 10.dp else 6.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val isToday = d.day == today
        BasicText(
            journalDayLabel(d.day, today),
            style = ppmText(13f, if (isToday || selected) FontWeight.Medium else FontWeight.Normal, lineHeight = 18f)
                .copy(color = if (isToday) tokens.accent.color else tokens.text.color),
            maxLines = 1,
        )
        BasicText(
            d.projects?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: d.day,
            style = ppmText(11.5f, lineHeight = 15f).copy(color = tokens.text3.color, textAlign = TextAlign.End),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}
