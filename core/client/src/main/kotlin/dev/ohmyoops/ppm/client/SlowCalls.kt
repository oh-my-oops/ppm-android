package dev.ohmyoops.ppm.client

import okhttp3.Call
import okhttp3.Connection
import okhttp3.Dispatcher
import okhttp3.EventListener
import okhttp3.Handshake
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Names every request that waited [thresholdMs] or more for its answer, with the time each step
 * reached (`queued`, `dns`, `connect`, `tls`, `sent`, `headers`…), so the Logs window shows where
 * the wait was. On 2026-12-08 the phone's chat list spun for minutes while the server answered in
 * milliseconds and nothing was on the network; this is how the next one gets explained.
 *
 * A request is named once: when its answer starts after the threshold, when it fails after it,
 * or by [sweep] while it is still waiting. Only the method and path are named, never the query
 * (sockets carry `?token=`) nor any header. The time to the answer's headers is what counts, so
 * an event stream that stays open is not slow.
 */
class SlowCalls(
    private val report: (String) -> Unit,
    private val thresholdMs: Long = 5_000L,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
    private val dispatcher: () -> Dispatcher? = { null },
) : EventListener.Factory {
    private inner class Tracker(private val call: Call) : EventListener() {
        private val startedAt = now()
        private val marks = ArrayList<Pair<String, Long>>()

        @Volatile
        private var done = false

        @Volatile
        var reported = false
            private set

        @Synchronized
        private fun mark(step: String) {
            marks += step to (now() - startedAt)
        }

        val waitedMs: Long get() = now() - startedAt

        fun stillWaiting(): Boolean = !done && !reported

        @Synchronized
        fun line(outcome: String): String {
            val request: Request = call.request()
            val steps = marks.joinToString(" ") { (step, at) -> "$step+${seconds(at)}" }
            val queue = dispatcher()?.let { "; ${it.runningCallsCount()} running, ${it.queuedCallsCount()} queued" }.orEmpty()
            return "${request.method} ${request.url.encodedPath} $outcome after ${seconds(waitedMs)} s: $steps$queue"
        }

        fun name(outcome: String) {
            if (reported) return
            reported = true
            report(line(outcome))
        }

        private fun finish(outcome: String) {
            done = true
            inFlight.remove(call)
            if (waitedMs >= thresholdMs) name(outcome)
        }

        override fun callStart(call: Call) = mark("start")
        override fun dispatcherQueueStart(call: Call, dispatcher: Dispatcher) = mark("queued")
        override fun dispatcherQueueEnd(call: Call, dispatcher: Dispatcher) = mark("dequeued")
        override fun dnsStart(call: Call, domainName: String) = mark("dns")
        override fun dnsEnd(call: Call, domainName: String, inetAddressList: List<InetAddress>) = mark("dnsEnd")
        override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) = mark("connect")
        override fun secureConnectStart(call: Call) = mark("tls")
        override fun secureConnectEnd(call: Call, handshake: Handshake?) = mark("tlsEnd")
        override fun connectFailed(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy, protocol: Protocol?, ioe: IOException) = mark("connectFailed")
        override fun connectionAcquired(call: Call, connection: Connection) = mark("connection")
        override fun requestHeadersEnd(call: Call, request: Request) = mark("sent")
        override fun responseHeadersStart(call: Call) = mark("answer")
        override fun responseHeadersEnd(call: Call, response: Response) {
            mark("headers")
            finish("answered ${response.code}")
        }

        override fun callFailed(call: Call, ioe: IOException) {
            mark("failed")
            finish("failed (${ioe.javaClass.simpleName})")
        }

        override fun callEnd(call: Call) {
            done = true
            inFlight.remove(call)
        }
    }

    private val inFlight = ConcurrentHashMap<Call, Tracker>()

    override fun create(call: Call): EventListener = Tracker(call).also { inFlight[call] = it }

    /** Names each request still waiting for its answer past the threshold, once. */
    fun sweep() {
        for (tracker in inFlight.values) {
            if (tracker.stillWaiting() && tracker.waitedMs >= thresholdMs) tracker.name("still waiting")
        }
    }

    private fun seconds(ms: Long) = String.format(Locale.ROOT, "%.1f", ms / 1000.0)
}
