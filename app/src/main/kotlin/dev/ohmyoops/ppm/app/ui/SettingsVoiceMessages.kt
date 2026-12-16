package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.putVoiceSettings
import dev.ohmyoops.ppm.client.voiceSettings
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.Rgba
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.webTitle
import dev.ohmyoops.ppm.protocol.ASSISTANT_PROJECT_NAME
import dev.ohmyoops.ppm.protocol.BlockedWord
import dev.ohmyoops.ppm.protocol.LearnedWord
import dev.ohmyoops.ppm.protocol.LearningPair
import dev.ohmyoops.ppm.protocol.PromptWord
import dev.ohmyoops.ppm.protocol.VoiceMessage
import dev.ohmyoops.ppm.protocol.VoiceSettingsPatch
import dev.ohmyoops.ppm.protocol.VoiceSettingsView
import dev.ohmyoops.ppm.protocol.VoiceSurface
import dev.ohmyoops.ppm.protocol.VoiceTranscriptFix
import dev.ohmyoops.ppm.state.VoiceSettingsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant

/** `TRANSCRIPT_FIX_NOTE`. */
internal const val TRANSCRIPT_FIX_NOTE =
    "As heard: Whisper's text goes as it is, with the words it misheard for you before attached for the AI that reads it — about 3 s sooner, no extra call. Claude Haiku: one call per message on your Claude account fixes misheard words and punctuation first, reading the last 8 messages, memory, CLAUDE.md and your word lists."

/**
 * Settings → Voice, the voice-message half (`voice-message-settings.tsx`): the feature's switch,
 * whether the transcript waits to be read, what each surface does with misheard words, the word
 * lists and self-learning. Every change is saved at once; the server answers with the whole state,
 * which replaces this one's. A PPM without the routes shows nothing here, and the rest stays.
 */
@Composable
internal fun VoiceMessageSettings(model: AppModel, onEnabledChange: (Boolean) -> Unit) {
    val api = model.api
    val projectNames = model.projects.map { it.name }.filter { it != ASSISTANT_PROJECT_NAME }
    var project by remember(api) {
        mutableStateOf(model.selectedProject?.takeIf { it != ASSISTANT_PROJECT_NAME } ?: projectNames.firstOrNull() ?: ASSISTANT_PROJECT_NAME)
    }
    var view by remember(api) { mutableStateOf<VoiceSettingsView?>(null) }
    var unavailable by remember(api) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val enabledChange by rememberUpdatedState(onEnabledChange)

    LaunchedEffect(api, project, model.voiceMessages.revision) {
        val client = api ?: return@LaunchedEffect
        try {
            view = client.voiceSettings(project)
            unavailable = false
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            unavailable = true
        }
    }
    LaunchedEffect(view?.enabled) { view?.let { enabledChange(it.enabled) } }

    fun save(patch: VoiceSettingsPatch) {
        val client = api ?: return
        busy = true
        model.scope.launch {
            try {
                val next = client.putVoiceSettings(patch.copy(project = project))
                view = next
                model.voiceMessages.changed(next, project)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                model.toast(ErrorToastMessage("Could not save the voice settings", (error as? PpmError)?.message ?: error.message ?: error.toString()))
            } finally {
                busy = false
            }
        }
    }

    val current = view
    if (unavailable || current == null) return
    val projectLabel = if (project == ASSISTANT_PROJECT_NAME) "PPM Assistant" else project
    val projectSelect: @Composable () -> Unit = {
        NativeSelect(
            project,
            projectNames.map { SelectOption(it, it) } + SelectOption(ASSISTANT_PROJECT_NAME, "PPM Assistant"),
            onChange = { project = it },
            modifier = Modifier.widthIn(max = 200.dp).semantics { contentDescription = "Project" },
        )
    }
    Column(Modifier.testTag("voice-message-settings"), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        VoiceGroup("Voice messages") {
            VoiceSwitchRow(
                "Voice messages",
                "The mic in the chat box records a message and Whisper turns it into text on this host. Off: the mic dictates into the box as before.",
                current.enabled, busy,
            ) { save(VoiceSettingsPatch(enabled = it)) }
            if (current.enabled) {
                RowDivider()
                VoiceSwitchRow(
                    "Read the transcript before it is sent",
                    "Off: the transcript goes to the AI as soon as it is ready. When the clean-up fails it always waits for you.",
                    current.reviewBeforeSend, busy,
                ) { save(VoiceSettingsPatch(reviewBeforeSend = it)) }
                RowDivider()
                TranscriptFixRows(current.transcriptFix, busy) { surface, fix -> save(VoiceSettingsPatch(transcriptFix = mapOf(surface to fix))) }
                if (current.haikuInUse) {
                    RowDivider()
                    VoiceSwitchRow(
                        "Fix Vietnamese words by context",
                        "The clean-up also fixes ordinary words Whisper misheard (\"ta lệnh\" → \"ra lệnh\") when the sentence makes the meaning clear. The Telegram card lists every word it changed.",
                        current.vietnameseFixes, busy,
                    ) { save(VoiceSettingsPatch(vietnameseFixes = it)) }
                }
                RowDivider()
                VoiceInfoRow("Longest recording", value = VoiceMessage.formatDuration(VoiceMessage.MAX_SECONDS))
                if (!current.whisperReady) RowDivider()
                if (!current.whisperReady) VoiceInfoRow("Whisper", note = "Not installed on this host yet. Install it below; until then the mic offers the install.")
            }
        }
        if (current.enabled) {
            VoiceGroup("Words · all projects", bare = true) {
                VoiceWordsEditor(current.words, emptyList(), "Add a word or name…", busy, onWordsChange = { save(VoiceSettingsPatch(words = it)) })
            }
            VoiceGroup("Words · project", bare = true, trailing = projectSelect) {
                VoiceWordsEditor(
                    current.projectWords,
                    // With self-learning on, learned words have their own list (with Undo) further down.
                    if (current.selfLearning) emptyList() else current.projectLearned,
                    "Add a word for $projectLabel…",
                    busy,
                    onWordsChange = { save(VoiceSettingsPatch(projectWords = it)) },
                    onRemoveLearned = { save(VoiceSettingsPatch(removeLearned = listOf(it))) },
                )
            }
            VoiceSelfLearning(current, busy, projectSelect, ::save)
        }
    }
}

