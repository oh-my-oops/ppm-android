package dev.ohmyoops.ppm.app.ui.journal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.SettingsActionButton
import dev.ohmyoops.ppm.app.ui.SettingsTextInput
import dev.ohmyoops.ppm.app.ui.SettingsToggleRow
import dev.ohmyoops.ppm.client.JournalSettings
import dev.ohmyoops.ppm.client.journalSettings
import dev.ohmyoops.ppm.client.saveJournalSettings
import dev.ohmyoops.ppm.client.summarizeJournalNow
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.journal.isJournalTime
import dev.ohmyoops.ppm.state.journal.journalRelativeDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** "2026-11-27 · 3 projects · 2h ago · <error>", or "Not run yet." */
internal fun journalLastRunLine(settings: JournalSettings, now: Long = System.currentTimeMillis()): String {
    val run = settings.lastRun ?: return "Not run yet."
    return "${run.day} · ${run.projects} project${if (run.projects == 1) "" else "s"} · ${journalRelativeDate(run.at, now)}" +
        (run.error?.let { " · $it" } ?: "")
}

/**
 * Settings → Journal (`journal-settings-section.tsx`): the daily summary's switch and time, when it
 * last ran, and "Write today's summary now". The journal itself (pages, chats' lines, the user's
 * edits) is always on; its AI tools are switched in Settings → Tools.
 */
@Composable
fun JournalSettingsSection(model: AppModel) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val api = model.api
    val scope = rememberCoroutineScope()
    var settings by remember(api) { mutableStateOf<JournalSettings?>(null) }
    var loadError by remember(api) { mutableStateOf<String?>(null) }
    var time by remember(api) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var reads by remember { mutableIntStateOf(0) }

    LaunchedEffect(api, reads) {
        val client = api ?: return@LaunchedEffect
        try {
            val s = client.journalSettings()
            settings = s
            time = s.summaryTime
            loadError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // An older PPM has no journal: say so here rather than fail the whole Settings page.
            loadError = errorOf(e)
        }
    }
    val events = model.events
    DisposableEffect(events) {
        val off = events?.onJournalEvent { type, _ -> if (type == "journal:settings_changed") reads++ }
        onDispose { off?.invoke() }
    }

    fun save(dailySummary: Boolean? = null, summaryTime: String? = null) {
        val client = api ?: return
        saving = true
        scope.launch {
            try {
                val s = client.saveJournalSettings(dailySummary, summaryTime)
                settings = s
                time = s.summaryTime
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage("Could not save: ${errorOf(e)}"))
            } finally {
                saving = false
            }
        }
    }

    fun runNow() {
        val client = api ?: return
        running = true
        scope.launch {
            try {
                val r = client.summarizeJournalNow()
                when {
                    r.failed.isNotEmpty() -> model.toast(
                        ErrorToastMessage("Summary written for ${r.written.size} project(s); ${r.failed.size} failed: ${r.failed.first().second}"),
                    )
                    r.written.isEmpty() -> model.toast(
                        ErrorToastMessage("Nothing happened in any project today, so there is nothing to summarise.", kind = ErrorToastMessage.Kind.PLAIN),
                    )
                    else -> model.toast(
                        ErrorToastMessage("Summary written for ${r.written.size} project${if (r.written.size == 1) "" else "s"}", kind = ErrorToastMessage.Kind.SUCCESS),
                    )
                }
                reads++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage("Could not write the summary: ${errorOf(e)}"))
            } finally {
                running = false
            }
        }
    }

    val s = settings
    // The web saves the time when its field loses focus; here once it has been a valid, new time for a moment.
    LaunchedEffect(time, s?.summaryTime) {
        if (s == null || time == s.summaryTime || !isJournalTime(time)) return@LaunchedEffect
        delay(800)
        save(summaryTime = time)
    }

    if (s == null) {
        if (loadError != null) {
            JournalError("Could not load the journal settings: $loadError", "journal-settings-error")
        } else {
            PpmIcon(ProductIcon.Loader2, 20.dp, tokens.text3.color, spinning = true)
        }
        return
    }

    val muted = ppmText(12f, lineHeight = 18f).copy(color = tokens.text3.color)
    Column(Modifier.fillMaxWidth().testTag("journal-settings"), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        BasicText(
            "Every project has a journal: one page per day, under Journal in the sidebar. Chats add short lines as they work, " +
                "you can write and edit any page, and every change can be undone from the page's history.",
            style = muted,
        )
        SettingsToggleRow(
            "Daily summary",
            if (s.dailySummary) {
                "Once a day Claude Haiku reads what each project did (tasks, chats, commits, the page's notes) and writes a short Summary at the top of its page, plus one page across all projects."
            } else {
                "Off: no summary is written. Pages and chats' lines are kept as they are."
            },
            s.dailySummary,
            { on -> if (!saving) save(dailySummary = on) },
            testTag = "journal-settings-daily",
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText("Time", style = ppmText(13f, FontWeight.Medium, lineHeight = 18f).copy(color = tokens.text.color))
            val field = @Composable {
                SettingsTextInput(
                    value = time,
                    onValueChange = { if (s.dailySummary && !saving) time = it.take(5) },
                    placeholder = "HH:MM",
                    modifier = Modifier.width(96.dp).testTag("journal-settings-time"),
                    mono = true,
                )
            }
            val note = "On this machine's clock. A day missed while PPM was off is caught up at its next start (up to 3 days back)."
            if (mobile) {
                field()
                BasicText(note, style = muted)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    field()
                    BasicText(note, style = muted, modifier = Modifier.weight(1f))
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText("Last run", style = ppmText(13f, FontWeight.Medium, lineHeight = 18f).copy(color = tokens.text.color))
            BasicText(journalLastRunLine(s), style = muted, modifier = Modifier.testTag("journal-settings-last-run"))
            SettingsActionButton(
                "Write today's summary now",
                modifier = (if (mobile) Modifier.fillMaxWidth() else Modifier).testTag("journal-settings-run"),
                outline = true,
                icon = ProductIcon.RefreshCw,
                busy = running,
                enabled = !running,
                onClick = ::runNow,
            )
        }
    }
}
