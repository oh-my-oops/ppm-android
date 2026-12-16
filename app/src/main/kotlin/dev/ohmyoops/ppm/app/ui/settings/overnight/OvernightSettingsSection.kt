package dev.ohmyoops.ppm.app.ui.settings.overnight

import androidx.compose.foundation.background
import dev.ohmyoops.ppm.app.ui.SecondaryButton
import dev.ohmyoops.ppm.app.ui.PpmTextField
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.openAssistant
import dev.ohmyoops.ppm.app.ui.PpmSwitch
import dev.ohmyoops.ppm.app.ui.SelectField
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.app.ui.SettingsActionButton
import dev.ohmyoops.ppm.app.ui.SettingsTextInput
import dev.ohmyoops.ppm.app.ui.journal.errorOf
import dev.ohmyoops.ppm.client.dismissOvernightWaiting
import dev.ohmyoops.ppm.client.overnightNights
import dev.ohmyoops.ppm.client.overnightSettings
import dev.ohmyoops.ppm.client.saveOvernightSettings
import dev.ohmyoops.ppm.client.stopOvernightNight
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.OvernightManagerEntry
import dev.ohmyoops.ppm.protocol.OvernightNight
import dev.ohmyoops.ppm.protocol.OvernightSettings
import dev.ohmyoops.ppm.protocol.OvernightSettingsResponse
import dev.ohmyoops.ppm.state.isOvernightTime
import dev.ohmyoops.ppm.state.overnightAutonomyLabel
import dev.ohmyoops.ppm.state.overnightCategoryHint
import dev.ohmyoops.ppm.state.overnightLevelSetBy
import dev.ohmyoops.ppm.state.overnightLines
import dev.ohmyoops.ppm.state.overnightNightState
import dev.ohmyoops.ppm.state.overnightNightStoppable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/*
 * Settings → Overnight (ppm/162, `overnight-settings-section.tsx`): per project, whether agents work
 * on it at night, how much they may decide alone (Off / Manager decides / No limits), the night's
 * times and budget, the dangerous list that waits for the morning, and the recent nights with what
 * waited for the user. Only a person raises the level: No limits, and switching a dangerous
 * category off, ask for the project's name typed back, and the server then raises a card to Allow.
 */

private class Level(val id: String, val title: String, val text: String)

private val LEVELS = listOf(
    Level(
        "off", "Off",
        "The manager proposes tonight's work and you approve it on a card each evening. Nothing starts without your answer. Dangerous actions wait for the morning.",
    ),
    Level(
        "manager_decides", "Manager decides (recommended)",
        "The manager picks and starts the night's work by itself, with no evening card. Only what is on the dangerous list below waits for you in the morning, with the work prepared up to that point.",
    ),
    Level(
        "no_limits", "No limits",
        "The agents may also merge, push, deploy, run migrations and change the production database, with nobody awake.",
    ),
)

private val TIMES = listOf("planAt" to "Plan", "cardAt" to "Evening card", "answerBy" to "Answer by", "startAt" to "Start", "wakeAt" to "Wake")
private val BUDGET = listOf(
    "maxItems" to "Items a night", "maxChildren" to "Chats at once", "weeklyCap" to "Weekly cap %",
    "morningReserve" to "Keep for morning %", "fiveHourStop" to "5-hour stop %",
)

private fun OvernightSettings.time(key: String) = when (key) {
    "planAt" -> planAt
    "cardAt" -> cardAt
    "answerBy" -> answerBy
    "startAt" -> startAt
    else -> wakeAt
}

private fun OvernightSettings.withTime(key: String, v: String) = when (key) {
    "planAt" -> copy(planAt = v)
    "cardAt" -> copy(cardAt = v)
    "answerBy" -> copy(answerBy = v)
    "startAt" -> copy(startAt = v)
    else -> copy(wakeAt = v)
}

private fun OvernightSettings.number(key: String) = when (key) {
    "maxItems" -> maxItems
    "maxChildren" -> maxChildren
    "weeklyCap" -> weeklyCap
    "morningReserve" -> morningReserve
    else -> fiveHourStop
}

private fun OvernightSettings.withNumber(key: String, v: Int) = when (key) {
    "maxItems" -> copy(maxItems = v)
    "maxChildren" -> copy(maxChildren = v)
    "weeklyCap" -> copy(weeklyCap = v)
    "morningReserve" -> copy(morningReserve = v)
    else -> copy(fiveHourStop = v)
}

