package dev.ohmyoops.ppm.app.ui

import android.media.MediaPlayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.installTts
import dev.ohmyoops.ppm.client.previewTts
import dev.ohmyoops.ppm.client.putVoiceReplySettings
import dev.ohmyoops.ppm.client.ttsStatus
import dev.ohmyoops.ppm.client.uninstallTts
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.TtsModel
import dev.ohmyoops.ppm.protocol.TtsStatus
import dev.ohmyoops.ppm.protocol.voiceReplyPatch
import dev.ohmyoops.ppm.state.DeviceVoices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.util.Locale

private val SPEEDS = listOf(0.8, 0.9, 1.0, 1.1, 1.2, 1.3)

/** Writes a Listen sample to its file; a test makes it fail part-way, as a full disk does. */
internal var writeVoiceSample: (File, ByteArray) -> Unit = { file, bytes -> file.writeBytes(bytes) }

private fun speedLabel(v: Double) = (if (v == Math.floor(v)) v.toInt().toString() else v.toString()) + "×"

/** One language the phone's voice reads, and the sentence Test reads. */
private data class SampleLang(val lang: String, val label: String, val sample: String)

private val LANGS = listOf(
    SampleLang("vi", "Vietnamese voice", "Dạ, em đã xem xong rồi ạ. Anh cần em làm gì thêm thì cứ nói em nhé."),
    SampleLang("en", "English voice", "Hi, I've finished checking everything. Just tell me if you need anything else."),
)

internal const val AUTO_LISTEN_NOTE =
    "Every answer has a Listen button beside Reply that reads the whole answer aloud, with Pause and Stop. " +
        "With Auto-listen on, the answer to a voice message is also read aloud by itself, on the device you sent it from. " +
        "The written answer stays as it is."

/**
 * Settings → Voice, reading answers aloud (`voice-reply-settings.tsx`, `browser-voice-settings.tsx`):
 * Auto-listen and after which messages; who reads — this phone's own voice (the default) or the
 * PPM voice on the host; the phone's voice per language; the speed. Then the PPM voice: Install
 * with its license agreed to, its voice with Listen, the quality, Remove.
 */
