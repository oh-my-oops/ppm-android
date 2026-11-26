package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import dev.ohmyoops.ppm.protocol.Question

/**
 * A chat's question answered somewhere else (a PPM Assistant card mirroring it): the very form the
 * chat that asked shows, with its options, "Other" where the question takes typed text, Submit and
 * Skip, answering by question id with several choices kept apart (`answersById`).
 *
 * With a [voice] target its "Other" also takes a spoken answer: the transcript lands in the field
 * (an answer to a question is words, as on Telegram, so the recording is deleted), and with "Read
 * the transcript before sending" off it is submitted at once when nothing else is missing.
 */
@Composable
fun MirroredQuestionForm(
    questions: List<Question>,
    freeText: List<Boolean>,
    onSubmit: (Map<String, List<String>>) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    voice: CardVoiceTarget? = null,
) {
    val recorder = rememberCardVoice(voice)
    QuestionCard(
        questions,
        onSubmit = {},
        onSkip = onSkip,
        modifier = modifier,
        autoFocus = false,
        freeText = freeText,
        onSubmitLists = onSubmit,
        otherExtra = recorder?.let { r ->
            { typed, setTyped, submitWith ->
                val ready = r.ready
                LaunchedEffect(ready) {
                    if (ready == null) return@LaunchedEffect
                    if (r.autoSend) submitWith(ready.shown) else setTyped(ready.shown)
                    r.remove()
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        CardVoiceMic(r, typed, tag = "question-voice-mic")
                    }
                    r.Area(onSubmit = {})
                }
            }
        },
    )
}
