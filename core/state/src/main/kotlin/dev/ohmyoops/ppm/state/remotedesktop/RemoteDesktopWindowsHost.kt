package dev.ohmyoops.ppm.state.remotedesktop

import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement

/*
 * What a viewer sees of a Windows host beyond the stream: the checklist's `choice` rows and host
 * actions (`use-remote-desktop-readiness.ts`, `remote-desktop-host-action-button.tsx`), the helper's
 * safety net (`use-headless-rescue.ts`, `remote-desktop-rescue-notice.tsx`), the picture that
 * confirms it (`use-picture-proof.ts`), the input-blocked bar (`remote-desktop-input-blocked-bar.tsx`)
 * and Settings' headless helper (`remote-desktop-headless-helper.tsx`). Pure, so tested on the JVM.
 */

// ── Checklist ─────────────────────────────────────────────────────────

/** A `choice` row still unanswered: the host works, but the user is asked first (`hasOpenChoice`). */
fun hasOpenChoice(caps: RemoteDesktopCapabilities): Boolean =
    caps.requirements.any { !it.ok && it.gates == "choice" }

/** The small note beside an unmet row's title. */
fun requirementGateLabel(gates: String): String = when (gates) {
    "video" -> "required"
    "choice" -> "choose one"
    else -> "for mouse & keyboard"
}

/** After a host action the host has not answered yet, one more read once it likely has (measured: 27 s). */
const val PENDING_RECHECK_MS: Long = 30_000L

/**
 * What a host action reports back (`HostActionResult`); [message] only for actions with a real
 * outcome to tell. [pending]: the host started it but has not said how it went — not a failure.
 */
data class HostActionResult(val ok: Boolean, val message: String? = null, val pending: Boolean = false) {
    /** How the line under the button reads: `ok`, `pending` or `failed` (`data-result`). */
    val kind: String get() = if (ok) "ok" else if (pending) "pending" else "failed"

    companion object {
        /** The route's `data`; anything else (an older host's empty answer) reads as done with nothing to say. */
        fun from(json: JsonElement?): HostActionResult {
            if (json?.obj == null) return HostActionResult(ok = true)
            return HostActionResult(
                ok = json["ok"].bool ?: false,
                message = json["message"].string?.takeIf { it.isNotEmpty() },
                pending = json["pending"].bool == true,
            )
        }
    }
}

// ── The helper's safety net ───────────────────────────────────────────

const val RESCUE_POLL_MS: Long = 5_000L

/** A confirm that failed (not one still pending) is tried again no sooner than this. */
const val CONFIRM_RETRY_MS: Long = 60_000L

/** The helper's `RESCUE_MINUTES`, as the web's notice states it. */
const val RESCUE_MINUTES_SHOWN: Int = 5

/** The armed net: its `Rescue` task runs at [deadlineMs] unless confirmed. */
data class RescueState(val action: String, val armedMs: Double, val deadlineMs: Double) {
    companion object {
        /** Anything else (an older host's answer, a half-written record) means nothing is armed. */
        fun from(json: JsonElement?): RescueState? {
            val action = json["action"].string ?: return null
            val armed = json["armedMs"].double?.takeIf { it.isFinite() } ?: return null
            val deadline = json["deadlineMs"].double?.takeIf { it.isFinite() } ?: return null
            return RescueState(action, armed, deadline)
        }
    }
}

/** The net ran because nobody saw the PC in time; [at] is the run's time and the key it is dismissed by. */
data class RescueNotice(val at: String, val outcome: String) {
    companion object {
        fun from(json: JsonElement?): RescueNotice? {
            val at = json["at"].string ?: return null
            val outcome = json["outcome"].string?.takeIf { it == "display-on" || it == "no-driver" } ?: return null
            return RescueNotice(at, outcome)
        }
    }
}

data class RescueAnswer(val armed: RescueState?, val notice: RescueNotice?)

/** `{ armed, notice }`, or a host from before the notice that answers with the record itself (`parseRescueAnswer`). */
fun parseRescueAnswer(json: JsonElement?): RescueAnswer {
    RescueState.from(json)?.let { return RescueAnswer(it, null) }
    return RescueAnswer(RescueState.from(json["armed"]), RescueNotice.from(json["notice"]))
}

/** The one sentence the user hears from the net (`rescueNoticeText`). */
fun rescueNoticeText(notice: RescueNotice): String =
    if (notice.outcome == "display-on") {
        "PPM turned the virtual display on because nobody could see this PC for $RESCUE_MINUTES_SHOWN minutes."
    } else {
        "Nobody could see this PC for $RESCUE_MINUTES_SHOWN minutes, and it has no virtual display to turn on."
    }

/**
 * When a proven picture confirms the net: once per armed record, and again after a real failure no
 * sooner than [CONFIRM_RETRY_MS] (the `attempt` ref of `useHeadlessRescue`).
 */
class RescueConfirmGate {
    private var lastKey: Double? = null
    private var lastAtMs: Long = 0L

    fun shouldConfirm(armed: RescueState?, pictureProven: Boolean, nowMs: Long): Boolean {
        if (!pictureProven || armed == null) return false
        if (lastKey == armed.armedMs && nowMs - lastAtMs < CONFIRM_RETRY_MS) return false
        lastKey = armed.armedMs
        lastAtMs = nowMs
        return true
    }
}