@Composable
internal fun VoiceReplySettings(model: AppModel) {
    val tokens = LocalPpmTokens.current
    val api = model.api
    val replies = model.voiceReplies
    var status by remember(api) { mutableStateOf<TtsStatus?>(null) }
    var busy by remember(api) { mutableStateOf(false) }
    var agreeing by remember { mutableStateOf(false) }
    var agreed by remember { mutableStateOf(false) }
    var listening by remember { mutableStateOf(false) }
    var confirmingRemove by remember { mutableStateOf(false) }
    // A host with several models: one license on screen at a time, one removal asked about.
    var agreeingId by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<TtsModel?>(null) }
    val context = LocalContext.current
    val sample = remember { mutableStateOf<MediaPlayer?>(null) }
    fun stopSample() {
        sample.value?.let {
            runCatching { it.stop() }
            it.release()
        }
        sample.value = null
    }
    DisposableEffect(Unit) { onDispose { stopSample() } }
    val screenScope = rememberCoroutineScope()

    suspend fun reload() {
        val next = try {
            api?.ttsStatus()
        } catch (_: PpmError) {
            null
        }
        status = next
        // Only the server still shown tells the app how to read aloud.
        if (next != null && api === model.api) replies.noteStatus(next)
    }
    LaunchedEffect(api) { reload() }
    val running = status?.running == true
    LaunchedEffect(running, api) {
        if (!running) return@LaunchedEffect
        while (true) {
            delay(1_000)
            reload()
        }
    }
    val current = status ?: return
    val s = current.settings
    val device = replies.deviceSpeech

    fun save(patch: JsonObject) {
        val client = api ?: return
        busy = true
        model.scope.launch {
            try {
                val saved = client.putVoiceReplySettings(patch)
                status = status?.copy(settings = saved)
                if (client === model.api) replies.noteSettings(saved)
                // Which model and voice read is the server's own answer.
                if (("model" in patch || "sid" in patch) && status?.models?.isNotEmpty() == true) reload()
            } catch (error: PpmError) {
                model.toast(ErrorToastMessage("Could not save the voice reply settings", error.message))
            } finally {
                busy = false
            }
        }
    }

    fun install(id: String? = null) {
        val client = api ?: return
        busy = true
        model.scope.launch {
            try {
                client.installTts(true, id)?.let { status = it; if (client === model.api) replies.noteStatus(it) }
                agreeing = false
                agreeingId = null
            } catch (error: PpmError) {
                model.toast(ErrorToastMessage("Could not start the install", error.message))
            } finally {
                busy = false
            }
        }
    }

    fun remove(id: String? = null) {
        confirmingRemove = false
        removing = null
        val client = api ?: return
        busy = true
        model.scope.launch {
            try {
                client.uninstallTts(id)?.let { status = it; if (client === model.api) replies.noteStatus(it) }
            } catch (error: PpmError) {
                model.toast(ErrorToastMessage("Could not remove it", error.message))
            } finally {
                busy = false
            }
        }
    }

    fun listen() {
        val client = api ?: return
        listening = true
        // The sample belongs to this screen: leaving Settings while it downloads cancels it, so it never
        // starts playing behind a screen that is gone.
        screenScope.launch {
            // A file per sample: two Listen presses never write one file, and nothing is left behind
            // whether the sample plays, fails or is cancelled.
            var file: File? = null
            try {
                val lang = if (Locale.getDefault().language == "vi") "vi" else "en"
                val reads = current.reads?.takeIf { current.models.isNotEmpty() }
                val bytes = client.previewTts(reads?.sid ?: s.sid, s.speed, s.quality, lang, reads?.model)
                if (client !== model.api) return@launch
                withContext(Dispatchers.IO) {
                    // Held before the write, so a write that fails part-way is deleted too.
                    val created = File.createTempFile("voice-sample-", ".audio", context.cacheDir)
                    file = created
                    writeVoiceSample(created, bytes)
                }
                if (client !== model.api) return@launch
                stopSample()
                replies.stop()
                val mp = MediaPlayer()
                try {
                    mp.setDataSource(file!!.path)
                    mp.prepare()
                    // A sample that has finished lets its player go.
                    mp.setOnCompletionListener { done -> if (sample.value === done) stopSample() }
                    mp.start()
                } catch (error: Exception) {
                    mp.release()
                    throw error
                }
                sample.value = mp
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // Gone before the message is up: whoever reads it finds nothing left behind.
                file?.delete()
                model.toast(ErrorToastMessage("Could not read the sample", (error as? PpmError)?.message ?: error.message))
            } finally {
                file?.delete()
                listening = false
            }
        }
    }

    val engine = if (s.engine == "host") "host" else "browser"
    val hostReads = engine == "host" && current.installed
    val note = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color)
    val warn = ppmText(12f, lineHeight = 16f).copy(color = tokens.warning.color)

    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        VoiceGroup("Read aloud") {
            VoiceSwitchRow("Auto-listen", AUTO_LISTEN_NOTE, s.enabled == true, busy) { save(voiceReplyPatch(enabled = it)) }
            if (s.enabled == true) {
                RowDivider()
                VoiceSelectRow("Auto-listen after", "A message dictated with the mic counts as a voice message.") {
                    SelectField(
                        s.`when`,
                        listOf(SelectOption("voice", "After a voice message"), SelectOption("always", "After every message")),
                        { save(voiceReplyPatch(`when` = it)) },
                        enabled = !busy,
                        modifier = Modifier.widthIn(max = 180.dp),
                    )
                }
            }
            RowDivider()
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicText("Voice", style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text.color))
                OptionCard(engine == "browser", Modifier.fillMaxWidth(), onClick = { if (!busy) save(voiceReplyPatch(engine = "browser")) }) {
                    BasicText("This phone", style = ppmText(14f, FontWeight.Medium, lineHeight = 20f).copy(color = tokens.text.color))
                    BasicText(
                        if (device) "This device's own voice. Nothing to install; starts at once." else "This device has no voice of its own to read with.",
                        style = note,
                    )
                }
                OptionCard(engine == "host", Modifier.fillMaxWidth(), onClick = { if (!busy && current.supported) save(voiceReplyPatch(engine = "host")) }) {
                    BasicText("PPM voice on this computer", style = ppmText(14f, FontWeight.Medium, lineHeight = 20f).copy(color = tokens.text.color))
                    BasicText(
                        when {
                            current.installed -> (current.readsModel?.name ?: "Supertonic 3") + ", read on the PPM host. The same voice on every device."
                            current.supported && current.models.isNotEmpty() -> "Read on the PPM host. Install a voice model below first."
                            current.supported -> "Supertonic 3, read on the PPM host. Install it below first."
                            else -> "Not available for this host's platform."
                        },
                        style = note,
                    )
                }
                if (engine == "host" && !current.installed) {
                    BasicText(
                        (if (current.mustChoose) "Until you choose which installed model reads (below)" else "Until the PPM voice is installed") +
                            ", answers are read with " + if (device) "this device's voice." else "nothing: this device has no voice.",
                        style = warn,
                    )
                }
            }
            if (!hostReads && device) DeviceVoiceRows(model)
            RowDivider()
            VoiceSelectRow("Speed", if (hostReads) current.speedNote() else null) {
                SelectField(
                    SPEEDS.minByOrNull { Math.abs(it - s.speed) }.toString(),
                    SPEEDS.map { SelectOption(it.toString(), speedLabel(it)) },
                    { save(voiceReplyPatch(speed = it.toDouble())) },
                    enabled = !busy,
                    modifier = Modifier.widthIn(max = 180.dp),
                )
            }
            RowDivider()
            VoiceInfoRow(
                "Telegram",
                note = when {
                    !current.installed -> "Voice notes on Telegram need the PPM voice on this computer (a phone's voice makes no audio file). Without it, the answer arrives as text only."
                    !current.ffmpeg -> "Install ffmpeg on this host to also get voice replies on Telegram."
                    else -> "Answers to voice messages sent on Telegram come back as voice notes in the PPM voice."
                },
            )
        }

        VoiceGroup("PPM voice on this computer") {
            if (!current.supported) VoiceInfoRow("Not available", note = "This host's platform has no build of the speech engine.")
            if (current.supported && current.models.isNotEmpty()) {
                VoiceModelRows(current, busy, listening, ::save) { listen() }
                current.models.forEachIndexed { index, m ->
                    if (index > 0 || current.reads != null || current.mustChoose) RowDivider()
                    VoiceModelCard(
                        current, m, busy,
                        agreeing = agreeingId == m.id,
                        agreed = agreed,
                        onAsk = {
                            agreed = false
                            agreeingId = m.id
                        },
                        onAgree = { agreed = it },
                        onInstall = { install(m.id) },
                        onCancel = { agreeingId = null },
                        onRemove = { removing = m },
                    )
                }
            }
            if (current.supported && current.models.isEmpty() && !current.installed) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicText("Voice engine", style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text.color))
                    BasicText(
                        "sherpa-onnx with the Supertonic 3 voice model: 31 languages, runs on the CPU. Download ${Math.round(current.downloadBytes / 1_000_000.0)} MB.",
                        style = note,
                    )
                    val job = current.job
                    when {
                        running && job != null -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PpmIcon(ProductIcon.Loader2, 14.dp, tokens.text2.color, spinning = true)
                            val pct = if (job.totalBytes > 0) Math.round(job.receivedBytes * 100.0 / job.totalBytes) else 0
                            BasicText(if (job.phase == "verify") "Checking it runs…" else "Downloading the ${job.phase}… $pct%", style = note)
                        }
                        agreeing -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            BasicText(
                                "The voice model is licensed under the ${current.licenseName} license (${current.licenseUrl}). " +
                                    "You may use it, also commercially, as long as you do not use it to:",
                                style = ppmText(12f, lineHeight = 18f).copy(color = tokens.text.color),
                            )
                            for (r in current.restrictions) BasicText("•  $r", style = note)
                            VoiceSwitchRow("I agree to the model's license", null, agreed, busy) { agreed = it }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                SettingsActionButton("Install", enabled = agreed && !busy) { install() }
                                SettingsActionButton("Cancel", outline = true) { agreeing = false }
                            }
                        }
                        current.missingTool != null -> BasicText(
                            "Installing needs ${current.missingTool} on this host first, for example: sudo apt install ${current.missingTool}",
                            style = warn,
                        )
                        else -> SettingsActionButton("Install…", outline = true, enabled = !busy) {
                            agreed = false
                            agreeing = true
                        }
                    }
                    job?.error?.let { BasicText("Install failed: $it", style = ppmText(12f, lineHeight = 16f).copy(color = tokens.error.color)) }
                }
            }
            if (current.models.isEmpty() && current.installed) {
                VoiceSelectRow("Voice", null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectField(
                            s.sid.toString(),
                            current.voices.map { SelectOption(it.sid.toString(), it.name + " · " + if (it.gender == "female") "female" else "male") },
                            { save(voiceReplyPatch(sid = it.toInt())) },
                            enabled = !busy,
                            modifier = Modifier.widthIn(max = 180.dp),
                        )
                        SettingsActionButton("Listen", outline = true, busy = listening, enabled = !listening) { listen() }
                    }
                }
                RowDivider()
                VoiceSelectRow("Quality", "Fast is ready in about half the time, but its speech is noticeably rougher and some words come out wrong.") {
                    SelectField(
                        s.quality,
                        listOf(SelectOption("high", "High"), SelectOption("fast", "Fast")),
                        { save(voiceReplyPatch(quality = it)) },
                        enabled = !busy,
                        modifier = Modifier.widthIn(max = 180.dp),
                    )
                }
                RowDivider()
                VoiceSelectRow("Engine", "Supertonic 3 · " + current.licenseName) {
                    SettingsActionButton("Remove", outline = true, enabled = !busy) { confirmingRemove = true }
                }
            }
        }
    }
    if (confirmingRemove) {
        ConfirmDialog(
            "Remove the voice engine?",
            "The speech engine and its voice model are deleted from this host. Voice replies already made stay playable.",
            "Remove",
            onConfirm = { remove() },
            onDismiss = { confirmingRemove = false },
        )
    }
    removing?.let { m ->
        ConfirmDialog(
            "Remove ${m.name}?",
            if (current.models.count { it.installed } > 1) {
                "The model and the files only it uses are deleted from this host. Voice replies already made stay playable."
            } else {
                "The speech engine and its voice model are deleted from this host. Voice replies already made stay playable."
            },
            "Remove",
            onConfirm = { remove(m.id) },
            onDismiss = { removing = null },
        )
    }
}

