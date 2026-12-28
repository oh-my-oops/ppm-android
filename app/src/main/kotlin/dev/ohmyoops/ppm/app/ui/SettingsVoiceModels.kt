package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.TtsModel
import dev.ohmyoops.ppm.protocol.TtsStatus
import dev.ohmyoops.ppm.protocol.TtsVoice
import dev.ohmyoops.ppm.protocol.voiceReplyPatch
import kotlinx.serialization.json.JsonObject
import java.util.Locale

/*
 * Settings → Voice on a host with more than one voice model (`voice-reply-settings.tsx`,
 * `voice-model-card.tsx`): which model reads, its voice, and a card to install or remove each one.
 */

private const val QUALITY_NOTE = "Fast is ready in about half the time, but its speech is noticeably rougher and some words come out wrong."

/** No model reads yet although one installed here can. */
internal val TtsStatus.mustChoose: Boolean get() = supported && reads == null && usable.isNotEmpty()

/** Why the chosen model is not the one reading, or empty. */
private val TtsStatus.whyNot: String
    get() {
        val model = chosen ?: return ""
        if (model.id == reads?.model) return ""
        return model.name + " " + if (model.installed) "cannot run on this computer" else "is not installed"
    }

/** Said under Speed when the model on screen reads at its own pace. */
internal fun TtsStatus.speedNote(): String? {
    val model = shown ?: return null
    if (model.tunable) return null
    val paced = models.filter { it.engine == "supertonic" }.map { it.name } + "the phone voice"
    val list = if (paced.size == 1) paced[0] else paced.dropLast(1).joinToString(", ") + " and " + paced.last()
    return "${model.name} reads at its own pace: speed applies to $list."
}

private fun voiceLabel(voice: TtsVoice) = voice.name + " · " + if (voice.gender == "female") "female" else "male"

private fun langsLabel(langs: List<String>) =
    if (langs.size > 3) "${langs.size} languages" else langs.joinToString(", ") { Locale(it).getDisplayLanguage(Locale.ENGLISH) }

/** "Reads with", then the reading model's voice with Listen and, where it has one, the quality. */
@Composable
internal fun VoiceModelRows(status: TtsStatus, busy: Boolean, listening: Boolean, onSave: (JsonObject) -> Unit, onListen: () -> Unit) {
    val whyNot = status.whyNot
    val options = status.usable.map { SelectOption(it.id, it.name) }
    fun pick(id: String) {
        status.pickPatch(id)?.let(onSave)
    }
    if (status.mustChoose) {
        VoiceSelectRow("Reads with", "Choose the model replies read with." + if (whyNot.isEmpty()) "" else " $whyNot.") {
            SelectField(
                "",
                listOf(SelectOption("", "Choose a model…")) + options,
                ::pick,
                enabled = !busy,
                modifier = Modifier.widthIn(max = 180.dp),
            )
        }
        return
    }
    val shown = status.shown ?: return
    if (!status.installed) return
    val s = status.settings
    val reads = status.reads
    val readsName = status.readsModel?.name ?: shown.name
    val readsVoice = status.readsModel?.voices?.find { it.sid == reads?.sid }?.name.orEmpty()
    VoiceSelectRow("Reads with", "$readsName · $readsVoice" + if (whyNot.isEmpty()) "" else " ($whyNot)") {
        SelectField(shown.id, options, ::pick, enabled = !busy && options.size > 1, modifier = Modifier.widthIn(max = 180.dp))
    }
    RowDivider()
    val chosen = shown.id == status.chosenId
    VoiceSelectRow("Voice", null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectField(
                (if (chosen) s.sid else reads?.sid ?: shown.defaultVoice).toString(),
                shown.voices.map { SelectOption(it.sid.toString(), voiceLabel(it)) },
                { onSave(voiceReplyPatch(model = if (chosen) null else shown.id, sid = it.toInt())) },
                enabled = !busy,
                modifier = Modifier.widthIn(max = 180.dp),
            )
            SettingsActionButton("Listen", outline = true, busy = listening, enabled = !listening) { onListen() }
        }
    }
    if (shown.tunable) {
        RowDivider()
        VoiceSelectRow("Quality", QUALITY_NOTE) {
            SelectField(
                s.quality,
                listOf(SelectOption("high", "High"), SelectOption("fast", "Fast")),
                { onSave(voiceReplyPatch(quality = it)) },
                enabled = !busy,
                modifier = Modifier.widthIn(max = 180.dp),
            )
        }
    }
}

