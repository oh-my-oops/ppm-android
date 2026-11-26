package dev.ohmyoops.ppm.app.ui.assistant

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ChatVoiceMessage
import dev.ohmyoops.ppm.app.ui.VoiceMessageChip
import dev.ohmyoops.ppm.app.ui.VoiceRecordingBar
import dev.ohmyoops.ppm.app.ui.VoiceTranscriptBlock
import dev.ohmyoops.ppm.app.ui.VoiceWhisperMissingDialog
import dev.ohmyoops.ppm.chat.CardVoiceRecorder
import dev.ohmyoops.ppm.chat.CardVoiceRecorders
import dev.ohmyoops.ppm.chat.CardVoiceTarget
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.protocol.HeldVoice
import dev.ohmyoops.ppm.state.VoiceGate
import kotlinx.coroutines.CoroutineScope

/**
 * The cards' voice recorders (`useCardVoiceReply`): the chat composer's own voice flow
 * ([ChatVoiceMessage] — Whisper on the host, the tidy-up, the misheard-word hints, learning from an
 * edit, "Read the transcript before sending"), pointed at the card's manager chat. One per field,
 * for as long as the field is shown.
 */
internal class AppCardVoice(private val model: AppModel) : CardVoiceRecorders {
    @Composable
    override fun rememberFor(target: CardVoiceTarget): CardVoiceRecorder? {
        val api = model.api
        val voice = remember(api, target) {
            // Only a card with a project can upload its recording (`uploadFile` answers null without one).
            if (api == null || target.projectName.isNullOrEmpty()) null
            else CardVoiceMessage(target, model.voiceMessageHost).also { it.attach(api, model.scope) }
        }
        DisposableEffect(voice) { onDispose { voice?.close() } }
        val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> voice?.message?.permitted(granted) }
        voice?.ask = { askMic.launch(Manifest.permission.RECORD_AUDIO) }
        return voice
    }
}

/**
 * One card field's voice: a [ChatVoiceMessage] whose box is the card. A card keeps no draft (its
 * recording is deleted when the field goes unsent), never queues a press, and sends through its
 * own route — so [ready] hands the recording over with the upload route's receipt, which is what
 * the server asks for before it calls a reply spoken.
 */
internal class CardVoiceMessage(target: CardVoiceTarget, host: ChatVoiceMessage.Host) : CardVoiceRecorder, ChatVoiceMessage.Box {
    override val project: String = target.projectName.orEmpty()
    override val sessionId: String? = target.sessionId
    override val providerId: String = target.providerId

    // A reply is typed or spoken, never both: the mic only starts on an empty field.
    override fun typed(): String = ""

    override var pendingSend: Boolean = false

    override fun sendIfQueued() = Unit

    override fun submit() = Unit

    val message = ChatVoiceMessage(this).also { it.host = host }

    /** Asks for the microphone; the field's permission launcher. */
    var ask: () -> Unit = {}

    fun attach(api: ApiClient, scope: CoroutineScope) = message.attach(api, scope, persist = null)

    /** The field went: the microphone goes, and an unsent recording is deleted. */
    fun close() = message.close()

    override val enabled: Boolean get() = message.enabled
    override val recording: Boolean get() = message.recording
    override val hasDraft: Boolean get() = message.draft != null

    /** `cardVoiceReply`: null without the receipt (the server would refuse it) or with an emptied transcript. */
    override val ready: HeldVoice?
        get() {
            val draft = message.draft?.takeIf { it.gate == VoiceGate.READY } ?: return null
            val part = message.voicePart()?.takeIf { it.transcript.isNotBlank() } ?: return null
            val receipt = message.receipt(part.path) ?: return null
            return HeldVoice(part.path, part.durationSec.toDouble(), receipt, part.transcript, draft.transcript.raw)
        }

    override val autoSend: Boolean get() = message.autoSendReady

    override fun toggle() = message.toggle(ask)

    override fun remove() {
        message.remove()
    }

    override fun sent() = message.sent()

    /** `CardVoiceDraftArea`: the recording under way, or the recording made and its transcript. */
    @Composable
    override fun Area(onSubmit: () -> Unit) {
        val mobile = LocalPpmMobile.current
        val recorder = message.activeRecorder
        val draft = message.draft
        if (recorder != null || draft != null) {
            Column(Modifier.fillMaxWidth().testTag("card-voice-area"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                recorder?.let { VoiceRecordingBar(it, onCancel = message::cancelRecording, onStop = message::stopRecording, mobile = mobile) }
                draft?.let { d ->
                    VoiceMessageChip(d, load = { message.audio() }, onRemove = { message.remove() })
                    VoiceTranscriptBlock(
                        d,
                        reviewBeforeSend = message.reviewBeforeSend,
                        queued = false,
                        enabled = true,
                        onTextChange = { message.setText(it) },
                        onRetry = { message.retry() },
                        onRemove = { message.remove() },
                        onSubmit = onSubmit,
                    )
                }
            }
        }
        if (message.whisperDialogOpen) {
            VoiceWhisperMissingDialog(mobile, onOpenSettings = { message.host?.let { it.openVoiceSettings() } }) { message.whisperDialogOpen = false }
        }
    }
}
