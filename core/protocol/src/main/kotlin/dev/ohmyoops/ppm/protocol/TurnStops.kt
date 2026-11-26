package dev.ohmyoops.ppm.protocol

/**
 * The kinds of [TurnStop] that get a way out of their own (`src/shared/turn-stop.ts`): Claude Code
 * no longer having the chat, and the Claude CLI signed out.
 */
object TurnStops {
    /** The first line of every "gone from Claude Code" stop: the headline the chat's note shows. */
    const val SESSION_MISSING_HEAD = "Claude Code no longer has this chat's history"
    private const val RECOVERY_OFF_MARK = "Recovery is off"
    private const val SIGNED_OUT_HEAD = "Claude Code on this computer is signed out."

    /** Claude Code no longer had the conversation and PPM did not carry it over (`isSessionMissingStop`). */
    fun isSessionMissing(stop: TurnStop): Boolean = stop.subtype == "error_session_missing"

    /** An error event carrying that stop: the chat shows the note instead of an error line. */
    fun isSessionMissingMessage(text: String): Boolean = text.startsWith(SESSION_MISSING_HEAD)

    /** The stop came with recovery switched off, so turning it on would have saved this chat. */
    fun recoveryOff(stop: TurnStop): Boolean = RECOVERY_OFF_MARK in stop.message

    /** A Claude CLI running on its own sign-in, signed out (`isCliSignedOutStop`). */
    fun isCliSignedOut(stop: TurnStop): Boolean = stop.message.startsWith(SIGNED_OUT_HEAD)
}
