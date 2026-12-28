package dev.ohmyoops.ppm.app.ui.settings.assistant

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.ohmyoops.ppm.app.ui.assistant.FULL_MODE_CONFIRM
import dev.ohmyoops.ppm.app.ui.assistant.FULL_MODE_CONFIRM_TITLE
import dev.ohmyoops.ppm.client.dbConnections
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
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
import dev.ohmyoops.ppm.app.assistant
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.PpmSwitch
import dev.ohmyoops.ppm.app.ui.SelectField
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.app.ui.SettingsButton
import dev.ohmyoops.ppm.app.ui.SettingsTextInput
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.assistantSettings
import dev.ohmyoops.ppm.client.legacyMemories
import dev.ohmyoops.ppm.client.patchAssistantSettings
import dev.ohmyoops.ppm.client.saveAssistantGeneral
import dev.ohmyoops.ppm.client.settingsModels
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantAddressForm
import dev.ohmyoops.ppm.protocol.AssistantGeneralDraft
import dev.ohmyoops.ppm.protocol.AssistantMcpServer
import dev.ohmyoops.ppm.protocol.AssistantPersona
import dev.ohmyoops.ppm.protocol.AssistantProviderDefaults
import dev.ohmyoops.ppm.protocol.AssistantSettingsResponse
import dev.ohmyoops.ppm.protocol.LegacyMemory
import dev.ohmyoops.ppm.protocol.ModelOption
import dev.ohmyoops.ppm.protocol.PERSONA_ADDRESS_FIELD_MAX_CHARS
import dev.ohmyoops.ppm.protocol.PERSONA_ADDRESS_WHEN_MAX_CHARS
import dev.ohmyoops.ppm.protocol.PERSONA_MAX_ADDRESS_FORMS
import dev.ohmyoops.ppm.protocol.PERSONA_NAME_MAX_CHARS
import dev.ohmyoops.ppm.protocol.PERSONA_SOUL_MAX_CHARS
import dev.ohmyoops.ppm.state.Effort
import dev.ohmyoops.ppm.state.assistant.appendToInstructions
import dev.ohmyoops.ppm.state.assistant.foldMcpName
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.text.NumberFormat

/*
 * Settings → PPM Assistant → General (`assistant-general-settings.tsx`): the provider new sessions
 * start on, each provider's model and effort, the persona, the instructions (with what the old
 * PPMBot remembered, copied in only on request), the MCP servers — one Save for all of it — and
 * the permission switches below, which save as they flip.
 */

private const val CHAT_DEFAULT = "__chat__"

internal const val READONLY_COMMANDS_LABEL = "Run read-only commands without asking"
internal const val READONLY_COMMANDS_HINT = "Commands PPM can prove only read — git status, listing files in your projects, process and memory info — run without a card. Anything else still asks. Never reaches your keys, credential folders or PPM's own data."
internal const val ACT_ON_OWN_LABEL = "Let the Assistant act on its own"
internal const val ACT_ON_OWN_HINT = "Edits files and runs commands without asking, in conversations you start. PPM's own approvals, pushing or posting, and your private folders still ask."
internal const val ACT_ON_OWN_IN_FULL_HINT = "Included in Full mode."
internal const val ACT_ON_OWN_CONFIRM = "The Assistant will edit files in your projects and run any command without asking, in conversations you start (not in watch or scheduled turns). It reads other chats, logs and web results, and text in them can try to steer it. PPM's own approvals (database changes, git, messages to chats), pushing or posting, and your private folders still ask. An Assistant chat already open takes this on at once for everything but file edits, and restarts for those the moment it is idle."
internal const val FULL_ONLY_IN_ASK_NOTE = "Still on: it applies again as soon as you switch to Full mode."

/** One of the three switches that make the Assistant ask less; the texts are the web's. */
internal data class LooserSwitch(val key: String, val label: String, val hint: String, val confirm: String, val fullOnly: Boolean)

