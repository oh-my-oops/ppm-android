package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.webTitle
import dev.ohmyoops.ppm.protocol.UnderstoodPair
import dev.ohmyoops.ppm.protocol.VoiceMessage
import dev.ohmyoops.ppm.protocol.VoicePart
import dev.ohmyoops.ppm.protocol.VoiceUnderstood

/**
 * A bubble's text and the voice part it ends with. Only the person's own message and only a
 * recording PPM stored: a task notification or a tool's output may print a marker line, and a
 * marker could name any file on the host.
 */
internal fun bubbleVoice(text: String, system: Boolean): VoiceMessage.Split {
    if (system) return VoiceMessage.Split(text, null)
    val split = VoiceMessage.split(text)
    val voice = split.voice
    return if (voice != null && VoiceMessage.isStoredPath(voice.path)) split else VoiceMessage.Split(text, null)
}

/**
 * The voice part of a sent message (`MessageVoicePart`): a divider when something was typed above
 * it, a player for the uploaded recording — fetched with the token on the first play — and the
 * transcript that was sent.
 */
@Composable
internal fun MessageVoicePart(voice: VoicePart, divider: Boolean) {
    val tokens = LocalPpmTokens.current
    val uploads = LocalChatImages.current
    Column(Modifier.testTag("voice-part")) {
        if (divider) {
            // `-mx-3 my-2 h-px bg-accent-wash-border`, inside the bubble's 12 dp padding.
            Box(Modifier.padding(vertical = 8.dp).fillMaxWidth().height(1.dp).background(tokens.accentWashBorder.color))
        }
        VoiceAudioPlayer(
            load = { uploads?.read(voice.path)?.bytes },
            durationSec = voice.durationSec,
            bars = 30,
            seed = voice.path,
            modifier = if (LocalPpmMobile.current) Modifier else Modifier.widthIn(min = 210.dp),
        )
        if (voice.transcript.isNotEmpty()) {
            SelectionContainer {
                BasicText(
                    voice.transcript,
                    Modifier.padding(top = 6.dp),
                    style = ppmText(14f, lineHeight = 14f * 1.5f).copy(color = tokens.text.color),
                )
            }
        }
    }
}

/**
 * "AI hiểu: BPM → PPM" (`VoiceUnderstoodLine`): the line an AI opens its answer with when it read
 * a word of a voice transcript differently, drawn as one quiet line above the answer.
 */
@Composable
fun VoiceUnderstoodLine(pairs: List<UnderstoodPair>) {
    val tokens = LocalPpmTokens.current
    val text = VoiceUnderstood.format(pairs)
    Row(
        Modifier.padding(bottom = 4.dp).webTitle("AI hiểu: $text").testTag("voice-understood"),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(ProductIcon.Sparkles, 14.dp, tokens.accent2.color, Modifier.padding(top = 1.dp))
        BasicText(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append("AI hiểu:") }
                append(" ")
                append(text)
            },
            style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color),
        )
    }
}

/**
 * Whether an assistant answer opens on a voice message (`opensVoiceAnswer`): the user message
 * before it carries voice hints and no assistant text was drawn since. Set by the transcript for
 * the answer's first text block.
 */
val LocalOpensVoiceAnswer = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * `opensVoiceAnswer` for the message at [index] ([item] reads one by position, the live answer one past
 * the last): every earlier message of its run has no text, and the user message before the run
 * carries voice hints.
 */
fun opensVoiceAnswer(index: Int, item: (Int) -> dev.ohmyoops.ppm.state.ChatItem?): Boolean {
    var j = index - 1
    while (j >= 0) {
        val previous = item(j) ?: return false
        if (previous.role != dev.ohmyoops.ppm.state.ChatItem.Role.ASSISTANT) break
        if (previous.answerText.isNotEmpty()) return false
        j--
    }
    val user = item(j) ?: return false
    return user.role == dev.ohmyoops.ppm.state.ChatItem.Role.USER && dev.ohmyoops.ppm.protocol.ChatMessageBlocks.decode(user.text).voiceHints != null
}
