package dev.ohmyoops.ppm.state.remotedesktop

import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * Remote Desktop on a phone (web `use-remote-desktop-touch.ts`, `remote-desktop-touch-gesture-tracker.ts`,
 * `remote-desktop-double-tap-drag.ts`, `remote-desktop-zoom-follow.ts`, `remote-desktop-cursor-size.ts`):
 * hold a finger for a right click, the toolbar's armed Right click, two fingers right-clicking at the
 * cursor in Mouse mode, tap-then-drag drag and drop in Mouse mode, the zoomed picture following the
 * cursor, and the pointer size. Every rule here is plain Kotlin so it can be replayed in JVM tests;
 * the viewer only turns `MotionEvent`s into the calls below.
 */

/** Holding one finger still this long is a right click (TeamViewer and Windows App both do it). */
const val LONG_PRESS_MS = 500L

/** How long the ring marking where a right click landed stays on screen. */
const val CLICK_FEEDBACK_MS = 450L

// ── Double-tap drag (Mouse mode) ──────────────────────────────────────

/** The second touch must start this soon after the tap's finger lifted. */
const val DOUBLE_TAP_WINDOW_MS = 300L

/** The drag's press waits this long after the tap's click, longer than Windows' 500 ms
 *  double-click time, or Explorer reads tap + press as a double click and opens the file. */
const val DOUBLE_CLICK_GUARD_MS = 550L

class DoubleTapDrag(
    /** The cursor when the second touch started: where the left button goes down. */
    val startCursor: RdFraction,
    /** Clock time before which the press must not be sent. */
    val earliestDownAt: Long,
) {
    var downSent: Boolean = false
}

/** A drag candidate for a touch starting at [now], or null when it is not a second touch soon
 *  enough after a left-click tap. */
fun beginDoubleTapDrag(lastLeftTapEndAt: Long?, now: Long, cursor: RdFraction): DoubleTapDrag? {
    if (lastLeftTapEndAt == null || now - lastLeftTapEndAt > DOUBLE_TAP_WINDOW_MS) return null
    return DoubleTapDrag(startCursor = cursor, earliestDownAt = lastLeftTapEndAt + DOUBLE_CLICK_GUARD_MS)
}

/** The left button going down at the drag's start, then the host cursor catching up with the
 *  virtual one (which may already have moved on the phone). */
fun pressDragButton(drag: DoubleTapDrag, cursor: RdFraction): List<JsonElement> {
    if (drag.downSent) return emptyList()
    drag.downSent = true
    return listOf(
        pointerJsonMessage(drag.startCursor.xFrac, drag.startCursor.yFrac, "left", true),
        pointerJsonMessage(cursor.xFrac, cursor.yFrac, null, null),
    )
}

/** Ends a drag that moved: the press if it has not gone out yet, then the release at the cursor. */
fun releaseDragButton(drag: DoubleTapDrag, cursor: RdFraction): List<JsonElement> =
    pressDragButton(drag, cursor) + pointerJsonMessage(cursor.xFrac, cursor.yFrac, "left", false)

/** How long to wait before pressing, 0 when the press may go out at once. */
fun dragPressDelay(drag: DoubleTapDrag, now: Long): Long = max(0L, drag.earliestDownAt - now)

// ── Zoom follow ───────────────────────────────────────────────────────

/** How close to an edge of the view the cursor may come before the picture follows it (dp). */
const val FOLLOW_EDGE_MARGIN_DP = 48.0

private fun followAxis(
    pan: Double,
    frac: Double,
    videoStart: Double,
    videoSize: Double,
    boxStart: Double,
    boxSize: Double,
    scale: Double,
    margin: Double,
): Double {
    val centre = boxStart + boxSize / 2.0
    val base = videoStart + frac * videoSize
    val onScreen = centre + pan + (base - centre) * scale
    // A view too small for two margins keeps the cursor anywhere in its middle half instead.
    val m = min(margin, boxSize / 4.0)
    val lo = boxStart + m
    val hi = boxStart + boxSize - m
    var next = pan
    if (onScreen < lo) next = pan + (lo - onScreen) else if (onScreen > hi) next = pan + (hi - onScreen)
    if (next == pan) return pan
    // Never slide the picture's edge past the view's edge; a pan the user took further is not undone.
    val overflow = abs((videoSize * scale) / 2.0 - boxSize / 2.0)
    val lowest = min(-overflow, pan)
    val highest = max(overflow, pan)
    return next.coerceIn(lowest, highest)
}

/**
 * Keeps the virtual cursor on screen while zoomed in, the way TeamViewer and Windows App do: once
 * Mouse mode drags the cursor within [edgeMarginPx] of an edge of the view, the zoomed picture
 * slides under it. [video] is the letterboxed video rect and [box] the container, both at rest.
 * Returns [transform] itself when nothing needs to move, so callers can compare by identity.
 */
