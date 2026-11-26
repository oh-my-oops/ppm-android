package dev.ohmyoops.ppm.state.webbrowser

import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserFrame
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Decodes pictures newest first, off the thread that delivers them (`frame-renderer.ts`): while one
 * is being decoded, a later arrival replaces any picture still waiting, so a slow device skips
 * pictures rather than falling behind. Each picture is acknowledged once shown (or skipped), and
 * that acknowledgement is what lets the server send the next one (`screencast-pacer.ts`).
 *
 * [decode] runs on [dispatcher] (a background pool by default); [show] receives its result there
 * too, and must only publish it (a flow the UI collects), never wait on the UI thread.
 */
class LatestFrameDecoder<T : Any>(
    private val scope: CoroutineScope,
    private val decode: (WebBrowserFrame.Picture) -> T?,
    private val show: (T, WebBrowserFrame.Picture) -> Unit,
    private val ack: (Long) -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val lock = Any()
    private var waiting: WebBrowserFrame.Picture? = null
    private var decoding = false

    /** Pictures shown; read by tests. */
    @Volatile
    var drawn = 0
        private set

    fun push(frame: WebBrowserFrame.Picture) {
        val skipped: WebBrowserFrame.Picture?
        val start: Boolean
        synchronized(lock) {
            skipped = waiting
            waiting = frame
            start = !decoding
            if (start) decoding = true
        }
        // Skipped, but it counts as handled.
        skipped?.let { ack(it.seq) }
        if (start) scope.launch(dispatcher) { drain() }
    }

    private fun drain() {
        while (true) {
            val frame = synchronized(lock) {
                val next = waiting
                waiting = null
                if (next == null) decoding = false
                next
            } ?: return
            try {
                val image = decode(frame)
                if (image != null) {
                    show(image, frame)
                    drawn++
                }
            } catch (_: Exception) {
                // A truncated JPEG is dropped; the next picture repaints everything.
            }
            ack(frame.seq)
        }
    }
}