/** A group's small capitals title over its card, or over [content] as it is when [bare]. */
@Composable
internal fun VoiceGroup(title: String, bare: Boolean = false, trailing: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    Column {
        Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(
                title.uppercase(),
                style = ppmText(11f, FontWeight.SemiBold, lineHeight = 16f).copy(color = tokens.text3.color, letterSpacing = 0.55.sp),
            )
            trailing?.invoke()
        }
        if (bare) content() else VoiceCard { content() }
    }
}

/** `divide-y divide-border-soft rounded-xl border border-border bg-panel`. */
@Composable
internal fun VoiceCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(12.dp)
    Column(modifier.fillMaxWidth().clip(shape).background(tokens.panel.color).cssBorder(tokens.border.color, shape)) { content() }
}

@Composable
internal fun RowDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(LocalPpmTokens.current.borderSoft.color))
}

/** `SwitchRow`: the label and its note, the switch at the end; the label flips it. */
@Composable
internal fun VoiceSwitchRow(label: String, note: String?, checked: Boolean, busy: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val tokens = LocalPpmTokens.current
    val target = rememberLabelTarget()
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            Modifier
                .weight(1f)
                .ppmClickable(enabled = enabled && !busy, pressedColor = Color.Transparent, onClickLabel = label) { target.activate() }
                .padding(vertical = 12.dp),
        ) {
            BasicText(label, style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text.color))
            if (note != null) BasicText(note, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
        }
        PpmSwitch(checked, onChange, enabled = enabled && !busy, label = target)
    }
}

@Composable
internal fun VoiceInfoRow(label: String, value: String? = null, note: String? = null) {
    val tokens = LocalPpmTokens.current
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicText(label, style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text.color))
            if (note != null) BasicText(note, style = ppmText(12f, lineHeight = 19.5f).copy(color = tokens.text2.color))
        }
        if (value != null) BasicText(value, style = ppmText(12f, kind = FontKind.MONO, lineHeight = 16f).copy(color = tokens.text2.color))
    }
}