// ── Picture proof ─────────────────────────────────────────────────────

/** Frames have kept arriving this long, with no gap longer than [MAX_GAP_MS] (`use-picture-proof.ts`). */
const val PROOF_MS: Long = 3_000L
const val MAX_GAP_MS: Long = 1_500L
const val SAMPLE_MS: Long = 500L

data class PictureProofState(val runStartMs: Long? = null, val lastFrameMs: Long = 0L, val lastCount: Int = 0)

val NO_PICTURE = PictureProofState()

data class PictureSample(val state: PictureProofState, val proven: Boolean)

/** One sample of the decoder's frame counter → the next state, and whether the picture is proven. */
fun samplePicture(state: PictureProofState, streaming: Boolean, frameCount: Int, nowMs: Long): PictureSample {
    if (!streaming) return PictureSample(NO_PICTURE.copy(lastCount = frameCount), false)
    // A reconnect resets the decoder's counter: start counting again from there.
    val reset = frameCount < state.lastCount
    val gotFrame = frameCount > (if (reset) 0 else state.lastCount)
    if (!gotFrame) {
        val stalled = state.runStartMs != null && nowMs - state.lastFrameMs > MAX_GAP_MS
        val next = if (stalled || reset) NO_PICTURE.copy(lastCount = frameCount) else state
        return PictureSample(next, spansProof(next))
    }
    val continuing = state.runStartMs != null && !reset && nowMs - state.lastFrameMs <= MAX_GAP_MS
    val next = PictureProofState(if (continuing) state.runStartMs else nowMs, nowMs, frameCount)
    return PictureSample(next, spansProof(next))
}

/** Measured between frames actually seen, never by the clock alone. */
private fun spansProof(state: PictureProofState): Boolean =
    state.runStartMs != null && state.lastFrameMs - state.runStartMs >= PROOF_MS

// ── Input blocked ─────────────────────────────────────────────────────

/** The host drops this viewer's input: an administrator app has focus there. [app]: its file name, when known. */
data class InputBlocked(val app: String?)

/** The `blocked` field of an `inputBlocked` message; anything unexpected reads as "not blocked". */
fun parseInputBlocked(json: JsonElement?): InputBlocked? {
    if (json?.obj == null) return null
    if (json["reason"].string != "elevated-window") return null
    return InputBlocked(json["app"].string?.takeIf { it.isNotEmpty() })
}

fun inputBlockedText(app: String?): String =
    "Windows is ignoring input: ${app ?: "the window in front"} runs as administrator. " +
        "Bring another window to the front on the PC."

// ── Settings → Run without a monitor (Windows) ────────────────────────

data class HeadlessHelperJob(val kind: String, val state: String, val message: String?)

/** `GET /api/remote-desktop/headless-helper` (`HeadlessHelperStatus`). */
data class HeadlessHelperStatus(
    val supported: Boolean,
    val usable: Boolean,
    val installed: Boolean,
    val outdated: Boolean,
    /** Too old to run at all; null on hosts from before the field (then `outdated` meant it). */
    val tooOld: Boolean?,
    val otherUser: Boolean,
    val virtualDisplay: Boolean,
    val job: HeadlessHelperJob?,
) {
    val running: Boolean get() = job?.state == "running"

    companion object {
        fun from(json: JsonElement?): HeadlessHelperStatus? {
            if (json?.obj == null) return null
            val job = json["job"]?.takeIf { it.obj != null }?.let { j ->
                HeadlessHelperJob(j["kind"].string ?: "install", j["state"].string ?: "done", j["message"].string)
            }
            return HeadlessHelperStatus(
                supported = json["supported"].bool == true,
                usable = json["usable"].bool == true,
                installed = json["installed"].bool == true,
                outdated = json["outdated"].bool == true,
                tooOld = json["tooOld"].bool,
                otherUser = json["otherUser"].bool == true,
                virtualDisplay = json["virtualDisplay"].bool == true,
                job = job,
            )
        }
    }
}

/** The status line (`describeHelper`). */
fun describeHelper(status: HeadlessHelperStatus): String {
    if (status.job?.state == "running") {
        return if (status.job.kind == "install") {
            "Waiting for the administrator prompt on the PC…"
        } else {
            "Removing — approve the administrator prompt on the PC…"
        }
    }
    if (status.otherUser) return "Installed for another Windows user. Reinstall to use it from this account."
    if (status.tooOld ?: (status.outdated && !status.usable)) {
        return "Installed by an older PPM without the safety net, so PPM will not use it. Reinstall to update it."
    }
    if (status.usable) {
        val update = if (status.outdated) " A newer version is available: Reinstall to update it (optional)." else ""
        return (
            if (status.virtualDisplay) {
                "Set up. From the Remote Desktop checklist PPM can bring your session back and turn on a virtual display."
            } else {
                "Set up. PPM can bring your session back from the Remote Desktop checklist."
            }
            ) + update
    }
    if (status.installed) return "Installed, but its tasks are missing. Reinstall to repair it."
    return "Not set up."
}