fun followCursor(
    transform: ZoomPanTransform,
    cursor: RdFraction,
    video: RdRect,
    box: RdRect,
    edgeMarginPx: Double = FOLLOW_EDGE_MARGIN_DP,
): ZoomPanTransform {
    if (transform.scale <= 1.0) return transform // the whole desktop is already in view
    val panX = followAxis(transform.panX, cursor.xFrac, video.left, video.width, box.left, box.width, transform.scale, edgeMarginPx)
    val panY = followAxis(transform.panY, cursor.yFrac, video.top, video.height, box.top, box.height, transform.scale, edgeMarginPx)
    if (panX == transform.panX && panY == transform.panY) return transform
    return ZoomPanTransform(transform.scale, panX, panY)
}

// ── Pointer size ──────────────────────────────────────────────────────

/** Diameter of the phone viewer's virtual cursor (Mouse mode) in dp, whatever the zoom. Small is
 *  the size the marker has always had. */
val RD_CURSOR_SIZE_DP: Map<String, Int> = linkedMapOf("small" to 14, "medium" to 22, "large" to 32)

val RD_CURSOR_SIZES: List<Pair<String, String>> = listOf("small" to "Small", "medium" to "Medium", "large" to "Large")

/** A stored value is untrusted: anything else is Small. */
fun parseCursorSize(value: String?): String = if (value == "medium" || value == "large") value else "small"

// ── The gesture engine ────────────────────────────────────────────────

/** Schedules [block] after [delayMs]; the returned function cancels it. */
fun interface RdTimers {
    fun schedule(delayMs: Long, block: () -> Unit): () -> Unit
}

/** What the engine reads and changes in the viewer. Read at the moment it is needed, so a timer
 *  that fires later sees the current mode, zoom and cursor. */
interface RdTouchHost {
    val mode: String
    val transform: ZoomPanTransform
    val cursor: RdFraction
    val rightClickArmed: Boolean
    val densityScale: Double
    fun applyTransform(transform: ZoomPanTransform)
    fun applyCursor(cursor: RdFraction)

    /** A right click went out at [at]; [usedArmed] when the toolbar's Right click made it one. */
    fun onRightClick(at: RdFraction, usedArmed: Boolean) {}

    /** A long press registered (a short buzz). */
    fun onLongPress() {}
}

/**
 * One-, two- and many-finger touches on the stage, decided as the web's touch hook decides them.
 * [send] must deliver at once and in order (after any pending coalesced move); [enqueueMove] is a
 * cursor move that may be coalesced to one per frame.
 */