/** What the confirm dialog asks about: No limits, or switching one dangerous category off. */
private sealed interface Confirming {
    data object NoLimits : Confirming
    data class Category(val key: String, val label: String) : Confirming
}

/** The level's badge: Off grey, Manager decides amber, No limits red. */
@Composable
fun OvernightBadge(level: String, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val tone = when (level) {
        "manager_decides" -> tokens.warning
        "no_limits" -> tokens.error
        else -> tokens.text3
    }
    val shape = RoundedCornerShape(50)
    Box(
        modifier
            .clip(shape)
            .background(if (level == "off") tokens.panel2.color else tone.opacity(0.1).color)
            .cssBorder((if (level == "off") tokens.border else tone.opacity(0.5)).color, shape)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .testTag("overnight-badge-$level"),
    ) {
        BasicText(overnightAutonomyLabel(level), style = ppmText(11f, FontWeight.Medium).copy(color = tone.color), maxLines = 1)
    }
}

@Composable
fun OvernightSettingsSection(
    model: AppModel,
    /** The project shown; a test switches it here, the picker's list being a popup. */
    projectState: MutableState<String> = remember { mutableStateOf(model.currentProject?.name ?: model.projects.firstOrNull()?.name.orEmpty()) },
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val api = model.api
    val scope = rememberCoroutineScope()
    val projects = model.projects
    var project by projectState
    LaunchedEffect(projects) { if (project.isEmpty() && projects.isNotEmpty()) project = model.currentProject?.name ?: projects.first().name }
    // Everything below belongs to one server and one project: switching either starts afresh, and a
    // save or read still in flight for the old pair writes only into the old pair's state.
    var data by remember(api, project) { mutableStateOf<OvernightSettingsResponse?>(null) }
    var draft by remember(api, project) { mutableStateOf<OvernightSettings?>(null) }
    var nights by remember(api, project) { mutableStateOf<List<OvernightNight>>(emptyList()) }
    var loadError by remember(api, project) { mutableStateOf<String?>(null) }
    var saving by remember(api, project) { mutableStateOf(false) }
    var confirming by remember(api, project) { mutableStateOf<Confirming?>(null) }
    // The project name typed in that dialog, sent with the next save (the server checks it).
    var confirmedName by remember(api, project) { mutableStateOf<String?>(null) }
    var commands by remember(api, project) { mutableStateOf("") }
    var paths by remember(api, project) { mutableStateOf("") }
    var reads by remember { mutableIntStateOf(0) }

    LaunchedEffect(api, project, reads) {
        val client = api ?: return@LaunchedEffect
        if (project.isEmpty()) return@LaunchedEffect
        try {
            // Both reads run off the main thread and the effect resumes once, back on it: awaiting
            // children from the effect itself can resume it on the worker that finished last.
            val (s, n) = withContext(Dispatchers.IO) {
                coroutineScope {
                    val s = async { client.overnightSettings(project) }
                    val n = async { client.overnightNights(project) }
                    s.await() to n.await()
                }
            }
            data = s
            draft = s.settings
            commands = s.settings.dangerous.extraCommands.joinToString("\n")
            paths = s.settings.dangerous.extraPaths.joinToString("\n")
            nights = n
            loadError = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = errorOf(e)
        }
    }
    // A card pressed elsewhere (the Assistant, Telegram) changes the settings: read them again when one
    // waits and the app comes back to the front.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pendingCard = data?.pendingCard
    DisposableEffect(lifecycle, pendingCard) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME && pendingCard != null) reads++ }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    fun next(): OvernightSettings? = draft?.let {
        it.copy(dangerous = it.dangerous.copy(extraCommands = overnightLines(commands), extraPaths = overnightLines(paths)))
    }
    val saved = data?.settings
    val dirty = next()?.let { n -> saved != null && n.differsFrom(saved) } ?: false

    fun save() {
        val client = api ?: return
        val body = next() ?: return
        val forProject = project
        val sentCommands = commands
        val sentPaths = paths
        saving = true
        scope.launch {
            try {
                val s = client.saveOvernightSettings(forProject, body, confirmedName)
                data = s
                // Edits made while the save was out stay: only an untouched form takes the server's answer.
                if (next() == body && commands == sentCommands && paths == sentPaths) {
                    draft = s.settings
                    commands = s.settings.dangerous.extraCommands.joinToString("\n")
                    paths = s.settings.dangerous.extraPaths.joinToString("\n")
                }
                confirmedName = null
                if (s.pendingCardId != null) {
                    model.toast(ErrorToastMessage("Not changed yet for $forProject: press Allow on the card PPM just sent (PPM Assistant or Telegram).", kind = ErrorToastMessage.Kind.INFO))
                } else {
                    model.toast(ErrorToastMessage("Overnight settings saved for $forProject", kind = ErrorToastMessage.Kind.SUCCESS))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage("Could not save: ${errorOf(e)}"))
            } finally {
                saving = false
            }
        }
    }

    if (projects.isEmpty()) {
        BasicText("Add a project first.", style = ppmText(14f).copy(color = tokens.text3.color))
        return
    }

    val muted = ppmText(12f, lineHeight = 18f).copy(color = tokens.text3.color)
    val heading = ppmText(13f, FontWeight.Medium, lineHeight = 18f).copy(color = tokens.text.color)
    Column(Modifier.fillMaxWidth().testTag("overnight-settings"), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        BasicText(
            "While you sleep, the project's manager chat plans a few items of work and PPM runs each one in a fresh chat, in its own git " +
                "worktree and branch, on the share of your subscriptions' weekly window that would otherwise expire. In the morning you get a " +
                "report card and journal lines; nothing is merged into your branches unless the level below allows it.",
            style = muted,
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText("Project", style = heading)
                SelectField(
                    project,
                    projects.map { SelectOption(it.name, it.name) },
                    onValueChange = {
                        data = null
                        draft = null
                        project = it
                    },
                    modifier = Modifier.weight(1f, fill = false).testTag("overnight-project"),
                )
                draft?.let { OvernightBadge(it.autonomy) }
            }
            data?.settings?.levelSet?.let { set ->
                BasicText(
                    "set by ${overnightLevelSetBy(set)} on ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(set.at))}",
                    style = muted,
                    modifier = Modifier.testTag("overnight-level-set"),
                )
            }
        }

        if (pendingCard != null) {
            val shape = RoundedCornerShape(6.dp)
            Row(
                Modifier.fillMaxWidth().clip(shape).background(tokens.warning.opacity(0.1).color).cssBorder(tokens.warning.opacity(0.5).color, shape)
                    .padding(12.dp).testTag("overnight-pending"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicText(
                    "A change that lets night chats do more waits for you: press Allow or Keep on its card.",
                    style = ppmText(12f, lineHeight = 18f).copy(color = tokens.text.color),
                    modifier = Modifier.weight(1f),
                )
                SettingsActionButton("Open card", outline = true) { model.openAssistant() }
            }
        }

        loadError?.let { BasicText("Could not load Overnight settings: $it", style = ppmText(14f).copy(color = tokens.error.color), modifier = Modifier.testTag("overnight-error")) }
        val d = draft
        val s = data
        if (d == null || s == null) {
            if (loadError == null) PpmIcon(ProductIcon.Loader2, 20.dp, tokens.text3.color, spinning = true)
        } else {
            Bordered {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PpmIcon(ProductIcon.Moon, 16.dp, tokens.text.color)
                            BasicText("Overnight for $project", style = heading)
                        }
                        BasicText("Needs a manager chat in this project; it plans each night.", style = muted)
                    }
                    Box(Modifier.testTag("overnight-enabled")) { PpmSwitch(d.enabled, { draft = d.copy(enabled = it) }) }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText("How much the night decides alone", style = heading)
                for (l in LEVELS) LevelCard(l, chosen = d.autonomy == l.id) {
                    if (l.id == "no_limits") confirming = Confirming.NoLimits else draft = d.copy(autonomy = l.id)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText("Times", style = heading)
                FieldGrid(TIMES, mobile) { (key, label), mod ->
                    LabeledField(label, mod) {
                        val v = d.time(key)
                        SettingsTextInput(
                            v, { draft = draft?.withTime(key, it.take(5)) }, "HH:MM",
                            Modifier.fillMaxWidth().testTag("overnight-time-$key")
                                .then(if (isOvernightTime(v)) Modifier else Modifier.cssBorder(tokens.error.color, RoundedCornerShape(8.dp))),
                            mono = true,
                        )
                    }
                }
                BasicText("Wake no later than ${s.latestWake}: the host reboots for updates at 08:05.", style = muted)
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText("Budget", style = heading)
                FieldGrid(BUDGET, mobile) { (key, label), mod ->
                    LabeledField(label, mod) {
                        SettingsTextInput(
                            d.number(key).toString(),
                            { t -> draft = draft?.withNumber(key, t.filter { it.isDigit() }.take(6).toIntOrNull() ?: 0) },
                            "0",
                            Modifier.fillMaxWidth().testTag("overnight-budget-$key"),
                            keyboardType = KeyboardType.Number,
                        )
                    }
                }
                BasicText(
                    "A night spends only the weekly headroom that would expire before the reset, at most the cap, and never below the " +
                        "morning reserve. API-key accounts are never used.",
                    style = muted,
                )
            }

            Column(Modifier.testTag("overnight-dangerous"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText("Dangerous list", style = heading)
                BasicText(
                    "At Off and Manager decides, these are refused at night and wait for you in the morning; the agent prepares everything up to " +
                        "that point. At No limits they run and are logged. Every category is on by default.",
                    style = muted,
                )
                BasicText(
                    "PPM checks each command by reading its text. That stops an agent's common mistakes, not one set on getting round it: " +
                        "a script or an interpreter (python -c, node -e) can still do what the check would refuse. Use Overnight on projects you can restore.",
                    style = muted,
                )
                Bordered {
                    s.categories.forEachIndexed { i, c ->
                        if (i > 0) Box(Modifier.fillMaxWidth().heightIn(min = 1.dp, max = 1.dp).background(tokens.border.color))
                        val on = c.key !in d.dangerous.off
                        Row(
                            Modifier.fillMaxWidth().padding(8.dp).testTag("overnight-category-${c.key}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                BasicText(c.label, style = ppmText(14f).copy(color = tokens.text.color))
                                BasicText(overnightCategoryHint(c.key), style = muted)
                            }
                            Box(Modifier.testTag("overnight-category-switch-" + c.key)) {
                                PpmSwitch(on, { v ->
                                    if (v) draft = d.copy(dangerous = d.dangerous.copy(off = d.dangerous.off - c.key))
                                    else confirming = Confirming.Category(c.key, c.label)
                                }, enabled = c.key != "custom")
                            }
                        }
                    }
                }
                LabeledField("Your commands (one per line, e.g. ./deploy.sh)", Modifier.fillMaxWidth()) {
                    SettingsTextInput(commands, { commands = it }, "", Modifier.fillMaxWidth().heightIn(min = 96.dp).testTag("overnight-commands"), mono = true, singleLine = false)
                }
                LabeledField("Your paths (one per line, e.g. infra/prod/)", Modifier.fillMaxWidth()) {
                    SettingsTextInput(paths, { paths = it }, "", Modifier.fillMaxWidth().heightIn(min = 96.dp).testTag("overnight-paths"), mono = true, singleLine = false)
                }
                val added = d.dangerous.managerCommands.map { it to true } + d.dangerous.managerPaths.map { it to false }
                if (added.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        BasicText("Added by the manager", style = ppmText(12f, FontWeight.Medium).copy(color = tokens.text.color))
                        for ((e, isCommand) in added) ManagerEntryRow(e) {
                            draft = if (isCommand) {
                                d.copy(dangerous = d.dangerous.copy(managerCommands = d.dangerous.managerCommands.filter { it.value != e.value }))
                            } else {
                                d.copy(dangerous = d.dangerous.copy(managerPaths = d.dangerous.managerPaths.filter { it.value != e.value }))
                            }
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                SettingsActionButton(
                    "Save",
                    modifier = (if (mobile) Modifier.fillMaxWidth() else Modifier).testTag("overnight-save"),
                    busy = saving,
                    enabled = dirty && !saving,
                    onClick = ::save,
                )
            }

            NightsList(model, nights) { reads++ }
        }
    }

    confirming?.let { c ->
        TypeNameDialog(
            title = when (c) {
                is Confirming.Category -> "Let night chats do \"${c.label}\"?"
                Confirming.NoLimits -> "Turn on No limits for $project?"
            },
            message = when (c) {
                is Confirming.Category -> "At Off and Manager decides this category no longer waits for you in the morning: night chats do it on their own. "
                Confirming.NoLimits ->
                    "Tonight's agents may merge, push, deploy, run migrations and change the production database while nobody is awake. " +
                        "This touches real production data. Only PPM's hard limits still stop them. "
            } + "Type the project's name to confirm.",
            project = project,
            confirm = if (c is Confirming.Category) "Switch it off" else "Turn on No limits",
            onConfirm = {
                val d = draft
                if (d != null) {
                    draft = when (c) {
                        Confirming.NoLimits -> d.copy(autonomy = "no_limits")
                        is Confirming.Category -> d.copy(dangerous = d.dangerous.copy(off = d.dangerous.off + c.key))
                    }
                }
                confirmedName = project
                confirming = null
            },
            onDismiss = { confirming = null },
        )
    }
}

@Composable
private fun Bordered(content: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Column(Modifier.fillMaxWidth().clip(shape).cssBorder(tokens.border.color, shape)) { content() }
}

@Composable
private fun LabeledField(label: String, modifier: Modifier, field: @Composable () -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(label, style = ppmText(12f).copy(color = LocalPpmTokens.current.text3.color))
        field()
    }
}

