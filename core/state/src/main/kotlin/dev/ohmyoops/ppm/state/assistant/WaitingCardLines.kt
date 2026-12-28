package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.CardHandedTo
import dev.ohmyoops.ppm.protocol.CardUserSaid

private val SPACES = Regex("\\s+")

private fun flat(text: String, max: Int): String {
    val line = text.replace(SPACES, " ").trim()
    return if (line.length <= max) line else line.take(max - 1) + "\u2026"
}

/** The chip for where a report went; null when the card says nothing about it. */
fun handedToLabel(to: CardHandedTo?, assistantName: String): String? {
    if (to == null) return null
    if (to.state == "not_handed") return to.reason?.takeIf { it.isNotEmpty() }?.let { "Not handed: ${flat(it, 80)}" } ?: "Not handed"
    if (to.state != "handed") return null
    val project = to.project?.takeIf { it.isNotEmpty() }?.let { flat(it, 40) }
    return when (to.kind) {
        "manager" -> if (project != null) "Handed to $project's manager" else "Handed to a manager"
        "assistant" -> if (project != null) "Handed to $assistantName for $project" else "Handed to $assistantName"
        else -> null
    }
}

fun heldBehindLine(card: AssistantCard): String? {
    val held = card.heldBehind
    if (card.status != "open" || held < 1) return null
    return if (held == 1) "1 more card about this matter waits behind this one." else "$held more cards about this matter wait behind this one."
}

/** `said` is newest first. */
fun userSaidSummary(said: List<CardUserSaid>): String? {
    val newest = said.firstOrNull() ?: return null
    val more = if (said.size > 1) " +${said.size - 1}" else ""
    return "You said before: \u201C${flat(newest.text, 90)}\u201D$more"
}

/** The older card "Previous card" opens; [replyId] is null for a card that was replaced rather than replied to. */
data class PreviousLink(val cardId: String, val title: String?, val replyId: String?)

fun previousLink(card: AssistantCard): PreviousLink? {
    card.payload.replyTo?.let { return PreviousLink(it.cardId, it.title, it.replyId.ifEmpty { null }) }
    return card.payload.supersedes.firstOrNull()?.let { PreviousLink(it.id, it.title, null) }
}

data class TypedReply(val id: String, val text: String, val at: Long)

/** What the user typed on [card]: the reply the link names, or every reply when it names none. */
fun typedOnCard(card: AssistantCard, replyId: String?): List<TypedReply> = card.replyRequests
    .filter { (replyId == null || it.id == replyId) && !it.reply.isNullOrBlank() }
    .map { TypedReply(it.id, it.reply.orEmpty().trim(), it.createdAt) }
