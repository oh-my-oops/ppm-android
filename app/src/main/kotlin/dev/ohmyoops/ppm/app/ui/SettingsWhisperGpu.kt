package dev.ohmyoops.ppm.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.VoiceRecorder
import dev.ohmyoops.ppm.client.checkWhisperGpu
import dev.ohmyoops.ppm.client.setWhisperGpu
import dev.ohmyoops.ppm.client.whisperTest
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.SpeechStatus
import dev.ohmyoops.ppm.protocol.WhisperGpuStatus
import dev.ohmyoops.ppm.protocol.WhisperTestResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private fun mb(bytes: Long) = "${Math.round(bytes / 1e6)} MB"
private fun gb(bytes: Long) = "%.1f GB".format(java.util.Locale.ROOT, bytes / 1e9)

/** `rounded-lg border border-border p-3 space-y-3`: the GPU and Try it panels. */
@Composable
private fun PanelBox(tag: String, content: @Composable () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.fillMaxWidth().testTag(tag).cssBorder(tokens.border.color, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
private fun Note(text: String, color: androidx.compose.ui.graphics.Color = LocalPpmTokens.current.text2.color) {
    BasicText(text, style = ppmText(12f, lineHeight = 16f).copy(color = color))
}

private fun errorText(error: Throwable): String = error.message ?: error.toString()

/**
 * `WhisperBuildChoice`: CPU or the NVIDIA build, shown when this host has a card that can load the
 * CUDA build, and whenever the CUDA build is installed so a host whose card went away can go back.
 */
@Composable
internal fun WhisperBuildChoice(gpu: WhisperGpuStatus, cpuBytes: Long?, value: String, wide: Boolean, onChange: (String) -> Unit) {
    if (!gpu.hasCudaBuild && gpu.installedBuild != "cuda") return
    val tokens = LocalPpmTokens.current
    val gpuNote = gpu.cudaBuildUnpackedBytes?.takeIf { gpu.hasCudaBuild }?.let {
        "Uses ${gpu.nvidiaName ?: "the NVIDIA card"}: under a second per message. About ${gb(it)} on disk."
    } ?: if (gpu.hasCudaBuild) {
        "Uses ${gpu.nvidiaName ?: "the NVIDIA card"}: under a second per message."
    } else {
        "Installed, but no NVIDIA card that can use it answers right now."
    }
    Column(Modifier.testTag("whisper-build-choice"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText("Build", style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text.color))
        ColumnOrRow(wide) { grow, _ ->
            BuildOption("CPU", cpuBytes?.let(::mb), "Works on any machine. A short message takes about 5 seconds.", value == "cpu", grow) { onChange("cpu") }
            BuildOption("GPU (NVIDIA)", gpu.cudaBuildBytes?.let(::mb), gpuNote, value == "cuda", grow) { onChange("cuda") }
        }
    }
}

@Composable
private fun BuildOption(label: String, size: String?, note: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    OptionCard(active, modifier, onClick) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BasicText(label, Modifier.weight(1f), style = ppmText(14f, FontWeight.Medium, lineHeight = 20f).copy(color = tokens.text.color))
            if (size != null) Note(size)
        }
        Spacer(Modifier.height(4.dp))
        Note(note)
    }
}

/**
 * `WhisperGpuPanel`: what Whisper was seen to run on, the "Use GPU" switch, the last time a GPU run
 * failed, and "Check again". Every answer is the whole status, which replaces the pane's.
 */