internal val LOOSER_SWITCHES = listOf(
    LooserSwitch(
        "full_mode_uncapped", "No limit on actions without a card",
        "Full mode normally shows a card after 10 actions in a turn or 30 in an hour, to stop a runaway loop. On, it never does. Hard limits still ask.",
        "In turns you start, the Assistant will keep acting without a card however many actions it takes. A loop or a misread instruction can do many changes before you notice. Pushing, publishing, sending to people, database writes, the vault and your private folders still ask.",
        fullOnly = true,
    ),
    LooserSwitch(
        "full_mode_escalation", "Message chats with more permissions without a card",
        "In turns you start, the Assistant hands work to a chat that may do more than it may (a Bypass chat, for one) without asking you first.",
        "The Assistant will message chats that run with more permissions than it has without a card, in turns you start. What it asks them to do runs with their permissions. Messages to more than one chat in a row and schedules still ask.",
        fullOnly = true,
    ),
    LooserSwitch(
        "telegram_script_approval", "Allow script schedules from Telegram",
        "A script schedule runs code unattended, so it is normally allowed only in PPM, where the whole script is shown. On, Telegram offers Allow with its summary.",
        "You will be able to allow a script schedule from Telegram, where you see its summary rather than the whole script in PPM. Once allowed, it runs code on this machine unattended on its schedule.",
        fullOnly = false,
    ),
)
internal const val MODE_LABEL = "Mode"
internal val MODE_HINTS = mapOf(
    "full" to "Like a chat in bypass mode: in turns you start, here or on Telegram, the Assistant does what you ask without cards. Pushing, publishing, sending to other people, database writes, the vault and your private folders still ask, and turns PPM starts on its own never act.",
    "ask" to "The Assistant shows a card before each change. The two switches below decide what runs without one.",
)
internal const val MODE_UNSET_HINT = "Not chosen yet: the Assistant asks until you pick one."
internal const val DB_WRITE_LABEL = "Database writes without a card"
internal const val DB_WRITE_HINT = "Tick a connection to let the Assistant write to it without asking, in turns you start. Every other connection still shows a card first."

/** The General pane's draft, kept by the section so switching sub-tabs keeps it unsaved. */
@Stable
internal class AssistantGeneralState {
    var loaded by mutableStateOf<AssistantSettingsResponse?>(null)
    var draft by mutableStateOf<AssistantGeneralDraft?>(null)
    var error by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)

    val dirty: Boolean get() = loaded != null && draft != null && loaded?.settings?.general != draft

    fun take(res: AssistantSettingsResponse) {
        loaded = res
        draft = res.settings.general
    }
}

private fun count(n: Int): String = NumberFormat.getIntegerInstance().format(n)