/** The phone's voice for each language, "Best available" unless one is picked, and Test. */
@Composable
private fun DeviceVoiceRows(model: AppModel) {
    val replies = model.voiceReplies
    LaunchedEffect(replies) { replies.withDeviceSpeech {} }
    val voices = replies.deviceVoices
    val playback by replies.playback.collectAsState()
    var picks by remember { mutableStateOf(LANGS.associate { it.lang to replies.pickedVoice(it.lang) }) }
    val locale = Locale.getDefault().toLanguageTag()
    for (l in LANGS) {
        RowDivider()
        val options = DeviceVoices.forLanguage(voices, l.lang, locale)
        val best = DeviceVoices.pick(voices, l.lang, locale)
        val current = picks[l.lang]?.takeIf { p -> options.any { it.id == p } } ?: ""
        if (options.isEmpty()) {
            VoiceSelectRow(
                l.label,
                if (voices.isEmpty()) null else "This device has no ${if (l.lang == "vi") "Vietnamese" else "English"} voice. Add one in Android's Settings → Text-to-speech output (Speech Services by Google).",
                warning = true,
            ) {}
            continue
        }
        VoiceSelectRow(l.label, null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectField(
                    current,
                    listOf(SelectOption("", "Best available" + (best?.let { " (${it.name})" } ?: ""))) + options.map { SelectOption(it.id, it.name) },
                    { id ->
                        val picked = id.ifEmpty { null }
                        replies.pickVoice(l.lang, picked)
                        picks = picks + (l.lang to picked)
                    },
                    modifier = Modifier.widthIn(max = 180.dp),
                )
                val testing = playback.playing == "test|" + l.lang
                SettingsActionButton(if (testing) "Stop" else "Test", outline = true, icon = if (testing) ProductIcon.Square else ProductIcon.Volume2) {
                    replies.testVoice(l.lang, l.sample)
                }
            }
        }
    }
}

/** A row with its label and note, and a control at the end (`Row` in voice-reply-settings.tsx). */
@Composable
internal fun VoiceSelectRow(label: String, note: String?, warning: Boolean = false, control: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(label, style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text.color))
            if (note != null) BasicText(note, style = ppmText(12f, lineHeight = 16f).copy(color = (if (warning) tokens.warning else tokens.text2).color))
        }
        control()
    }
}
