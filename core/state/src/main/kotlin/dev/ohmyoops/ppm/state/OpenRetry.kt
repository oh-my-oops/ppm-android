package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.client.PpmError

/**
 * When the app opens a server and the first read fails (Tailscale still off, the machine asleep,
 * a proxy answering 502 while PPM restarts) nothing else notices: [HealthWatch] only knows an
 * outage it saw with its own checks, so a server that answers again is "up while up" and the
 * app would stay on the error until it is killed.
 *
 * This is the retry for that open: [failed] says how long to wait (2 s, 4, 8, 16, then 30 s,
 * for as long as it keeps failing), and [kick] lets a network change, the app coming to the
 * front or a tap on Retry skip the wait. A kick within [minGapMs] of the last attempt is
 * ignored, since a network change arrives as a burst of callbacks.
 */
class OpenRetry(private val minGapMs: Long = MIN_GAP_MS) {
    /** The open failed and has not succeeded since. */
    var pending = false
        private set

    private var failures = 0
    private var lastAttemptAt: Long? = null

    /** An attempt to open the server starts at [now]. */
    fun attemptStarted(now: Long) {
        lastAttemptAt = now
    }

    /** The attempt failed in a way that can pass; returns the wait before the next one. */
    fun failed(): Long {
        pending = true
        val wait = minOf(BASE_MS shl minOf(failures, 4), MAX_MS)
        failures++
        return wait
    }

    /** The open worked. */
    fun succeeded() = reset()

    /** Another server, or no server: nothing is waiting any more. */
    fun reset() {
        pending = false
        failures = 0
        lastAttemptAt = null
    }

    /**
     * True when a failed open should be tried now instead of after its wait. The wait starts
     * over, so a server that is still down is tried again 2 s after this one fails.
     */
    fun kick(now: Long): Boolean {
        if (!pending) return false
        val last = lastAttemptAt
        if (last != null && now - last < minGapMs) return false
        failures = 0
        return true
    }

    companion object {
        const val BASE_MS = 2_000L
        const val MAX_MS = 30_000L
        const val MIN_GAP_MS = 1_000L

        /**
         * Whether [error] can pass by itself. A wrong password, a server too old for the app or
         * a bad address will fail the same way every time, so those wait for the user.
         */
        fun retryable(error: Throwable): Boolean = when (error) {
            is PpmError.Unreachable, is PpmError.BadResponse -> true
            is PpmError.Server -> error.status >= 500
            else -> false
        }
    }
}