@Composable
internal fun AssistantGeneralPane(model: AppModel, api: ApiClient, state: AssistantGeneralState) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(api) {
        if (state.loaded != null) return@LaunchedEffect
        try {
            state.take(api.assistantSettings())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.error = e.message?.takeIf { it.isNotEmpty() } ?: "Could not load the Assistant's settings"
        }
    }
    val loaded = state.loaded
    val draft = state.draft
    if (loaded == null || draft == null) {
        AsstLoading(state.error)
        return
    }
    var editing by remember { mutableStateOf<Int?>(null) }
    var adding by remember { mutableStateOf(false) }
    fun patch(next: AssistantGeneralDraft) {
        state.draft = next
    }
    val saving = state.saving
    val servers = draft.mcpServers
    val persona = draft.persona
    val tooLong = draft.instructions.length > loaded.instructionsMaxChars || persona.soul.length > PERSONA_SOUL_MAX_CHARS

    Column(Modifier.fillMaxWidth().testTag("assistant-general"), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        AsstHeader(
            "PPM Assistant",
            "Assistant sessions use only these settings — none of your chats' settings, MCP servers, hooks, plugins, skills or memory. " +
                "Changes apply from the next message on Claude, and from the next time a Codex Assistant session starts. " +
                "The chat box can still change the model and effort of one session.",
        )
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText("New sessions start on", style = asstNote())
            SelectField(
                value = draft.defaultProvider ?: CHAT_DEFAULT,
                options = listOf(SelectOption(CHAT_DEFAULT, "Same as chats")) + loaded.providers.map { SelectOption(it.first, it.second) },
                onValueChange = { v -> patch(draft.copy(defaultProvider = v.takeIf { it != CHAT_DEFAULT })) },
                modifier = Modifier.fillMaxWidth().testTag("asst-default-provider"),
                enabled = !saving,
            )
        }
        for ((id, name) in loaded.providers) {
            ProviderDefaultsRow(api, id, name, draft.providers[id] ?: AssistantProviderDefaults(), enabled = !saving) { next ->
                patch(draft.copy(providers = if (next.isEmpty) draft.providers - id else draft.providers + (id to next)))
            }
        }
        PersonaFields(persona, enabled = !saving) { patch(draft.copy(persona = it)) }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText("Your instructions", style = asstNote())
            SettingsTextInput(
                draft.instructions,
                { patch(draft.copy(instructions = it)) },
                "Added after PPM's own rules, which still come first. For example: answer in Vietnamese.",
                Modifier.fillMaxWidth().heightIn(min = 88.dp).testTag("asst-instructions"),
                singleLine = false,
            )
            val over = draft.instructions.length > loaded.instructionsMaxChars
            BasicText(
                "${count(draft.instructions.length)} / ${count(loaded.instructionsMaxChars)} characters",
                style = ppmText(12f).copy(color = (if (over) tokens.error else tokens.text3).color),
            )
            LegacyMemories(api, draft.instructions, enabled = !saving) { content ->
                patch(draft.copy(instructions = appendToInstructions(draft.instructions, content)))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AsstHeader(
                "MCP servers",
                "Tool servers for Assistant sessions only. Every tool they offer asks you before it runs. " +
                    "Variable and header values stay on this machine and are never shown again.",
            )
            if (servers.isEmpty()) BasicText("No MCP servers yet.", style = asstNote())
            if (servers.isNotEmpty()) {
                val shape = RoundedCornerShape(8.dp)
                Column(Modifier.fillMaxWidth().cssBorder(tokens.border.color, shape)) {
                    servers.forEachIndexed { i, s ->
                        if (i > 0) AsstDivider()
                        McpServerRow(s, enabled = !saving, onEdit = { editing = i }, onToggle = { on ->
                            patch(draft.copy(mcpServers = servers.mapIndexed { idx, x -> if (idx == i) x.copy(enabled = on) else x }))
                        }, onRemove = { patch(draft.copy(mcpServers = servers.filterIndexed { idx, _ -> idx != i })) })
                    }
                }
            }
            SettingsButton(
                "+ Add MCP server",
                enabled = !saving && servers.size < loaded.maxServers,
                modifier = Modifier.testTag("asst-add-mcp"),
            ) { adding = true }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(if (state.dirty) "Unsaved changes" else "", Modifier.weight(1f), asstNote())
            SettingsButton("Discard", enabled = state.dirty && !saving, modifier = Modifier.testTag("asst-general-discard")) { state.draft = loaded.settings.general }
            SettingsButton(
                if (saving) "Saving…" else "Save",
                primary = true,
                enabled = state.dirty && !saving && !tooLong,
                modifier = Modifier.testTag("asst-general-save"),
            ) {
                state.saving = true
                scope.launch {
                    try {
                        val res = api.saveAssistantGeneral(loaded.settings.raw, draft)
                        state.take(res)
                        model.assistant.store?.rememberName(res.settings.general.persona.name)
                        model.toast(ErrorToastMessage("Assistant settings saved", kind = ErrorToastMessage.Kind.SUCCESS))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        model.toast(ErrorToastMessage("Could not save", e.message))
                    } finally {
                        state.saving = false
                    }
                }
            }
        }
        PermissionsCard(model, api)
    }

    val target = editing?.let { servers.getOrNull(it) }
    if (adding || target != null) {
        val index = editing
        val savedServer = target?.let { t -> loaded.settings.general.mcpServers.firstOrNull { it.id.isNotEmpty() && it.id == t.id } }
        AssistantMcpServerDialog(
            server = target,
            savedKeys = savedServer?.pairs?.keys.orEmpty(),
            takenNames = servers.filterIndexed { i, _ -> i != index }.map { foldMcpName(it.name) }.toSet(),
            onClose = { editing = null; adding = false },
            onDone = { server ->
                patch(draft.copy(mcpServers = if (index == null) servers + server else servers.mapIndexed { i, s -> if (i == index) server else s }))
                editing = null
                adding = false
            },
        )
    }
}