class RdTouchEngine(
    private val host: RdTouchHost,
    private val send: (JsonElement) -> Unit,
    private val enqueueMove: (Double, Double) -> Unit,
    private val timers: RdTimers,
    private val clock: () -> Long,
) {
    private var single: SingleTrack? = null
    private var two: TwoFingerTrack? = null
    private var longPress: (() -> Unit)? = null
    private var dragPress: (() -> Unit)? = null
    /** Mouse mode: when the last one-finger touch ended as a left-click tap. */
    private var lastLeftTapEndAt: Long? = null
    /** The container at the start of the current one-finger touch: the view Mouse mode keeps the
     *  cursor inside while zoomed. */
    private var restBox: RdRect? = null

    private fun clearLongPress() {
        longPress?.invoke()
        longPress = null
    }

    private fun clearDragPress() {
        dragPress?.invoke()
        dragPress = null
    }

    private fun sendAll(msgs: List<JsonElement>) {
        for (m in msgs) send(m)
    }

    /** Sends a click and, when it was a right click, reports where it landed. */
    private fun sendClick(msgs: List<JsonElement>, usedArmed: Boolean) {
        sendAll(msgs)
        val first = msgs.firstOrNull() ?: return
        if (first["button"].string != "right") return
        val at = RdFraction(first["xFrac"].double ?: 0.0, first["yFrac"].double ?: 0.0)
        host.onRightClick(at, usedArmed)
    }

    /** Lets go of a left button a drag pressed on the host, for a touch that ends without its own
     *  up (a second finger, a cancel). */
    private fun releaseHeldButton() {
        clearDragPress()
        val st = single ?: return
        if (st.moved && host.mode == "touch") {
            sendAll(resolveSingleTouchCancel(st, "touch", host.transform, host.cursor, host.densityScale))
        } else if (st.drag?.downSent == true) {
            val c = host.cursor
            send(pointerJsonMessage(c.xFrac, c.yFrac, "left", false))
        }
    }

    /** The first finger went down at ([x], [y]); [video] is the letterboxed picture, [box] the stage. */
    fun down(x: Double, y: Double, video: RdRect, box: RdRect) {
        clearLongPress()
        restBox = box
        two = null
        val now = clock()
        val drag = if (host.mode == "mouse" && !host.rightClickArmed) beginDoubleTapDrag(lastLeftTapEndAt, now, host.cursor) else null
        lastLeftTapEndAt = null
        val track = beginSingleTouch(x, y, video, now, drag)
        single = track
        if (drag != null) return // a drag waiting to happen, not a hold
        longPress = timers.schedule(LONG_PRESS_MS) {
            longPress = null
            if (single !== track) return@schedule
            val r = resolveLongPress(track, host.mode, host.transform, host.cursor, host.densityScale) ?: return@schedule
            host.onLongPress()
            sendClick(r.messages, host.rightClickArmed)
        }
    }

    /** A second finger joined: the one-finger touch ends and a two-finger one starts. */
    fun secondFinger(a: RdPoint, b: RdPoint) {
        clearLongPress()
        // A drag the first finger had started would otherwise leave the host's left button held.
        releaseHeldButton()
        single = null
        lastLeftTapEndAt = null
        two = beginTwoFingerTouch(a, b, host.transform.scale, clock())
    }

    /** Three or more fingers: not a gesture this viewer understands — drop tracking. */
    fun extraFingers() {
        clearLongPress()
        releaseHeldButton()
        single = null
        two = null
    }

    val tracksOneFinger: Boolean get() = single != null
    val tracksTwoFingers: Boolean get() = two != null

    fun moveOne(x: Double, y: Double) {
        val st = single ?: return
        val r = advanceSingleTouch(st, x, y, host.mode, host.transform, host.cursor, host.densityScale)
        if (st.moved) clearLongPress()
        r.message?.let { msg ->
            if (msg["button"].string != null) send(msg) else enqueueMove(msg["xFrac"].double ?: 0.0, msg["yFrac"].double ?: 0.0)
        }
        val cur = r.cursor
        if (cur != null) {
            host.applyCursor(cur)
            if (r.sendCursorMove) enqueueMove(cur.xFrac, cur.yFrac)
            // Zoomed in, the picture slides to keep the cursor in view. Moving the picture does not
            // move the cursor: its motion comes from the finger's own deltas.
            val box = restBox
            if (box != null) {
                val t = host.transform
                val followed = followCursor(t, cur, st.rect, box, FOLLOW_EDGE_MARGIN_DP * host.densityScale.coerceAtLeast(0.1))
                if (followed !== t) host.applyTransform(followed)
            }
        }
        val drag = st.drag
        if (r.beginDrag && drag != null) {
            val press = {
                dragPress = null
                if (single === st) sendAll(pressDragButton(drag, host.cursor))
            }
            val delay = dragPressDelay(drag, clock())
            if (delay == 0L) press() else dragPress = timers.schedule(delay, press)
        }
    }

    fun moveTwo(a: RdPoint, b: RdPoint) {
        val tt = two ?: return
        val r = advanceTwoFingerTouch(tt, a, b, host.transform, host.densityScale)
        r.transform?.let(host::applyTransform)
        val wPx = r.wheelDeltaPx
        if (wPx != null && wPx != 0.0) {
            send(buildJsonObject { put("type", "wheel"); put("dy", wheelDeltaForTouchDrag(wPx, host.densityScale)) })
        }
    }

    /** The one finger lifted at ([x], [y]). */
    fun upOne(x: Double, y: Double) {
        clearLongPress()
        clearDragPress()
        val st = single ?: return
        val armed = host.rightClickArmed
        val mode = host.mode
        val msgs = resolveSingleTouchEnd(
            st, x, y, mode, host.transform, host.cursor, clock(), host.densityScale,
            tapButton = if (armed) "right" else "left",
        )
        sendClick(msgs, armed)
        // Only a first tap opens the window for a drag: the second tap of a double click does not.
        val leftTap = msgs.size == 2 && msgs[0]["button"].string == "left"
        lastLeftTapEndAt = if (leftTap && st.drag == null && mode == "mouse") clock() else null
        single = null
    }

    /** A finger of a two-finger touch lifted; [video] is the letterboxed picture. */
    fun upTwo(video: RdRect) {
        clearLongPress()
        val tt = two ?: return
        sendClick(resolveTwoFingerEnd(tt, video, host.transform, clock(), host.mode, host.cursor), false)
        two = null
    }

    /** The viewer is going away: drop pending timers without sending anything. */
    fun dispose() {
        clearLongPress()
        clearDragPress()
        single = null
        two = null
        lastLeftTapEndAt = null
    }

    /** The system took the touch over (or the stage lost focus): release anything held. */
    fun cancel() {
        clearLongPress()
        // A button left down on the host would be worse than a dropped click.
        releaseHeldButton()
        single = null
        two = null
        lastLeftTapEndAt = null
    }
}