/** `VoiceTranscriptFixRows`: the chat box and Telegram, each "As heard, with hints" or "Tidy with Claude Haiku". */
@Composable
private fun TranscriptFixRows(value: Map<VoiceSurface, VoiceTranscriptFix>, busy: Boolean, onChange: (VoiceSurface, VoiceTranscriptFix) -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag("voice-transcript-fix"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column {
            BasicText("Misheard words", style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text.color))
            BasicText(TRANSCRIPT_FIX_NOTE, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
        }
        for ((surface, label) in listOf(VoiceSurface.COMPOSER to "Chat box", VoiceSurface.TELEGRAM to "Telegram")) {
            val choices: @Composable (Modifier) -> Unit = { m ->
                Row(m, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((fix, text) in listOf(VoiceTranscriptFix.HINTS to "As heard, with hints", VoiceTranscriptFix.HAIKU to "Tidy with Claude Haiku")) {
                        val on = value[surface] == fix
                        val shape = RoundedCornerShape(8.dp)
                        Box(
                            Modifier
                                .weight(1f)
                                .height(if (mobile) 44.dp else 32.dp)
                                .alpha(if (busy) 0.6f else 1f)
                                .clip(shape)
                                .background((if (on) tokens.accentWash else tokens.panel).color)
                                .cssBorder((if (on) tokens.accentWashBorder else tokens.border).color, shape)
                                .ppmClickable(enabled = !busy, hoverColor = tokens.surfaceHover.color, shape = shape, onClickLabel = "$label: $text") { if (!on) onChange(surface, fix) }
                                .semantics { contentDescription = "$label: $text" + if (on) " (selected)" else "" }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                text,
                                style = ppmText(12.5f, if (on) FontWeight.Medium else FontWeight.Normal, lineHeight = 16f).copy(color = (if (on) tokens.text else tokens.text2).color),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            val labelText: @Composable (Modifier) -> Unit = { m ->
                BasicText(label, m, style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text2.color))
            }
            if (mobile) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    labelText(Modifier)
                    choices(Modifier.fillMaxWidth())
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    labelText(Modifier.width(80.dp))
                    choices(Modifier.weight(1f))
                }
            }
        }
    }
}

/** `VoiceWordsEditor`: the words as removable chips, learned ones apart with a sparkle and what was heard, and an add field. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceWordsEditor(
    words: List<String>,
    learned: List<LearnedWord>,
    placeholder: String,
    busy: Boolean,
    onWordsChange: (List<String>) -> Unit,
    onRemoveLearned: ((String) -> Unit)? = null,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    var draft by remember { mutableStateOf("") }
    fun add() {
        val next = VoiceSettingsText.addWord(words, draft)
        draft = ""
        if (next != null) onWordsChange(next)
    }
    VoiceCard {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(if (mobile) 20.dp else 6.dp),
        ) {
            if (words.isEmpty() && learned.isEmpty()) BasicText("No words yet.", style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color))
            for (word in learned) {
                WordChip(tokens.accent2.opacity(0.1), tokens.accent2.opacity(0.4)) {
                    PpmIcon(ProductIcon.Sparkles, 12.dp, tokens.accent2.color, Modifier.semantics { contentDescription = "Learned" })
                    BasicText(word.word, style = ppmText(12.5f, kind = FontKind.MONO, lineHeight = 18f).copy(color = tokens.text.color))
                    if (word.from.isNotEmpty()) BasicText("← ${word.from}", style = ppmText(11f, lineHeight = 16f).copy(color = tokens.text3.color))
                    if (onRemoveLearned != null) RemoveWord("Remove learned word ${word.word}", busy) { onRemoveLearned(word.word) }
                }
            }
            for (word in words) {
                WordChip(tokens.panel2, tokens.borderSoft) {
                    BasicText(word, style = ppmText(12.5f, kind = FontKind.MONO, lineHeight = 18f).copy(color = tokens.text.color))
                    RemoveWord("Remove $word", busy) { onWordsChange(words.filter { it != word }) }
                }
            }
        }
        if (learned.isNotEmpty()) {
            Row(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PpmIcon(ProductIcon.Sparkles, 12.dp, tokens.accent2.color)
                BasicText("learned from your corrections", style = ppmText(11.5f, lineHeight = 16f).copy(color = tokens.text3.color))
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SettingsTextInput(
                draft,
                { draft = it },
                placeholder,
                Modifier.weight(1f).heightIn(min = if (mobile) 44.dp else 34.dp).semantics { contentDescription = placeholder },
            )
            SettingsActionButton("Add", outline = true, icon = ProductIcon.Plus, enabled = !busy && draft.isNotBlank(), minHeight = if (mobile) 44.dp else 34.dp, onClick = ::add)
        }
    }
}

@Composable
private fun WordChip(fill: Rgba, border: Rgba, content: @Composable () -> Unit) {
    val shape = CircleShape
    Row(
        Modifier.clip(shape).background(fill.color).cssBorder(border.color, shape).padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) { content() }
}

/** The chip's ×: 18 dp of ink in a 44 dp touch row. */
@Composable
private fun RemoveWord(label: String, busy: Boolean, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    Box(
        Modifier
            .size(18.dp)
            .alpha(if (busy) 0.5f else 1f)
            .clip(CircleShape)
            .webTitle(label)
            .ppmClickable(enabled = !busy, hoverColor = tokens.surfaceHover.color, shape = CircleShape, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { PpmIcon(ProductIcon.X, 12.dp, tokens.text3.color) }
}

/** `VoiceSelfLearningSettings`: the switch and its parts, the prompt Whisper hears first, the learned words with Undo. */
@Composable
private fun VoiceSelfLearning(view: VoiceSettingsView, busy: Boolean, projectSelect: @Composable () -> Unit, save: (VoiceSettingsPatch) -> Unit) {
    val on = view.selfLearning
    val haiku = view.haikuInUse
    VoiceGroup("Self-learning") {
        VoiceSwitchRow(
            "Learn your words by itself",
            "Without anyone editing a transcript, PPM picks up names and task codes for Whisper and learns a word once the clean-up or the chat's AI has read it the same way a few times. Learned words work at once; undo any of them below.",
            on, busy,
        ) { save(VoiceSettingsPatch(selfLearning = it)) }
        if (on) {
            RowDivider()
            VoiceSwitchRow(
                "Pick up words from the project",
                "Project and chat names, recent task codes and titles, and CLAUDE.md terms, refreshed once a day. A project gets only its own words; the PPM Assistant gets every project's.",
                view.learnAutoVocabulary, busy,
            ) { save(VoiceSettingsPatch(learnAutoVocabulary = it)) }
            RowDivider()
            VoiceSwitchRow(
                "Learn from the clean-up's corrections",
                if (haiku) {
                    "A word the clean-up fixed the same way in three messages (two when the project already uses it) is learned, and one nobody says for 30 days leaves the list by itself. No extra Haiku call."
                } else {
                    "Needs the Haiku clean-up, which neither the chat box nor Telegram uses."
                },
                view.learnFromCleanup && haiku, busy, enabled = haiku,
            ) { save(VoiceSettingsPatch(learnFromCleanup = it)) }
            RowDivider()
            VoiceSwitchRow(
                "Learn from how the AI read your words",
                "A voice message sent as heard asks the AI to open its answer with \"Hiểu là: heard → meant\" when it read a word differently. The same reading in three messages is learned, and one nobody says for 30 days leaves the list by itself. No extra AI call.",
                view.learnFromChat, busy,
            ) { save(VoiceSettingsPatch(learnFromChat = it)) }
            RowDivider()
            VoiceSwitchRow(
                "Weekly summary",
                "Monday's morning digest lists the words learned that week. It asks nothing; undo here any time.",
                view.weeklySummary, busy,
            ) { save(VoiceSettingsPatch(weeklySummary = it)) }
        }
    }
    if (!on) return
    VoiceGroup("What Whisper hears first", bare = true, trailing = projectSelect) {
        PromptPreview(view.whisperPrompt, view.whisperPromptMaxChars)
    }
    VoiceGroup("Learned words · this project", bare = true) {
        LearnedWordsList(
            view.projectLearned, view.projectBlocked, view.projectLearning, busy,
            onUndo = { save(VoiceSettingsPatch(removeLearned = it)) },
            onRestore = { save(VoiceSettingsPatch(restoreBlocked = listOf(it))) },
            onSkip = { save(VoiceSettingsPatch(skipLearning = listOf(it))) },
        )
    }
}

/** `SOURCE_STYLE`: each prompt source's label and dot. */
@Composable
private fun sourceStyle(source: String): Triple<String, Rgba, Rgba> {
    val tokens = LocalPpmTokens.current
    return when (source) {
        "typed" -> Triple("your words", tokens.warning, tokens.text)
        "learned" -> Triple("learned", tokens.accent2, tokens.text)
        else -> Triple("picked up", tokens.accent, tokens.text2)
    }
}

/** `PromptPreview`: the words Whisper is given, coloured by where each came from, and how much of the limit they take. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromptPreview(words: List<PromptWord>, max: Int) {
    val tokens = LocalPpmTokens.current
    val sources = listOf("typed", "learned", "picked")
    val styles = sources.associateWith { sourceStyle(it) }
    VoiceCard(Modifier.testTag("voice-prompt-preview")) {
        val text = if (words.isEmpty()) {
            androidx.compose.ui.text.AnnotatedString("Nothing yet: add words above, or wait for the first picked-up list.")
        } else {
            androidx.compose.ui.text.buildAnnotatedString {
                words.forEachIndexed { i, w ->
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = styles.getValue(w.source).third.color))
                    append(w.word)
                    if (i < words.lastIndex) append(", ")
                    pop()
                }
            }
        }
        BasicText(
            text,
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = ppmText(12f, kind = FontKind.MONO, lineHeight = 19.5f).copy(color = if (words.isEmpty()) tokens.text3.color else tokens.text.color),
        )
        RowDivider()
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText("${VoiceSettingsText.promptChars(words)} / $max characters", style = ppmText(12f, kind = FontKind.MONO, lineHeight = 16f).copy(color = tokens.text2.color))
            Row(Modifier.widthIn(min = 96.dp).weight(1f).height(6.dp).clip(CircleShape).background(tokens.panel2.color)) {
                for (source in sources) {
                    val share = VoiceSettingsText.promptShare(words, source, max).coerceIn(0.0, 1.0).toFloat()
                    if (share > 0f) Box(Modifier.weight(share).fillMaxHeight().background(styles.getValue(source).second.color))
                }
                val rest = 1f - sources.sumOf { VoiceSettingsText.promptShare(words, it, max).coerceIn(0.0, 1.0) }.toFloat()
                if (rest > 0f) Box(Modifier.weight(rest))
            }
            for (source in sources) {
                val (label, dot) = styles.getValue(source)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(dot.color))
                    BasicText(label, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color))
                }
            }
        }
    }
}

private enum class LearnedTab { WEEK, ALL, LEARNING, UNDONE }

/** `VoiceLearnedWordsList`: the project's learned words by tab, each with Undo; undone ones with Restore; pairs being counted with "Don't learn". */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LearnedWordsList(
    learned: List<LearnedWord>,
    blocked: List<BlockedWord>,
    learning: List<LearningPair>,
    busy: Boolean,
    onUndo: (List<String>) -> Unit,
    onRestore: (String) -> Unit,
    onSkip: (String) -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    var tab by remember { mutableStateOf(LearnedTab.WEEK) }
    val now = remember(learned, blocked) { Instant.now() }
    val newestFirst = learned.sortedByDescending { it.at }
    val week = newestFirst.filter { VoiceSettingsText.learnedThisWeek(it, now) }
    val today = VoiceSettingsText.learnedToday(learned, now)
    val shown = if (tab == LearnedTab.WEEK) week else newestFirst
    VoiceCard(Modifier.testTag("voice-learned-list")) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            TabButton("This week · ${week.size}", tab == LearnedTab.WEEK) { tab = LearnedTab.WEEK }
            TabButton("All · ${learned.size}", tab == LearnedTab.ALL) { tab = LearnedTab.ALL }
            TabButton("Learning · ${learning.size}", tab == LearnedTab.LEARNING) { tab = LearnedTab.LEARNING }
            TabButton("Undone · ${blocked.size}", tab == LearnedTab.UNDONE) { tab = LearnedTab.UNDONE }
            if (tab == LearnedTab.WEEK || tab == LearnedTab.ALL) {
                SettingsActionButton(
                    "Undo everything learned today" + if (today.isNotEmpty()) " (${today.size})" else "",
                    if (mobile) Modifier.fillMaxWidth() else Modifier,
                    outline = true,
                    enabled = !busy && today.isNotEmpty(),
                    minHeight = if (mobile) 44.dp else 30.dp,
                ) { onUndo(today) }
            }
        }
        RowDivider()
        when (tab) {
            LearnedTab.LEARNING -> if (learning.isEmpty()) {
                EmptyNote("Nothing being learned. A word the clean-up or the chat's AI read differently is counted here until it is learned.")
            } else {
                for ((i, pair) in learning.withIndex()) {
                    if (i > 0) RowDivider()
                    LearnedRow(pair.to, pair.from, VoiceSettingsText.learningLabel(pair), if (pair.source == "chat") tokens.info else tokens.accent2, "seen ${VoiceSettingsText.learnedWhen(pair.at, now)}") {
                        SettingsActionButton("Don't learn", Modifier.semantics { contentDescription = "Don't learn ${pair.to}" }, outline = true, enabled = !busy, minHeight = if (mobile) 44.dp else 30.dp) { onSkip(pair.to) }
                    }
                }
            }
            LearnedTab.UNDONE -> if (blocked.isEmpty()) {
                EmptyNote("Nothing undone. A word you undo stays here, and is never learned again until you restore it.")
            } else {
                for ((i, word) in blocked.sortedByDescending { it.at }.withIndex()) {
                    if (i > 0) RowDivider()
                    LearnedRow(
                        word.word, word.from,
                        if (word.stillLearning) "not learned · Restore counts it again" else "undone · never again",
                        null,
                        "${if (word.stillLearning) "stopped" else "undone"} ${VoiceSettingsText.learnedWhen(word.at, now)}",
                        dim = true,
                    ) {
                        SettingsActionButton("Restore", outline = true, enabled = !busy, minHeight = if (mobile) 44.dp else 30.dp) { onRestore(word.word) }
                    }
                }
            }
            else -> if (shown.isEmpty()) {
                EmptyNote(
                    if (tab == LearnedTab.WEEK) "Nothing learned this week."
                    else "Nothing learned yet. Words appear here once the clean-up or the chat's AI has read them the same way a few times, or when you correct a transcript.",
                )
            } else {
                for ((i, word) in shown.withIndex()) {
                    if (i > 0) RowDivider()
                    val tone = when (word.source) {
                        "cleanup" -> tokens.accent2
                        "chat" -> tokens.info
                        else -> tokens.warning
                    }
                    LearnedRow(word.word, word.from, VoiceSettingsText.sourceLabel(word), tone, VoiceSettingsText.learnedDates(word, now).first) {
                        SettingsActionButton(
                            "Undo",
                            Modifier.semantics { contentDescription = "Undo learned word ${word.word}" },
                            outline = true,
                            icon = ProductIcon.Undo2,
                            enabled = !busy,
                            minHeight = if (mobile) 44.dp else 30.dp,
                        ) { onUndo(listOf(word.word)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun TabButton(label: String, active: Boolean, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .height(if (LocalPpmMobile.current) 44.dp else 30.dp)
            .clip(shape)
            .background(if (active) tokens.panel2.color else Color.Transparent)
            .ppmClickable(shape = shape, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(label, style = ppmText(12.5f, lineHeight = 16f).copy(color = (if (active) tokens.text else tokens.text2).color), maxLines = 1)
    }
}

@Composable
private fun EmptyNote(text: String) {
    BasicText(text, Modifier.padding(16.dp), style = ppmText(12f, lineHeight = 19.5f).copy(color = LocalPpmTokens.current.text3.color))
}

/** One learned word: the word, what was heard struck through, its badge and when, and its button. */
@Composable
private fun LearnedRow(word: String, heard: String, badge: String, tone: Rgba?, whenText: String, dim: Boolean = false, action: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    val textColor = if (dim) tokens.textDim else tokens.text
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(word, style = ppmText(14f, FontWeight.SemiBold, lineHeight = 20f).copy(color = textColor.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(
                heard,
                style = ppmText(12.5f, lineHeight = 16f).copy(color = tokens.text3.color, textDecoration = TextDecoration.LineThrough),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val color = tone ?: tokens.text3
                val border = tone?.opacity(0.4) ?: tokens.border
                BasicText(
                    badge,
                    Modifier.clip(CircleShape).cssBorder(border.color, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                    style = ppmText(10.5f, lineHeight = 14f).copy(color = color.color),
                    maxLines = 1,
                )
                BasicText(whenText, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color))
            }
        }
        action()
    }
}