/** Two fields a row on a phone, all five on one row elsewhere (`grid-cols-2 sm:grid-cols-5`). */
@Composable
private fun FieldGrid(fields: List<Pair<String, String>>, mobile: Boolean, cell: @Composable (Pair<String, String>, Modifier) -> Unit) {
    val perRow = if (mobile) 2 else 5
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in fields.chunked(perRow)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (f in row) cell(f, Modifier.weight(1f))
                repeat(perRow - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LevelCard(level: Level, chosen: Boolean, onPick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val danger = level.id == "no_limits"
    val shape = RoundedCornerShape(6.dp)
    val border = when {
        chosen && danger -> tokens.error
        chosen -> tokens.accent
        danger -> tokens.error.opacity(0.4)
        else -> tokens.border
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (!chosen) Color.Transparent else (if (danger) tokens.error else tokens.accent).opacity(if (danger) 0.1 else 0.05).color)
            .cssBorder(border.color, shape)
            .ppmClickable(shape = shape, onClick = onPick)
            .padding(12.dp)
            .testTag("overnight-level-${level.id}" + if (chosen) "-chosen" else ""),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OvernightBadge(level.id)
            BasicText(level.title, style = ppmText(14f, FontWeight.Medium).copy(color = if (danger) tokens.error.color else tokens.text.color))
        }
        BasicText(level.text, style = ppmText(12f, lineHeight = 18f).copy(color = tokens.text3.color))
        if (danger) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PpmIcon(ProductIcon.TriangleAlert, 14.dp, tokens.error.color, Modifier.padding(top = 2.dp))
                BasicText(
                    "Real production data. A mistake at 3 a.m. reaches your users and your database before anyone can stop it. " +
                        "Only PPM's hard limits (Smart approvals, secrets, the vault) still apply. Every push, deploy and migration is " +
                        "logged in the morning report and the journal.",
                    style = ppmText(12f, FontWeight.Medium, lineHeight = 18f).copy(color = tokens.error.color),
                )
            }
        }
    }
}