@Composable
private fun McpServerRow(server: AssistantMcpServer, enabled: Boolean, onEdit: () -> Unit, onToggle: (Boolean) -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 12.dp, end = 4.dp).testTag("asst-mcp-" + server.name),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f).ppmClickable(onClickLabel = "Edit " + server.name, onClick = onEdit).padding(vertical = 8.dp)) {
            BasicText(server.name, style = asstBody(), maxLines = 1)
            BasicText(server.summary, style = asstNote(), maxLines = 1)
        }
        PpmSwitch(server.enabled, onToggle, enabled = enabled)
        AsstIconButton(ProductIcon.Pencil, "Edit " + server.name, enabled = enabled, onClick = onEdit)
        AsstIconButton(ProductIcon.Trash2, "Remove " + server.name, danger = true, enabled = enabled, onClick = onRemove)
    }
}

/** `AssistantProviderDefaultsRow`: the model and effort new sessions on one provider start with. */
@Composable
private fun ProviderDefaultsRow(api: ApiClient, id: String, name: String, value: AssistantProviderDefaults, enabled: Boolean, onChange: (AssistantProviderDefaults) -> Unit) {
    val tokens = LocalPpmTokens.current
    var models by remember(id) { mutableStateOf<List<ModelOption>>(emptyList()) }
    LaunchedEffect(api, id) {
        models = try {
            api.settingsModels(id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    // A saved model the list does not hold (a renamed or retired one) still shows as chosen.
    val options = models.map { SelectOption(it.value, it.label) } +
        listOfNotNull(value.model?.takeIf { m -> models.none { it.value == m } }?.let { SelectOption(it, it) })
    val effectiveModel = models.firstOrNull {
        it.value == (value.model ?: models.firstOrNull { m -> m.isDefault }?.value)
    }
    val effortOptions = Effort.optionsFor(
        id,
        effectiveModel,
        keepLevels = listOfNotNull(value.effort?.takeIf { id.equals("antigravity", ignoreCase = true) && it == Effort.XHIGH.value }),
    ).map { SelectOption(it.value, it.label) }
    val effectiveEffort = value.effort?.let { current ->
        Effort.effectiveEffort(current, id, effectiveModel)?.takeIf { eff -> effortOptions.any { it.value == eff } } ?: Effort.HIGH.value
    }
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth().cssBorder(tokens.border.color, shape).padding(12.dp).testTag("asst-provider-$id"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(name, style = ppmText(14f, FontWeight.Medium).copy(color = tokens.text.color))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText("Model", style = asstNote())
            SelectField(
                value = value.model ?: CHAT_DEFAULT,
                options = listOf(SelectOption(CHAT_DEFAULT, "Same as chats")) + options,
                onValueChange = { v ->
                    val nextModel = v.takeIf { it != CHAT_DEFAULT }
                    val target = models.firstOrNull { it.value == (nextModel ?: models.firstOrNull { m -> m.isDefault }?.value) }
                    val nextEffort = if (Effort.shouldResetOnModelSwitch(value.effort, id, target)) Effort.HIGH.value else value.effort
                    onChange(value.copy(model = nextModel, effort = nextEffort))
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText("Effort", style = asstNote())
            SelectField(
                value = effectiveEffort ?: CHAT_DEFAULT,
                options = listOf(SelectOption(CHAT_DEFAULT, "Same as chats")) + effortOptions,
                onValueChange = { v -> onChange(value.copy(effort = v.takeIf { it != CHAT_DEFAULT })) },
                modifier = Modifier.fillMaxWidth().testTag("asst-effort-$id"),
                enabled = enabled,
            )
        }
    }
}

/** `AssistantPersonaSettings`: the name, the ways it may address the user, and its personality. */
@Composable
private fun PersonaFields(value: AssistantPersona, enabled: Boolean, onChange: (AssistantPersona) -> Unit) {
    val tokens = LocalPpmTokens.current
    val forms = value.addressForms
    fun setForm(i: Int, next: AssistantAddressForm) = onChange(value.copy(addressForms = forms.mapIndexed { idx, f -> if (idx == i) next else f }))
    Column(Modifier.fillMaxWidth().testTag("asst-persona"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        AsstHeader("Name and personality", "How the Assistant talks to you. This changes only its voice: every rule, approval and limit stays the same.")
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText("Name", style = asstNote())
            SettingsTextInput(value.name, { onChange(value.copy(name = it.take(PERSONA_NAME_MAX_CHARS))) }, "PPM Assistant", Modifier.fillMaxWidth().testTag("asst-persona-name"))
            BasicText("Shown on its window, its cards and its Telegram messages. Empty keeps “PPM Assistant”.", style = asstNote())
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                BasicText("Ways to address you", style = asstNote())
                BasicText("It picks one by the moment — say when each fits — and keeps it for the whole message.", style = asstNote())
            }
            if (forms.isEmpty()) BasicText("None yet: it addresses you however it sees fit.", style = asstNote())
            forms.forEachIndexed { i, form ->
                val shape = RoundedCornerShape(8.dp)
                Column(
                    Modifier.fillMaxWidth().cssBorder(tokens.border.color, shape).padding(8.dp).testTag("asst-address-form-$i"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                        LabeledInput("Calls you", form.user, "anh", Modifier.weight(1f)) { setForm(i, form.copy(user = it.take(PERSONA_ADDRESS_FIELD_MAX_CHARS))) }
                        LabeledInput("Calls itself", form.self, "em", Modifier.weight(1f)) { setForm(i, form.copy(self = it.take(PERSONA_ADDRESS_FIELD_MAX_CHARS))) }
                        AsstIconButton(ProductIcon.Trash2, "Remove form of address ${i + 1}", danger = true, enabled = enabled) {
                            onChange(value.copy(addressForms = forms.filterIndexed { idx, _ -> idx != i }))
                        }
                    }
                    LabeledInput("When", form.whenToUse, "e.g. urgent news, asking for approval", Modifier.fillMaxWidth()) {
                        setForm(i, form.copy(whenToUse = it.take(PERSONA_ADDRESS_WHEN_MAX_CHARS)))
                    }
                }
            }
            SettingsButton(
                "+ Add a way to address you",
                enabled = enabled && forms.size < PERSONA_MAX_ADDRESS_FORMS,
                modifier = Modifier.testTag("asst-add-address-form"),
            ) { onChange(value.copy(addressForms = forms + AssistantAddressForm())) }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText("Personality", style = asstNote())
            SettingsTextInput(
                value.soul,
                { onChange(value.copy(soul = it)) },
                "For example: cheerful and warm, jokes a little when things go well, serious and brief when something breaks.",
                Modifier.fillMaxWidth().heightIn(min = 88.dp).testTag("asst-persona-soul"),
                singleLine = false,
            )
            val over = value.soul.length > PERSONA_SOUL_MAX_CHARS
            BasicText(
                "${count(value.soul.length)} / ${count(PERSONA_SOUL_MAX_CHARS)} characters",
                style = ppmText(12f).copy(color = (if (over) tokens.error else tokens.text3).color),
            )
        }
    }
}

@Composable
private fun LabeledInput(label: String, value: String, placeholder: String, modifier: Modifier, onChange: (String) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText(label, style = ppmText(11f).copy(color = LocalPpmTokens.current.text3.color))
        SettingsTextInput(value, onChange, placeholder, Modifier.fillMaxWidth())
    }
}

/**
 * `AssistantLegacyMemories`: what the old PPMBot remembered, shown beside the instructions. None is
 * used unless the user copies it into the unsaved draft; hidden when there is nothing to show.
 */
@Composable
private fun LegacyMemories(api: ApiClient, instructions: String, enabled: Boolean, onCopy: (String) -> Unit) {
    val tokens = LocalPpmTokens.current
    var memories by remember(api) { mutableStateOf<List<LegacyMemory>>(emptyList()) }
    var open by remember { mutableStateOf(false) }
    LaunchedEffect(api) {
        memories = try {
            api.legacyMemories()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    if (memories.isEmpty()) return
    val shape = RoundedCornerShape(8.dp)
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).cssBorder(tokens.border.color, shape).testTag("assistant-legacy-memories")) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).ppmClickable(onClickLabel = if (open) "Hide" else "Show") { open = !open }.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                BasicText("Remembered by PPMBot (${memories.size})", style = asstBody())
                BasicText("Written by the old bot's AI, so none is used unless you copy it into your instructions.", style = asstNote())
            }
            PpmIcon(if (open) ProductIcon.ChevronUp else ProductIcon.ChevronDown, 16.dp, tokens.text3.color)
        }
        if (open) {
            memories.forEach { m ->
                AsstDivider()
                val copied = m.content in instructions
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        BasicText(m.content, style = asstBody())
                        val where = listOfNotNull(m.category.takeIf { it.isNotEmpty() }, m.project.takeIf { it != "_global" }).joinToString(" · ")
                        if (where.isNotEmpty()) BasicText(where, style = asstNote())
                    }
                    Box(Modifier.testTag("asst-memory-copy-" + m.id)) {
                        SettingsButton(if (copied) "Copied" else "Copy to instructions", enabled = enabled && !copied) { onCopy(m.content) }
                    }
                }
            }
        }
    }
}

