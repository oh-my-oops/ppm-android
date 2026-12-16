package dev.ohmyoops.ppm.app.ui.learning

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.learning
import dev.ohmyoops.ppm.app.ui.PpmSwitch
import dev.ohmyoops.ppm.app.ui.SelectField
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.app.ui.tasks.Pill
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.learnItems
import dev.ohmyoops.ppm.client.learnRuns
import dev.ohmyoops.ppm.client.putLearnSettings
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.protocol.RunOutcome
import dev.ohmyoops.ppm.state.describeRunOutcome
import dev.ohmyoops.ppm.state.describeTotals
import dev.ohmyoops.ppm.state.lessonLists
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * The Learning window (`learning-app.tsx`, ppm/154): Runs (how chats have gone over 7 or 30 days, per
 * project or all, and the rough and failed runs, each opening its chat), Proposals, Learned, Changes
 * and Settings. A window on a tablet, the Learning area on a phone, in one column.
 */

private enum class LearningTab(val label: String) { RUNS("Runs"), PROPOSALS("Proposals"), LEARNED("Learned"), CHANGES("Changes"), SETTINGS("Settings") }

/** What a read answered, its error, and a way to read it again; read again on every `learn:*` event too. */
internal class Loaded<T> {
    var value by mutableStateOf<T?>(null)
    var error by mutableStateOf<String?>(null)
    var tick by mutableIntStateOf(0)
    fun reload() {
        tick++
    }
}

@Composable
internal fun <T> rememberLoaded(model: AppModel, key: Any?, fallback: String, load: suspend (ApiClient) -> T): Loaded<T> {
    val loaded = remember(key) { Loaded<T>() }
    val api = model.api
    val changes = model.learning.changes
    LaunchedEffect(loaded, api, changes, loaded.tick) {
        if (api == null) return@LaunchedEffect
        try {
            loaded.value = load(api)
            loaded.error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loaded.error = e.message?.takeIf { it.isNotBlank() } ?: fallback
        }
    }
    return loaded
}

/** Today's time, else the day (`when`). */
internal fun learnWhen(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val at = Instant.ofEpochMilli(ms).atZone(zone)
    return if (at.toLocalDate() == LocalDate.now(zone)) at.format(DateTimeFormatter.ofPattern("HH:mm"))
    else at.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault()))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LearningApp(model: AppModel, modifier: Modifier = Modifier, phone: Boolean = LocalPpmMobile.current) {
    val tokens = LocalPpmTokens.current
    val learning = model.learning
    LaunchedEffect(model.events) { learning.bindEvents(model.events) }
    var project by remember { mutableStateOf(learning.project) }
    LaunchedEffect(learning.projectStamp) { if (learning.projectStamp > 0) project = learning.project }
    var days by rememberSaveable { mutableIntStateOf(7) }
    var tab by rememberSaveable { mutableStateOf(LearningTab.RUNS) }
    val runs = rememberLoaded(model, project to days, "Could not load the runs.") { it.learnRuns(project, days) }
    val lessons = rememberLoaded(model, project, "Could not load the lessons.") { it.learnItems(project) }
    val lists = lessonLists(lessons.value?.items.orEmpty())
    val data = runs.value

    Column(modifier.fillMaxSize().background(tokens.bgSolid.color).testTag("learning-app")) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 8.dp)) {
            for (t in LearningTab.entries) {
                val on = tab == t
                Column(
                    Modifier.heightIn(min = if (phone) 40.dp else 30.dp).ppmClickable(onClickLabel = t.label) { tab = t }
                        .testTag("learning-tab-" + t.name.lowercase()),
                    verticalArrangement = Arrangement.Bottom,
                ) {
                    Row(Modifier.padding(horizontal = if (phone) 12.dp else 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        T(t.label, 12f, if (on) tokens.text.color else tokens.text2.color)
                        if (t == LearningTab.PROPOSALS && lists.proposals.isNotEmpty()) {
                            Box(Modifier.padding(start = 4.dp).clip(RoundedCornerShape(50)).background(tokens.accentWash.color).padding(horizontal = 6.dp)) {
                                T("${lists.proposals.size}", 10.5f, tokens.accent.color)
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(2.dp).background(if (on) tokens.accent.color else Color.Transparent))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
        val projects = (data?.projects.orEmpty() + listOfNotNull(project)).distinct().sorted()
        FlowRow(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            SelectField(
                value = project ?: "",
                options = listOf(SelectOption("", "All projects")) + projects.map { SelectOption(it, it) },
                onValueChange = { project = it.ifEmpty { null } },
                modifier = Modifier.width(if (phone) 180.dp else 200.dp).testTag("learning-project"),
                height = if (phone) 40.dp else 30.dp,
            )
            if (tab == LearningTab.RUNS) {
                for (d in listOf(7, 30)) Pill("$d days", days == d, Modifier.testTag("learning-days-$d")) { days = d }
                if (!phone) Spacer(Modifier.weight(1f))
                Row(
                    if (phone) Modifier.fillMaxWidth() else Modifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    T("Grade each run", 12f, tokens.text2.color, modifier = if (phone) Modifier.weight(1f) else Modifier)
                    Box(Modifier.testTag("learning-scorecard-switch")) {
                        PpmSwitch(checked = data?.enabled ?: true, onCheckedChange = { on ->
                            learning.run("Could not save the setting.", { it.putLearnSettings(mapOf("scorecard" to JsonPrimitive(on))) }) { runs.reload() }
                        })
                    }
                }
            }
        }

        if (tab == LearningTab.RUNS) {
            val t = data?.totals
            if (data != null && t != null) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp).testTag("learning-totals"),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row {
                        T("${t.runs}", 11.5f, tokens.text.color, weight = FontWeight.SemiBold)
                        T(if (t.runs == 1) " run" else " runs", 11.5f, tokens.text2.color)
                    }
                    for (part in describeTotals(data)) T(part, 11.5f, tokens.text2.color, maxLines = 3)
                }
            }
            if (data != null && !data.enabled) {
                T("Grading is off: new runs are not recorded. Older runs stay until they are 180 days old.", 12f, tokens.text3.color, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp), maxLines = 3)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                when {
                    runs.error != null && data == null -> Centered(runs.error.orEmpty(), tokens.error.color)
                    data == null -> Centered("Loading…", tokens.text3.color)
                    data.runs.isEmpty() -> EmptyNote(
                        ProductIcon.Gauge,
                        if (t != null && t.runs > 0) "No rough or failed runs in this period." else "No runs graded yet. Each chat turn is graded when it ends.",
                    )
                    else -> {
                        SectionHeader("Rough and failed · ${data.runs.size}")
                        for (r in data.runs) RunRow(model, r, showProject = project == null, phone = phone)
                    }
                }
            }
        } else {
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            val view = lessons.value
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                when {
                    lessons.error != null && view == null -> Centered(lessons.error.orEmpty(), tokens.error.color)
                    view == null -> Centered("Loading…", tokens.text3.color)
                    tab == LearningTab.PROPOSALS -> ProposalsList(model, lists.proposals, project == null, phone) { lessons.reload() }
                    tab == LearningTab.LEARNED -> {
                        UnusedOffers(model, project, project == null) { lessons.reload() }
                        LearnedList(model, lists.learned, lists.removed, project == null, phone) { lessons.reload() }
                    }
                    tab == LearningTab.CHANGES -> ChangesList(model, project, project == null, phone) { lessons.reload() }
                    else -> LearningSettings(model, view) { lessons.reload() }
                }
            }
        }
    }
}