@Composable
private fun ManagerEntryRow(e: OvernightManagerEntry, onRemove: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(e.value, style = ppmText(12f, kind = FontKind.MONO).copy(color = tokens.text.color))
        BasicText("— ${e.reason}", style = ppmText(12f).copy(color = tokens.text3.color), modifier = Modifier.weight(1f))
        Box(
            Modifier.heightIn(min = if (mobile) 44.dp else 24.dp).ppmClickable(onClickLabel = "Remove ${e.value}", onClick = onRemove).padding(horizontal = 6.dp)
                .testTag("overnight-remove-${e.value}"),
            contentAlignment = Alignment.Center,
        ) { PpmIcon(ProductIcon.X, 14.dp, tokens.text3.color) }
    }
}

@Composable
private fun NightsList(model: AppModel, nights: List<OvernightNight>, onChanged: () -> Unit) {
    if (nights.isEmpty()) return
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    fun act(what: String, call: suspend () -> Unit) {
        scope.launch {
            try {
                call()
                onChanged()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage("Could not $what: ${errorOf(e)}"))
            }
        }
    }
    val api = model.api ?: return
    val small = ppmText(12f, lineHeight = 18f)
    Column(Modifier.testTag("overnight-nights"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText("Recent nights", style = ppmText(13f, FontWeight.Medium).copy(color = tokens.text.color))
        for (n in nights) {
            Bordered {
                Column(Modifier.padding(8.dp).testTag("overnight-night-${n.id}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicText(n.night, style = small.copy(color = tokens.text.color, fontWeight = FontWeight.Medium))
                        OvernightBadge(n.autonomy)
                        BasicText(
                            overnightNightState(n.state) + (n.endReason?.let { " · $it" } ?: ""),
                            style = small.copy(color = tokens.text3.color),
                            modifier = Modifier.weight(1f),
                        )
                        if (overnightNightStoppable(n.state)) {
                            SettingsActionButton("Stop", Modifier.testTag("overnight-stop"), outline = true) { act("stop") { api.stopOvernightNight(n.id) } }
                        }
                    }
                    for (i in n.items) {
                        BasicText(
                            "${i.title} — ${i.state}" + (i.branch?.let { " · $it" } ?: ""),
                            style = small.copy(color = tokens.text3.color),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    val waiting = n.waiting.filter { !it.handled }
                    if (waiting.isNotEmpty()) {
                        BasicText("Waiting for you", style = small.copy(color = tokens.text.color, fontWeight = FontWeight.Medium))
                        for (w in waiting) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                BasicText(w.call, style = ppmText(12f, kind = FontKind.MONO).copy(color = tokens.text.color), maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                                BasicText(w.branch, style = small.copy(color = tokens.text3.color), maxLines = 1, modifier = Modifier.weight(1f))
                                SettingsActionButton("Dismiss", Modifier.testTag("overnight-dismiss"), outline = true) { act("dismiss") { api.dismissOvernightWaiting(w.id) } }
                            }
                        }
                    }
                    val outbound = n.outbound.filter { it.kind == "outbound" }
                    if (outbound.isNotEmpty()) {
                        BasicText("Done outside the worktrees", style = small.copy(color = tokens.error.color, fontWeight = FontWeight.Medium))
                        for (o in outbound) BasicText(o.call, style = ppmText(12f, kind = FontKind.MONO).copy(color = tokens.text.color), maxLines = 1)
                    }
                }
            }
        }
    }
}

/** The confirm dialog: the question, a field for the project's name, Cancel and the red confirm, live only once the name matches. */
@Composable
private fun TypeNameDialog(title: String, message: String, project: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val typed = remember { TextFieldState("") }
    Dialog(onDismissRequest = onDismiss) {
        val shape = RoundedCornerShape(tokens.rad.dp)
        Column(
            Modifier.fillMaxWidth().clip(shape).background(tokens.panel2.over(tokens.bgSolid).color).cssBorder(tokens.border.color, shape)
                .padding(24.dp).testTag("overnight-confirm"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(title, style = ppmText(18f, FontWeight.SemiBold, lineHeight = 28f).copy(color = tokens.error.color))
            BasicText(message, style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text2.color))
            val fieldShape = RoundedCornerShape(12.dp)
            Box(
                Modifier.fillMaxWidth().height(44.dp).clip(fieldShape).background(tokens.bgSolid.color).cssBorder(tokens.border.color, fieldShape)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                PpmTextField(typed, project, Modifier.fillMaxWidth().testTag("overnight-confirm-name"))
            }
            val ok = typed.text.toString().trim() == project
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).testTag("overnight-confirm-cancel")) { SecondaryButton("Cancel", onClick = onDismiss) }
                val bShape = RoundedCornerShape(12.dp)
                Box(
                    Modifier.weight(1f).height(44.dp).clip(bShape).background(tokens.error.opacity(if (ok) 1.0 else 0.5).color)
                        .ppmClickable(enabled = ok, shape = bShape, onClick = onConfirm).testTag("overnight-confirm-ok"),
                    contentAlignment = Alignment.Center,
                ) { BasicText(confirm, style = ppmText(14f, FontWeight.Medium, lineHeight = 20f).copy(color = Color.White)) }
            }
        }
    }
}
