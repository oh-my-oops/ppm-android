package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/** A speech model the host can install (`publicModel` in whisper-install.service.ts). */
data class SpeechModel(val id: String, val label: String, val note: String, val bytes: Long) {
    companion object {
        fun from(value: JsonElement?): SpeechModel? {
            val id = value["id"].string ?: return null
            return SpeechModel(id, value["label"].string ?: id, value["note"].string.orEmpty(), value["bytes"].long ?: 0)
        }
    }
}

/** The install running, or the last one to run (`InstallJob`). */
data class SpeechInstallJob(
    val modelId: String,
    /** `binary`, `model`, `vad`, `verify` or `gpu`. */
    val phase: String,
    val receivedBytes: Long,
    val totalBytes: Long,
    val done: Boolean,
    val error: String?,
    /** `cpu`, `cuda` or `system`; null from a server before the GPU build. */
    val build: String? = null,
) {
    /** How much of the current download has arrived, in whole percent; null before its size is known. */
    val percent: Int?
        get() = if (totalBytes > 0) Math.round(receivedBytes.toDouble() / totalBytes * 100).toInt() else null

    companion object {
        fun from(value: JsonElement?): SpeechInstallJob? {
            val modelId = value["modelId"].string ?: return null
            return SpeechInstallJob(
                modelId,
                value["phase"].string ?: "binary",
                value["receivedBytes"].long ?: 0,
                value["totalBytes"].long ?: 0,
                value["done"].bool ?: false,
                value["error"].string,
                value["build"].string,
            )
        }
    }
}

/**
 * `GET /api/speech/status`: whether Whisper is installed on the host, and what it could install.
 * [binarySource] is `bundled` when PPM downloaded `whisper-cli`, `system` when it found one.
 */
data class SpeechStatus(
    val installable: Boolean,
    /** The Homebrew command a Mac installs whisper.cpp with, there being no build of it to download. */
    val installHint: String?,
    val binaryPath: String?,
    val binarySource: String?,
    val version: String,
    val model: SpeechModel?,
    val ready: Boolean,
    val models: List<SpeechModel>,
    val install: SpeechInstallJob?,
    /** Download size of the CPU build for this platform; null when it has none or the server does not say. */
    val cpuBuildBytes: Long? = null,
    /** The GPU half (`whisper-gpu-state.ts`); null from a server before it. */
    val gpu: WhisperGpuStatus? = null,
) {
    companion object {
        fun from(value: JsonElement?): SpeechStatus? {
            val ready = value["ready"].bool ?: return null
            return SpeechStatus(
                installable = value["installable"].bool ?: false,
                installHint = value["installHint"].string,
                binaryPath = value["binary"]["path"].string,
                binarySource = value["binary"]["source"].string,
                version = value["version"].string.orEmpty(),
                model = SpeechModel.from(value["model"]),
                ready = ready,
                models = value["models"].array.orEmpty().mapNotNull(SpeechModel::from),
                install = SpeechInstallJob.from(value["install"]),
                cpuBuildBytes = value["cpuBuildBytes"].long,
                gpu = WhisperGpuStatus.from(value["gpu"]),
            )
        }
    }
}

/** What Whisper runs on (`WhisperGpuStatus` in whisper-status-types.ts), from the server's probe of the installed binary. */
data class WhisperGpuStatus(
    /** Offered only when this host has an NVIDIA card whose driver can load the CUDA build. */
    val cudaBuildBytes: Long?,
    val cudaBuildUnpackedBytes: Long?,
    val nvidiaName: String?,
    /** `cpu`, `cuda`, `system`, or null when nothing is installed. */
    val installedBuild: String?,
    /** `cuda`, `metal`, `gpu`, `none`, or null when not checked yet. */
    val backend: String?,
    val device: String?,
    val probeError: String?,
    val probing: Boolean,
    val useGpu: Boolean,
    val lastFailureAt: String?,
    val lastFailureMessage: String?,
) {
    val hasCudaBuild: Boolean get() = cudaBuildBytes != null

    /** It runs on a GPU of some kind. */
    val usesGpu: Boolean get() = backend == "cuda" || backend == "metal" || backend == "gpu"

    /** One sentence on what Whisper runs on now (`runsOnText`). */
    val runsOnText: String
        get() {
            if (backend == null) return if (probing) "Checking whether it can use the GPU…" else "Not checked yet."
            if (usesGpu) {
                val kind = when (backend) {
                    "cuda" -> "CUDA"
                    "metal" -> "Metal"
                    else -> null
                }
                val what = listOfNotNull(device?.takeIf { it.isNotEmpty() }, kind?.let { "($it)" }).joinToString(" ")
                return if (useGpu) "Runs on the GPU" + (if (what.isNotEmpty()) " — $what" else "") + "." else "GPU turned off — runs on the CPU."
            }
            if (installedBuild == "cuda") return "The GPU build is installed but found no GPU it can use, so it runs on the CPU."
            return "Runs on the CPU."
        }

    companion object {
        fun from(value: JsonElement?): WhisperGpuStatus? {
            if (value !is kotlinx.serialization.json.JsonObject) return null
            val cuda = value["cudaBuild"]
            return WhisperGpuStatus(
                cudaBuildBytes = cuda["bytes"].long,
                cudaBuildUnpackedBytes = cuda["unpackedBytes"].long,
                nvidiaName = value["nvidia"]["name"].string,
                installedBuild = value["installedBuild"].string,
                backend = value["backend"].string,
                device = value["device"].string,
                probeError = value["probeError"].string,
                probing = value["probing"].bool == true,
                useGpu = value["useGpu"].bool != false,
                lastFailureAt = value["lastFailure"]["at"].string,
                lastFailureMessage = value["lastFailure"]["message"].string,
            )
        }
    }
}

/**
 * The body `POST /api/speech/transcribe` takes (`voice-wav.ts`): 16-bit PCM WAV, mono, which
 * whisper.cpp reads where it reads none of what a recorder makes. The web decodes its recording
 * to get there; the app records PCM at Whisper's own rate, so all it adds is the header.
 */
object VoiceWav {
    /** `WHISPER_SAMPLE_RATE`: Whisper's own rate, and a third of what 48 kHz would upload. */
    const val SAMPLE_RATE = 16_000

    /** The first [length] bytes of [pcm], little-endian 16-bit mono samples at [sampleRate], after a 44-byte header. */
    fun fromPcm16(pcm: ByteArray, length: Int = pcm.size, sampleRate: Int = SAMPLE_RATE): ByteArray {
        val size = length - length % 2
        val out = ByteArray(44 + size)
        fun ascii(offset: Int, text: String) = text.forEachIndexed { i, c -> out[offset + i] = c.code.toByte() }
        fun u32(offset: Int, value: Int) {
            for (i in 0 until 4) out[offset + i] = (value ushr (8 * i)).toByte()
        }
        fun u16(offset: Int, value: Int) {
            out[offset] = value.toByte()
            out[offset + 1] = (value ushr 8).toByte()
        }
        ascii(0, "RIFF")
        u32(4, 36 + size)
        ascii(8, "WAVE")
        ascii(12, "fmt ")
        u32(16, 16) // PCM header size
        u16(20, 1) // format: PCM
        u16(22, 1) // channels: mono
        u32(24, sampleRate)
        u32(28, sampleRate * 2) // byte rate
        u16(32, 2) // block align
        u16(34, 16) // bits per sample
        ascii(36, "data")
        u32(40, size)
        pcm.copyInto(out, 44, 0, size)
        return out
    }
}