@Composable
private fun RunRow(model: AppModel, r: RunOutcome, showProject: Boolean, phone: Boolean) {
    val tokens = LocalPpmTokens.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (phone) 56.dp else 0.dp)
            .ppmClickable(onClickLabel = "Open chat") { model.learning.openRun(r) }
            .padding(horizontal = 12.dp, vertical = if (phone) 10.dp else 8.dp)
            .testTag("learning-run-" + r.grade),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.Gauge, 14.dp, if (r.grade == "failed") tokens.error.color else tokens.warning.color, Modifier.padding(top = 2.dp))
        Column(Modifier.weight(1f)) {
            T(r.title?.takeIf { it.isNotEmpty() } ?: "Untitled chat", 13f, tokens.text.color)
            T(describeRunOutcome(r), 12f, tokens.text2.color)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (showProject) T(r.project, 11f, tokens.text3.color)
            T(learnWhen(r.endedAt), 11f, tokens.text3.color)
        }
    }
    RowDivider()
}

@Composable
internal fun RowDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalPpmTokens.current.borderSoft.color))
}

@Composable
internal fun SectionHeader(text: String, modifier: Modifier = Modifier) {
    T(text.uppercase(), 10.5f, LocalPpmTokens.current.text3.color, modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp), weight = FontWeight.SemiBold)
}

@Composable
internal fun Centered(text: String, color: Color) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { T(text, 12f, color, maxLines = 4) }
}

@Composable
internal fun EmptyNote(icon: ProductIcon, text: String) {
    val tokens = LocalPpmTokens.current
    Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PpmIcon(icon, 32.dp, tokens.text3.opacity(0.5).color)
        T(text, 12f, tokens.text3.color, maxLines = 4)
    }
}

/** A small bordered button (`BUTTON`), or the lit one (`PRIMARY`); dimmed and dead while not [enabled]. */
@Composable
internal fun LearnButton(label: String, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(4.dp)
    val phone = LocalPpmMobile.current
    Box(
        modifier.heightIn(min = if (phone) 36.dp else 24.dp).clip(shape)
            .border(1.dp, if (primary) tokens.accent.color else tokens.border.color, shape)
            .background(if (primary) tokens.accentWash.color else Color.Transparent)
            .then(if (enabled) Modifier.ppmClickable(shape = shape, onClickLabel = label, onClick = onClick) else Modifier)
            .padding(horizontal = if (phone) 12.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        T(label, 12f, (if (primary) tokens.text else tokens.text2).opacity(if (enabled) 1.0 else 0.5).color)
    }
}
