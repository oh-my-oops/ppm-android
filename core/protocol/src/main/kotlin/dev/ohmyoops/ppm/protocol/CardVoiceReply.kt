package dev.ohmyoops.ppm.protocol

/*
 * A spoken reply to one of the PPM Assistant's cards (`card-voice-reply.ts`): what the reply route
 * takes, and what the mic beside a card's field shows. A reply is typed or spoken, never both: the
 * server makes the whole text the transcript of the voice part, so typed words sent beside a
 * recording would be presented as said. The server calls a reply spoken only with the receipt
 * `POST …/chat/upload` handed out for that very recording.
 */

/** The `voice` of a card reply: the stored recording, its length, and the upload route's receipt. */
data class CardVoiceRoute(val path: String, val durationSec: Double, val receipt: String)

/** What the card's reply route takes for a spoken reply: the transcript as the user left it, and the recording. */
data class CardVoiceReply(val text: String, val voice: CardVoiceRoute)

/**
 * `cardVoiceReply`: the reply for a ready recording, or null — with no receipt the server would
 * refuse it, and an emptied transcript has nothing to say.
 */
fun cardVoiceReply(transcript: String, path: String, durationSec: Double, receipt: String?): CardVoiceReply? {
    if (receipt.isNullOrEmpty() || transcript.isBlank()) return null
    return CardVoiceReply(transcript, CardVoiceRoute(path, durationSec, receipt))
}

/**
 * A spoken answer moved into a card's field (the set of decisions' Other), where the user reads
 * and edits it like typed words: the recording, plus what learning from an edit compares with.
 */
data class HeldVoice(
    val path: String,
    val durationSec: Double,
    val receipt: String,
    /** The transcript as PPM put it in the field. */
    val shown: String,
    /** Whisper's own text, before the tidy-up. */
    val raw: String? = null,
) {
    /** `routeVoice`: the part the reply route takes. */
    fun route() = CardVoiceRoute(path, durationSec, receipt)
}

const val CARD_MIC_LABEL = "Answer by voice"
const val CARD_MIC_TYPED_REASON = "Answer by voice or in writing: clear the typed words to record"
const val CARD_MIC_DRAFT_REASON = "One voice message per reply. Remove this one to record another."

/** What the mic beside a card's field shows (`CardMicState`). */
sealed interface CardMicState {
    data object Hidden : CardMicState
    data class Ready(val label: String) : CardMicState
    data class Recording(val label: String) : CardMicState
    data class Blocked(val label: String) : CardMicState
}

/** `cardMicState`. */
fun cardMicState(enabled: Boolean, typed: String, hasDraft: Boolean, recording: Boolean, hasImages: Boolean = false): CardMicState = when {
    !enabled -> CardMicState.Hidden
    recording -> CardMicState.Recording("Stop recording")
    hasDraft -> CardMicState.Blocked(CARD_MIC_DRAFT_REASON)
    typed.isNotBlank() || hasImages -> CardMicState.Blocked(CARD_MIC_TYPED_REASON)
    else -> CardMicState.Ready(CARD_MIC_LABEL)
}
