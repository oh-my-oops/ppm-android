package dev.ohmyoops.ppm.state

import kotlin.math.abs

/**
 * The server's clock, as seen from this device (`server-clock.ts`).
 *
 * A chat puts rows this device made (the message just sent, the answer being streamed) beside rows
 * and items the server dated (history, the Assistant's cards) and places them by time. Dated with
 * the device's clock, a phone running fifteen seconds fast put a card made mid-answer above the
 * message just sent. So every row the chat makes is dated with [now].
 *
 * The offset is learned from `serverTime` on `session_state` and `message_accepted`. A sample is
 * the receive time minus the server's send time, i.e. the clock difference plus that message's
 * one-way latency, so the smallest of the recent samples is the closest to the difference itself.
 * Until a sample arrives the offset is 0: the device's clock, which is what every row used before.
 */
class ServerClock(private val device: () -> Long = System::currentTimeMillis) {
    private val samples = ArrayDeque<Long>()

    /** How far this device's clock runs ahead of the server's, in ms (negative: behind). */
    var offsetMs = 0L
        private set

    /** Records one server timestamp received now (or at [receivedAt], on the device's clock). */
    fun note(serverTime: Long?, receivedAt: Long = device()) {
        if (serverTime == null || serverTime <= 0) return
        val sample = receivedAt - serverTime
        // A sample this far from the others is a clock that was just set, not latency: start over.
        if (samples.isNotEmpty() && abs(sample - offsetMs) > RESET_JUMP_MS) samples.clear()
        samples.addLast(sample)
        if (samples.size > MAX_SAMPLES) samples.removeFirst()
        offsetMs = samples.min()
    }

    /** Now, on the server's clock (epoch ms). */
    fun now(): Long = device() - offsetMs

    private companion object {
        const val MAX_SAMPLES = 8
        const val RESET_JUMP_MS = 5 * 60_000L
    }
}

/**
 * Whether an idle `session_state` — the greeting a chat socket gets on every connect, reconnect
 * and resync, and after a model, effort or thinking change — has to reload the session's history
 * (`idleGreetingNeedsHistory`).
 *
 * Reloading swaps every row for the transcript's copy, which hands a turn back as one message per
 * block where the stream drew it as one: everything above a reader who scrolled up moves. A
 * greeting names the last event number the session broadcast; a chat holding that same number has
 * missed nothing. Still reloaded: a turn that ended while this chat thought it was running, a
 * replay too long for the server's buffer, and any greeting from a server too old to send the
 * number, which keeps the older rule (reload unless history has just loaded).
 */
fun idleGreetingNeedsHistory(replayWasTruncated: Boolean, wasIdle: Boolean, historyFresh: Boolean, serverSeq: Int?, clientSeq: Int): Boolean {
    if (replayWasTruncated || !wasIdle) return true
    if (historyFresh) return false
    // A different number either way means events this chat never saw: newer ones, or a server that
    // restarted (its numbering starts again) and may have run turns since.
    if (serverSeq != null) return serverSeq != clientSeq
    return true
}