/**
 * `AssistantPermissionsSettings`: the mode first — Full is like a chat in bypass mode for turns the
 * user starts, Ask shows a card before each change, with the switches below as its finer settings.
 * Each control saves as it changes; choosing Full and turning "act on its own" on ask first. The
 * head's quick switch changes the same mode and this card follows it.
 */
@Composable
private fun PermissionsCard(model: AppModel, api: ApiClient) {
    val scope = rememberCoroutineScope()
    val store = model.assistant.store
    // Read again when the Assistant's settings change elsewhere (its settings tools, another device).
    val reloads = model.liveSync.revision(listOf("assistant"))
    var readonly by remember(api) { mutableStateOf<Boolean?>(null) }
    var actOnOwn by remember(api) { mutableStateOf(false) }
    var looser by remember(api) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var dbWrite by remember(api) { mutableStateOf<List<Int>>(emptyList()) }
    var loadedMode by remember(api) { mutableStateOf<String?>(null) }
    var error by remember(api) { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<String?>(null) }
    fun take(s: dev.ohmyoops.ppm.protocol.AssistantSettingsView) {
        readonly = s.autoReadonlyCommands
        actOnOwn = s.actOnOwn
        looser = s.looser
        dbWrite = s.dbWriteConnections
        loadedMode = s.permissionMode
    }
    LaunchedEffect(api, reloads) {
        try {
            take(api.assistantSettings().settings)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "Could not load the Assistant's settings"
        }
    }
    val storeMode = store?.view?.collectAsState()?.value?.permissionMode
    val mode = storeMode ?: loadedMode
    fun save(key: String, on: Boolean) {
        saving = true
        scope.launch {
            try {
                take(api.patchAssistantSettings(buildJsonObject { put(key, on) }).settings)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage("Could not save", e.message))
            } finally {
                saving = false
            }
        }
    }
    fun choose(next: String) {
        if (next == mode) return
        if (next == "full") {
            confirming = "full"
            return
        }
        setMode(scope, model, api, next) { loadedMode = it }
    }
    val current = readonly
    Box(Modifier.testTag("assistant-permissions")) {
        if (current == null || mode == null) {
            AsstLoading(error)
        } else {
            val full = mode == "full"
            AsstCard(ProductIcon.ShieldCheck, "Permissions") {
                AsstLine(MODE_LABEL, if (mode == "unset") MODE_UNSET_HINT + " " + MODE_HINTS.getValue("ask") else MODE_HINTS.getValue(mode)) {
                    Row(Modifier.testTag("assistant-mode"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModeOption("full", "Full", ProductIcon.Zap, mode == "full") { choose("full") }
                        ModeOption("ask", "Ask", ProductIcon.Hand, mode == "ask") { choose("ask") }
                    }
                }
                if (full) {
                    AsstDivider()
                    DbWriteConnections(model, api, dbWrite) { dbWrite = it }
                }
                AsstDivider()
                AsstLine(READONLY_COMMANDS_LABEL, READONLY_COMMANDS_HINT) {
                    Box(Modifier.testTag("asst-readonly-switch")) { PpmSwitch(current, { save("auto_readonly_commands", it) }, enabled = !saving) }
                }
                AsstDivider()
                AsstLine(ACT_ON_OWN_LABEL, if (full) ACT_ON_OWN_IN_FULL_HINT else ACT_ON_OWN_HINT) {
                    Box(Modifier.testTag("asst-act-on-own-switch")) {
                        PpmSwitch(full || actOnOwn, { on -> if (on) confirming = "act_on_own" else save("act_on_own", false) }, enabled = !saving && !full)
                    }
                }
                // A Full-only switch left on stays in sight in Ask mode: Full would apply it again.
                for (row in LOOSER_SWITCHES) {
                    val on = looser[row.key] ?: continue
                    if (!full && row.fullOnly && !on) continue
                    AsstDivider()
                    AsstLine(row.label, if (!full && row.fullOnly) row.hint + " " + FULL_ONLY_IN_ASK_NOTE else row.hint) {
                        Box(Modifier.testTag("asst-" + row.key + "-switch")) {
                            PpmSwitch(on, { next -> if (next) confirming = row.key else save(row.key, false) }, enabled = !saving)
                        }
                    }
                }
            }
        }
    }
    LOOSER_SWITCHES.find { it.key == confirming }?.let { row ->
        AsstConfirm(row.label + "?", row.confirm, "Turn on", onClose = { confirming = null }) {
            confirming = null
            save(row.key, true)
        }
    }
    when (confirming) {
        "act_on_own" -> AsstConfirm("$ACT_ON_OWN_LABEL?", ACT_ON_OWN_CONFIRM, "Turn on", onClose = { confirming = null }) {
            confirming = null
            save("act_on_own", true)
        }
        "full" -> AsstConfirm(FULL_MODE_CONFIRM_TITLE, FULL_MODE_CONFIRM, "Use Full", onClose = { confirming = null }) {
            confirming = null
            setMode(scope, model, api, "full") { loadedMode = it }
        }
    }
}