@Composable
internal fun WhisperGpuPanel(model: AppModel, status: SpeechStatus, onStatus: (SpeechStatus) -> Unit) {
    val gpu = status.gpu
    var busy by remember { mutableStateOf(false) }
    if (!status.ready || gpu == null) return
    val tokens = LocalPpmTokens.current

    fun call(failure: String, request: suspend () -> SpeechStatus?) {
        busy = true
        model.scope.launch {
            try {
                request()?.let(onStatus)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                model.toast(ErrorToastMessage(failure, errorText(error)))
            } finally {
                busy = false
            }
        }
    }

    PanelBox("whisper-gpu") {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (gpu.probing) PpmIcon(ProductIcon.Loader2, 14.dp, tokens.text2.color, spinning = true)
                BasicText(gpu.runsOnText, style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text.color))
            }
            if (gpu.installedBuild == "cpu" && gpu.hasCudaBuild) {
                Note("This host has ${gpu.nvidiaName ?: "an NVIDIA card"}. Choose the GPU build below to transcribe in under a second.")
            }
            if (gpu.probeError != null && gpu.installedBuild != "cpu") Note("Last check: ${gpu.probeError}")
        }
        if (gpu.usesGpu) {
            VoiceSwitchRow(
                "Use GPU",
                "Off: Whisper leaves the GPU to other work and each message takes several seconds longer.",
                gpu.useGpu, busy,
            ) { useGpu -> call("Could not change the GPU setting") { model.api?.setWhisperGpu(useGpu) } }
        }
        val failedAt = gpu.lastFailureAt
        if (failedAt != null && gpu.useGpu) {
            val whenText = runCatching {
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM).withZone(ZoneId.systemDefault()).format(Instant.parse(failedAt))
            }.getOrDefault(failedAt)
            Note(
                "The GPU failed on $whenText (${gpu.lastFailureMessage.orEmpty()}), so that message was transcribed on the CPU instead.",
                tokens.warning.color,
            )
        }
        if (gpu.installedBuild != "cpu") {
            SettingsActionButton(
                "Check again",
                outline = true,
                icon = ProductIcon.RefreshCw,
                busy = busy,
                enabled = !busy && !gpu.probing,
            ) { call("Could not check the GPU") { model.api?.checkWhisperGpu() } }
        }
    }
}

/** `TEST_MAX_SECONDS`: a test is a sentence, not a message. */
internal const val WHISPER_TEST_MAX_SECONDS = 15

/** The bundled sample (`TEST_SAMPLE_URL`), already a 16 kHz mono WAV, and its language. */
private const val TEST_SAMPLE_ASSET = "whisper-test-sample.wav"
private const val TEST_SAMPLE_LANG = "en"

/** Real voice messages are Vietnamese by default, so the recorded test runs the same way. */
private const val RECORDING_LANG = "vi"

private enum class TestBusy { RUNNING, COMPARING }