/** One model of the host: what it reads, then Install behind its own license, or Remove. */
@Composable
internal fun VoiceModelCard(
    status: TtsStatus,
    model: TtsModel,
    busy: Boolean,
    agreeing: Boolean,
    agreed: Boolean,
    onAsk: () -> Unit,
    onAgree: (Boolean) -> Unit,
    onInstall: () -> Unit,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val note = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color)
    val warn = ppmText(12f, lineHeight = 16f).copy(color = tokens.warning.color)
    val body = ppmText(12f, lineHeight = 18f).copy(color = tokens.text.color)
    val job = status.job?.takeIf { it.modelId == model.id }
    val running = status.running && job != null
    val blocked = !model.int8Supported
    Column(
        Modifier.fillMaxWidth().testTag("voice-model-${model.id}").padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicText(model.name, style = ppmText(14f, FontWeight.Medium, lineHeight = 20f).copy(color = tokens.text.color))
                    if (model.installed) BasicText("Installed", style = note)
                }
                val download = if (model.installed) "" else " · Download ${Math.round(model.downloadBytes / 1_000_000.0)} MB"
                BasicText("${langsLabel(model.langs)} · ${model.voices.size} voices$download · ${model.license.name}", style = note)
                if (model.cpuNote.isNotEmpty()) BasicText(model.cpuNote, style = note)
            }
            if (model.installed) {
                SettingsActionButton("Remove", outline = true, enabled = !busy && !status.running) { onRemove() }
            } else if (!running && !agreeing && !blocked && status.missingTool == null) {
                SettingsActionButton("Install…", outline = true, enabled = !busy && !status.running) { onAsk() }
            }
        }
        if (!model.installed && blocked) {
            BasicText(
                "This computer's CPU has neither AVX-VNNI nor AVX-512 VNNI, which this model needs. Install the model without \"(int8)\" instead.",
                style = warn,
            )
        } else if (!model.installed) {
            status.missingTool?.let { BasicText("Installing needs $it on this host first, for example: sudo apt install $it", style = warn) }
        }
        if (running && job != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PpmIcon(ProductIcon.Loader2, 14.dp, tokens.text2.color, spinning = true)
                val pct = if (job.totalBytes > 0) Math.round(job.receivedBytes * 100.0 / job.totalBytes) else 0
                BasicText(if (job.phase == "verify") "Checking it runs…" else "Downloading the ${job.phase}… $pct%", style = note)
            }
        }
        job?.error?.let { BasicText("Install failed: $it", style = ppmText(12f, lineHeight = 16f).copy(color = tokens.error.color)) }
        if (agreeing && !model.installed && !running) {
            val license = model.license
            if (license.kind == "openRail") {
                BasicText(
                    "The voice model is licensed under the ${license.name} license. You may use it, also commercially, as long as you do not use it to:",
                    style = body,
                )
                for (r in license.restrictions) BasicText("•  $r", style = note)
            } else {
                BasicText(
                    "The voice model is licensed under the ${license.name}. You may use, change and share it, also commercially; its copyright notice stays with it.",
                    style = body,
                )
                if (license.notice.isNotEmpty()) BasicText(license.notice, style = note.copy(fontFamily = FontFamily.Monospace))
                for (c in license.caveats) BasicText(c, style = note)
            }
            if (license.url.isNotEmpty()) BasicText(license.url, style = note)
            VoiceSwitchRow("I agree to the model's license", null, agreed, busy) { onAgree(it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsActionButton("Install", enabled = agreed && !busy && !status.running) { onInstall() }
                SettingsActionButton("Cancel", outline = true) { onCancel() }
            }
        }
    }
}
