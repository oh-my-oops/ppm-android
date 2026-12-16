package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.ChatSuggestion
import dev.ohmyoops.ppm.protocol.NextStepBox

/**
 * The decisions behind the two offers after a turn (`next-message-suggestion.ts`, `next-step.ts`):
 * whether a suggestion or the next-step box is shown, and whether one that arrives is out of date.
 */
object NextOffers {
    /** How many turn ids a chat remembers to tell an old offer from a new one. */
    const val SEEN_TURN_IDS_KEPT = 20

    /** [seen] with [turnId] as its newest entry, keeping the last [SEEN_TURN_IDS_KEPT]. */
    fun rememberTurnId(seen: List<String>, turnId: String): List<String> {
        val next = seen.filter { it != turnId } + turnId
        return if (next.size > SEEN_TURN_IDS_KEPT) next.takeLast(SEEN_TURN_IDS_KEPT) else next
    }

    /**
     * An offer follows a turn this chat already saw a newer turn after. A turn never seen start
     * (another device's, one from before the chat connected), or none named, is kept.
     */
    fun isStale(turnId: String?, seen: List<String>): Boolean {
        if (turnId == null) return false
        val at = seen.indexOf(turnId)
        return at != -1 && at != seen.lastIndex
    }

    /** The box to draw: only while the chat is idle and nothing holds the composer (`nextStepToShow`). */
    fun nextStepToShow(box: NextStepBox?, idle: Boolean, disabled: Boolean): NextStepBox? =
        box?.takeIf { idle && !disabled }

    /**
     * Whether a key press in the composer presses the box's first reply (`pressesFirstReply`): Ctrl+Enter
     * (⌘+Enter) with nothing typed. With a draft, the keys keep whatever they did before.
     */
    fun pressesFirstReply(enter: Boolean, ctrlOrMeta: Boolean, shift: Boolean, alt: Boolean, composerText: CharSequence): Boolean =
        enter && ctrlOrMeta && !shift && !alt && composerText.isBlank()

    /**
     * The suggestion to offer (`suggestionToShow`): idle chat, an exactly empty box, not hidden for
     * good from its chip, and never while the next-step box shows (its first reply is the AI's own pick).
     */
    fun suggestionToShow(
        suggestion: ChatSuggestion?,
        hiddenId: String?,
        idle: Boolean,
        composerEmpty: Boolean,
        disabled: Boolean,
        nextStepShown: Boolean,
    ): ChatSuggestion? {
        if (suggestion == null || nextStepShown || !idle || !composerEmpty || disabled) return null
        return suggestion.takeUnless { it.id == hiddenId }
    }

    /** The feedback already sent for one suggestion. */
    data class FeedbackSent(val id: String, val used: Boolean = false, val dismissed: Boolean = false)

    /**
     * The new record when [action] (`used` or `dismissed`) on suggestion [id] should go to the server,
     * null when not: each action goes out once, and nothing after `used` (`feedbackToSend`).
     */
    fun feedbackToSend(sent: FeedbackSent?, id: String, action: String): FeedbackSent? {
        val prev = sent?.takeIf { it.id == id } ?: FeedbackSent(id)
        if (prev.used) return null
        return when (action) {
            "used" -> prev.copy(used = true)
            "dismissed" -> if (prev.dismissed) null else prev.copy(dismissed = true)
            else -> null
        }
    }
}