/** Saves Full or Ask: through the Assistant's store when there is one, so its head follows at once. */
private fun setMode(scope: kotlinx.coroutines.CoroutineScope, model: AppModel, api: ApiClient, mode: String, saved: (String) -> Unit) {
    scope.launch {
        val store = model.assistant.store
        val error = if (store != null) {
            store.setPermissionMode(mode).also { if (it == null) saved(mode) }
        } else {
            try {
                saved(api.patchAssistantSettings(buildJsonObject { put("permission_mode", mode) }).settings.permissionMode)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: e.toString()
            }
        }
        if (error != null) model.toast(ErrorToastMessage("Could not save", error))
    }
}

/** One of the mode's two buttons: the chip row's height, the chosen one in the accent (`modeButton`). */
@Composable
private fun ModeOption(value: String, label: String, icon: ProductIcon, chosen: Boolean, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = dev.ohmyoops.ppm.design.LocalPpmMobile.current
    val shape = RoundedCornerShape(999.dp)
    Row(
        Modifier
            .testTag("asst-mode-" + value)
            .heightIn(min = if (mobile) 26.dp else 28.dp)
            .then(if (chosen) Modifier.background(tokens.accent.opacity(0.1).color, shape) else Modifier)
            .cssBorder((if (chosen) tokens.accent else tokens.border).color, shape)
            .ppmClickable(shape = shape, onClick = onClick)
            .semantics {
                role = Role.RadioButton
                selected = chosen
            }
            .padding(horizontal = if (mobile) 5.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val ink = if (chosen) tokens.text else tokens.text2
        PpmIcon(icon, 14.dp, ink.color)
        BasicText(label, style = ppmText(11.5f, FontWeight.Medium).copy(color = ink.color))
    }
}

/**
 * `AssistantDbWriteConnections`: under Full mode, the saved connections the Assistant may write to
 * without a card. Only connections open to the AI chat are listed; a read-only one is shown and
 * cannot be ticked. Each tick saves at once.
 */
@Composable
private fun DbWriteConnections(model: AppModel, api: ApiClient, ticked: List<Int>, onSaved: (List<Int>) -> Unit) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    var connections by remember(api) { mutableStateOf<List<dev.ohmyoops.ppm.state.database.TreeConnection>?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(api) {
        connections = try {
            dev.ohmyoops.ppm.state.database.parseTreeConnections(api.dbConnections()).filter { it.aiAccess != 0 }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    fun toggle(id: Int, on: Boolean) {
        val next = if (on) (ticked + id).distinct() else ticked - id
        saving = true
        scope.launch {
            try {
                onSaved(api.patchAssistantSettings(buildJsonObject { put("db_write_connections", JsonArray(next.map(::JsonPrimitive))) }).settings.dbWriteConnections)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.toast(ErrorToastMessage("Could not save", e.message))
            } finally {
                saving = false
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).testTag("assistant-db-write"), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        BasicText(DB_WRITE_LABEL, style = asstBody())
        BasicText(DB_WRITE_HINT, style = asstNote())
        val list = connections ?: return@Column
        if (list.isEmpty()) {
            BasicText("No saved connection is open to the AI chat.", Modifier.padding(top = 8.dp), style = asstNote())
            return@Column
        }
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (c in list) {
                val readonlyConn = c.readonly == 1
                val on = !readonlyConn && c.id in ticked
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (dev.ohmyoops.ppm.design.LocalPpmMobile.current) 26.dp else 24.dp)
                        .ppmClickable(enabled = !readonlyConn && !saving) { toggle(c.id, !on) }
                        .semantics {
                            role = Role.Checkbox
                            selected = on
                        }
                        .testTag("db-write-" + c.id),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val box = RoundedCornerShape(3.dp)
                    Box(
                        Modifier
                            .size(14.dp)
                            .then(if (on) Modifier.background(tokens.accent.color, box) else Modifier)
                            .cssBorder((if (on) tokens.accent else tokens.border).color, box)
                            .alpha(if (readonlyConn) 0.5f else 1f),
                        contentAlignment = Alignment.Center,
                    ) { if (on) PpmIcon(ProductIcon.Check, 10.dp, tokens.accentFg.color) }
                    val meta = listOfNotNull(c.type, c.groupName, if (readonlyConn) "read-only" else null).joinToString(" · ")
                    BasicText(
                        androidx.compose.ui.text.buildAnnotatedString {
                            append(c.name)
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = tokens.text3.color))
                            append(" · $meta")
                            pop()
                        },
                        Modifier.weight(1f),
                        style = ppmText(12f).copy(color = tokens.text.color),
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
