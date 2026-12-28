package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.QueuedMessage
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.long
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Which queued message the composer is rewriting. */
data class QueuedEditLink(val id: String, val since: Long)

/** The block a composer draft carries while it rewrites a queued message (`queued-edit-draft.ts`). */
object QueuedEditDraft {
    const val BLOCKED = "Send or clear what you are typing first"
    private const val START = "<ppm-queued-edit-v1>"
    private const val END = "</ppm-queued-edit-v1>\n"

    fun with(stored: String, link: QueuedEditLink?): String {
        if (link == null) return stored
        val json = buildJsonObject {
            put("id", link.id)
            put("since", link.since)
        }
        return START + json + END + stored
    }

    /** The text to show, and the link; a block that cannot be read drops the link and keeps the text. */
    fun split(stored: String): Pair<String, QueuedEditLink?> {
        val end = stored.indexOf(END)
        if (!stored.startsWith(START) || end < 0) return stored to null
        val json = WireJson.parseOrNull(stored.substring(START.length, end))
        val id = json["id"].string?.takeIf { it.isNotEmpty() }
        val since = json["since"].long
        val link = if (id != null && since != null) QueuedEditLink(id, since) else null
        return stored.substring(end + END.length) to link
    }
}

enum class QueuedEditStatus { EDITING, SENT, RETURNED, PAUSED, READING }

/** One composer's edit of a queued message (`use-queued-edit.ts`). Immutable; the app holds the current one. */
data class QueuedEdit(
    val link: QueuedEditLink? = null,
    /** A start was sent and the queue does not show its outcome yet. */
    val pending: Boolean = false,
    /** The start was refused: the AI already has the original. */
    val refused: Boolean = false,
    val reclaiming: Boolean = false,
    val replied: Boolean = false,
) {
    /** A start the server has said nothing about; an older server never does. */
    val unanswered: Boolean get() = pending && !replied

    /** What the banner says; null while no message is being edited. */
    fun status(queue: List<QueuedMessage>): QueuedEditStatus? {
        val raw = queued(queue) ?: return null
        return when {
            refused -> QueuedEditStatus.READING
            pending && raw.isHeldBack -> QueuedEditStatus.EDITING
            else -> raw
        }
    }

    /** What the server's queue says of the linked message. */
    private fun queued(queue: List<QueuedMessage>): QueuedEditStatus? {
        val id = link?.id ?: return null
        val message = queue.firstOrNull { it.id == id } ?: return QueuedEditStatus.SENT
        return when {
            message.editing -> QueuedEditStatus.EDITING
            message.paused -> QueuedEditStatus.PAUSED
            else -> QueuedEditStatus.RETURNED
        }
    }

    private val QueuedEditStatus.isHeldBack get() = this == QueuedEditStatus.RETURNED || this == QueuedEditStatus.PAUSED

    fun begin(id: String, now: Long): QueuedEdit = QueuedEdit(QueuedEditLink(id, now), pending = true)

    fun editAgain(now: Long): QueuedEdit =
        link?.let { QueuedEdit(it.copy(since = now), pending = true, reclaiming = true) } ?: this

    /** The queue shows what became of the start. */
    fun settled(queue: List<QueuedMessage>): QueuedEdit =
        if (pending && queued(queue)?.isHeldBack != true) copy(pending = false) else this

    /** `queue_edit_started`. A refused Edit again leaves the banner as the queue says. */
    fun answered(id: String, error: String?): QueuedEdit = when {
        link?.id != id -> this
        error == null -> copy(replied = true)
        else -> copy(pending = false, replied = true, refused = !reclaiming)
    }

    /** What is left, and the id to send `queue_edit_cancel` for. */
    fun cancel(queue: List<QueuedMessage>): Pair<QueuedEdit, String?> =
        QueuedEdit() to link?.id?.takeIf { !refused && queued(queue) != QueuedEditStatus.SENT }

    /** What is left, and the id the message being sent replaces. */
    fun send(queue: List<QueuedMessage>): Pair<QueuedEdit, String?> =
        QueuedEdit() to link?.id?.takeIf { !refused && (pending || queued(queue) == QueuedEditStatus.EDITING) }
}