/**
 * `WhisperTestPanel` ("Try it"): say a sentence, or use the bundled sample, and see what Whisper on
 * this host writes, how long it took and what it ran on — and on a GPU, the same audio on the CPU.
 * The audio goes only to PPM's own `/api/speech/test`; the pane keeps it in memory for the compare
 * button and drops it when it closes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WhisperTestPanel(
    model: AppModel,
    status: SpeechStatus,
    /** The bundled sample's WAV; read from the app's assets. */
    loadSample: (suspend () -> ByteArray)? = null,
) {
    val tokens = LocalPpmTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<TestBusy?>(null) }
    var result by remember { mutableStateOf<WhisperTestResult?>(null) }
    var cpu by remember { mutableStateOf<WhisperTestResult?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var last by remember { mutableStateOf<Pair<ByteArray, String>?>(null) }
    var elapsed by remember { mutableIntStateOf(0) }

    fun run(wav: ByteArray, lang: String) {
        val client = model.api ?: return
        last = wav to lang
        result = null
        cpu = null
        error = null
        busy = TestBusy.RUNNING
        scope.launch {
            try {
                result = client.whisperTest(wav, lang, cpu = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = errorText(e)
            } finally {
                busy = null
            }
        }
    }

    val recorder = remember { VoiceRecorder(context, scope, WHISPER_TEST_MAX_SECONDS) { run(it.wav, RECORDING_LANG) } }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && !recorder.start()) error = "Microphone unavailable"
    }
    // Leaving the pane drops the audio and cancels a recording in progress.
    DisposableEffect(recorder) {
        onDispose {
            last = null
            recorder.cancel()
        }
    }
    LaunchedEffect(recorder.recording) {
        if (!recorder.recording) return@LaunchedEffect
        elapsed = 0
        while (true) {
            delay(250)
            elapsed = ((android.os.SystemClock.elapsedRealtime() - recorder.startedAt) / 1000).toInt()
        }
    }

    fun record() {
        error = null
        if (recorder.permitted) {
            if (!recorder.start()) error = "Microphone unavailable"
        } else {
            askMic.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun runSample() {
        error = null
        busy = TestBusy.RUNNING
        scope.launch {
            val wav = try {
                loadSample?.invoke() ?: withContext(Dispatchers.IO) { context.assets.open(TEST_SAMPLE_ASSET).use { it.readBytes() } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = errorText(e)
                busy = null
                return@launch
            }
            run(wav, TEST_SAMPLE_LANG)
        }
    }

    fun compare() {
        val (wav, lang) = last ?: return
        val client = model.api ?: return
        busy = TestBusy.COMPARING
        error = null
        scope.launch {
            try {
                cpu = client.whisperTest(wav, lang, cpu = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = errorText(e)
            } finally {
                busy = null
            }
        }
    }

    if (!status.ready) return
    val shown = result
    val gpuRun = shown?.ranOn == "gpu"
    val cpuRun = cpu
    val faster = if (gpuRun && cpuRun != null) WhisperTestResult.speedup(shown!!.ms, cpuRun.ms) else null

    PanelBox("whisper-test") {
        Column {
            BasicText("Try it", style = ppmText(14f, FontWeight.Medium, lineHeight = 20f).copy(color = tokens.text.color))
            Note("Say a sentence and see what Whisper writes and how long it takes. The audio stays on this host and is deleted after the run.")
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (recorder.recording) {
                SettingsActionButton("Stop · ${elapsed}s / ${WHISPER_TEST_MAX_SECONDS}s", icon = ProductIcon.Square, onClick = recorder::stop)
            } else {
                SettingsActionButton("Record a test", icon = ProductIcon.Mic, enabled = busy == null, onClick = ::record)
            }
            SettingsActionButton(
                "Use the sample (11 s, English)",
                outline = true,
                icon = ProductIcon.Play,
                enabled = busy == null && !recorder.recording,
                onClick = ::runSample,
            )
        }
        if (busy == TestBusy.RUNNING) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PpmIcon(ProductIcon.Loader2, 14.dp, tokens.text2.color, spinning = true)
                Note("Transcribing on this host…")
            }
        }
        error?.let { Note(it, tokens.error.color) }
        if (shown != null) {
            Column(
                Modifier.fillMaxWidth().testTag("whisper-test-result").clip(RoundedCornerShape(6.dp)).background(tokens.panel.opacity(0.5).color).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicText(
                    shown.text.ifEmpty { "(no speech heard)" },
                    style = ppmText(14f, lineHeight = 20f).copy(color = (if (shown.text.isEmpty()) tokens.text2 else tokens.text).color),
                )
                BasicText(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.Medium)) { append(WhisperTestResult.formatSeconds(shown.ms)) }
                        append(" · ${shown.ranOnText}")
                    },
                    style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color),
                )
                if (cpuRun != null) {
                    BasicText(
                        buildAnnotatedString {
                            append("Same audio on the CPU: ")
                            withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.Medium)) { append(WhisperTestResult.formatSeconds(cpuRun.ms)) }
                            if (faster != null) append(" — $faster")
                        },
                        Modifier.testTag("whisper-test-compare"),
                        style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color),
                    )
                }
                if (gpuRun && cpuRun == null) {
                    SettingsActionButton(
                        if (busy == TestBusy.COMPARING) "Running on the CPU…" else "Compare with the CPU",
                        outline = true,
                        busy = busy == TestBusy.COMPARING,
                        enabled = busy == null,
                        onClick = ::compare,
                    )
                }
            }
        }
    }
}
