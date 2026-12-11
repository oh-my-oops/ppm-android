package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.client.PpmError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The retry of a server that failed to open (Tailscale off at launch, then on). */
class OpenRetryTest {
    @Test
    fun `the wait doubles from 2 s and stops at 30 s`() {
        val retry = OpenRetry()
        val waits = List(8) { retry.failed() }
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L, 30_000L), waits)
    }

    @Test
    fun `a kick does nothing while nothing failed`() {
        val retry = OpenRetry()
        assertFalse(retry.kick(10_000))
        retry.failed()
        retry.succeeded()
        assertFalse(retry.pending)
        assertFalse(retry.kick(20_000))
    }

    @Test
    fun `the network coming back skips the wait and starts the backoff over`() {
        val retry = OpenRetry()
        retry.attemptStarted(0)
        repeat(5) { retry.failed() }
        assertTrue(retry.pending)
        assertTrue(retry.kick(5_000))
        retry.attemptStarted(5_000)
        // Still down: the next wait is the first one again, not 30 s.
        assertEquals(2_000L, retry.failed())
    }

    @Test
    fun `a burst of network callbacks starts one attempt`() {
        val retry = OpenRetry()
        retry.attemptStarted(0)
        retry.failed()
        assertTrue(retry.kick(5_000))
        retry.attemptStarted(5_000)
        assertFalse(retry.kick(5_000))
        assertFalse(retry.kick(5_900))
        // An attempt that has run for a second is the one that was hung on the old network.
        assertTrue(retry.kick(6_000))
    }

    @Test
    fun `an attempt that worked clears the wait`() {
        val retry = OpenRetry()
        retry.failed()
        retry.failed()
        retry.succeeded()
        assertFalse(retry.pending)
        assertEquals(2_000L, retry.failed())
    }

    @Test
    fun `reset forgets a failure of another server`() {
        val retry = OpenRetry()
        retry.attemptStarted(0)
        retry.failed()
        retry.reset()
        assertFalse(retry.kick(10_000))
    }

    @Test
    fun `only what can pass by itself is retried`() {
        assertTrue(OpenRetry.retryable(PpmError.Unreachable("The server did not answer in time.")))
        assertTrue(OpenRetry.retryable(PpmError.BadResponse("The server answered HTTP 502.")))
        assertTrue(OpenRetry.retryable(PpmError.Server(503, "Service Unavailable")))
        assertFalse(OpenRetry.retryable(PpmError.Server(404, "Not found")))
        assertFalse(OpenRetry.retryable(PpmError.Unauthorized()))
        assertFalse(OpenRetry.retryable(PpmError.OutdatedServer()))
        assertFalse(OpenRetry.retryable(PpmError.InvalidUrl()))
        assertFalse(OpenRetry.retryable(IllegalStateException("bug")))
    }
}
