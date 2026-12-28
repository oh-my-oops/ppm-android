package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.ASSISTANT_PROJECT_NAME
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.AssistantCardsPage
import dev.ohmyoops.ppm.protocol.AssistantTelegram
import dev.ohmyoops.ppm.protocol.AssistantWaiting
import dev.ohmyoops.ppm.protocol.CardSnoozeOffer
import dev.ohmyoops.ppm.protocol.CardVoiceRoute
import dev.ohmyoops.ppm.protocol.InlineImage
import dev.ohmyoops.ppm.protocol.MainSessionRef
import dev.ohmyoops.ppm.protocol.ManagerAssignCheck
import dev.ohmyoops.ppm.protocol.ManagerChatSummary
import dev.ohmyoops.ppm.protocol.ProviderInfo
import dev.ohmyoops.ppm.protocol.SnoozedCards
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.int
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/*
 * The PPM Assistant over HTTP (`assistant-cards-api.ts`, `use-manager-chats.ts`,
 * `use-assistant-main-session.ts`, `assistant-settings-client.ts`). A card answered elsewhere
 * comes back as a refusal whose `data` may carry the card as it is now and a question to ask.
 */

private const val ASSISTANT = "/api/assistant"

private fun cardPath(id: String) = "$ASSISTANT/cards/${ApiClient.escape(id)}"

/** A page of cards, newest first; [before] reads the next older page. */
suspend fun ApiClient.assistantCards(before: Long? = null, limit: Int = 30, project: String? = null): AssistantCardsPage =
    AssistantCardsPage.from(
        call(
            "GET",
            "$ASSISTANT/cards",
            listOfNotNull(
                before?.let { "before" to it.toString() },
                "limit" to limit.toString(),
                project?.takeIf { it.isNotEmpty() }?.let { "project" to it },
            ),
        ),
    )

/** Every card still waiting on the user, oldest first. */
suspend fun ApiClient.assistantOpenCards(): List<AssistantCard> = AssistantCard.list(call("GET", "$ASSISTANT/cards/open")["cards"])

suspend fun ApiClient.assistantWaiting(): AssistantWaiting = AssistantWaiting.from(call("GET", "$ASSISTANT/waiting"))

/** What an OK, a choice or a reply answers with: the card now, and where the words went. */
data class CardPress(val card: AssistantCard?, val to: String?, val projectName: String?) {
    companion object {
        fun from(json: JsonElement) = CardPress(AssistantCard.from(json["card"]), json["to"].string, json["projectName"].string)
    }
}

/** Allow or deny on an approval card; [remember] also approves this kind by itself next time, in this project. */
suspend fun ApiClient.answerAssistantCard(id: String, allow: Boolean, remember: Boolean = false): AssistantCard? =
    AssistantCard.from(
        call(
            "POST",
            "${cardPath(id)}/answer",
            body = buildJsonObject {
                put("decision", if (allow) "allow" else "deny")
                if (remember) put("remember", true)
                put(ChatClientId.PARAM, ChatClientId.value)
            },
        )["card"],
    )

/** Brings back a card its author withdrew: it waits on the user again. */
suspend fun ApiClient.restoreAssistantCard(id: String): AssistantCard? = AssistantCard.from(call("POST", "${cardPath(id)}/restore")["card"])

/** A question card's answers, by question id. */
suspend fun ApiClient.answerAssistantQuestions(id: String, answersById: Map<String, List<String>>): AssistantCard? =
    AssistantCard.from(
        call(
            "POST",
            "${cardPath(id)}/answer",
            body = buildJsonObject {
                put("answersById", JsonObject(answersById.mapValues { (_, v) -> JsonArray(v.map(::JsonPrimitive)) }))
                put(ChatClientId.PARAM, ChatClientId.value)
            },
        )["card"],
    )

suspend fun ApiClient.assistantCard(id: String): AssistantCard? = AssistantCard.from(call("GET", cardPath(id))["card"])

/** Answered cards whose replies still wait for the manager's result. */
suspend fun ApiClient.assistantAwaitingCards(): List<AssistantCard> =
    AssistantCard.list(call("GET", "$ASSISTANT/cards/open", listOf("awaiting" to "1"))["cards"])

suspend fun ApiClient.assistantSnoozedCards(): SnoozedCards =
    SnoozedCards.from(call("GET", "$ASSISTANT/cards/open", listOf("snoozed" to "1")))

suspend fun ApiClient.assistantSnoozeChoices(id: String): CardSnoozeOffer =
    CardSnoozeOffer.from(call("GET", "$ASSISTANT/cards/snooze-choices", listOf("card" to id)))

/**
 * Puts a card away until one of the offered times ([choice]) or a time picked by hand ([until]); it
 * answers nothing. [confirmPastDeadline] only answers the server's question about a card that expires.
 */
suspend fun ApiClient.snoozeAssistantCard(
    id: String,
    choice: String? = null,
    until: Long? = null,
    rev: Long? = null,
    confirmPastDeadline: Boolean = false,
): AssistantCard? = AssistantCard.from(
    call(
        "POST",
        "${cardPath(id)}/snooze",
        body = buildJsonObject {
            if (choice != null) put("choice", choice)
            if (until != null) put("until", until)
            if (rev != null) put("rev", rev)
            if (confirmPastDeadline) put("confirmPastDeadline", true)
        },
    )["card"],
)

suspend fun ApiClient.unsnoozeAssistantCard(id: String): AssistantCard? =
    AssistantCard.from(call("POST", "${cardPath(id)}/unsnooze")["card"])

/** One dismissed batch: how many, how many of the matching reports are [left], and the id that restores it. */
data class DismissedReports(val count: Int, val left: Int, val batch: String?)

/** Dismisses the open reports of [project], or of every project; the server caps a call at one batch. */
suspend fun ApiClient.dismissAssistantReports(project: String?): DismissedReports {
    val data = call(
        "POST",
        "$ASSISTANT/cards/dismiss-reports",
        body = buildJsonObject {
            put("olderThan", 0)
            if (project != null) put("project", project)
        },
    )
    return DismissedReports(data["count"].int ?: 0, data["left"].int ?: 0, data["batch"].string)
}

suspend fun ApiClient.restoreAssistantReports(batch: String) {
    call("POST", "$ASSISTANT/cards/restore-reports", body = buildJsonObject { put("batch", batch) })
}

/** What can be done with a tracked reply; none of them answers or restores the card. */
enum class ReplyRequestAction(val path: String) { CLOSE("close"), RETRY("retry"), READ("read") }

suspend fun ApiClient.assistantReplyRequest(cardId: String, replyId: String, action: ReplyRequestAction): AssistantCard? =
    AssistantCard.from(call("POST", "${cardPath(cardId)}/replies/${ApiClient.escape(replyId)}/${action.path}")["card"])

suspend fun ApiClient.dismissAssistantCard(id: String, rev: Long = 0): AssistantCard? =
    AssistantCard.from(call("POST", "${cardPath(id)}/dismiss", body = buildJsonObject { put("rev", rev) })["card"])

/**
 * OK on a needs-decision card, for the exact draft it showed (its hash), or none. [rev] is the version
 * of the card on screen; [confirmed] only answers the server's question about what cannot be undone.
 */
suspend fun ApiClient.okAssistantCard(id: String, draftSha256: String?, rev: Long = 0, confirmed: Boolean = false): CardPress = CardPress.from(
    call(
        "POST",
        "${cardPath(id)}/ok",
        body = buildJsonObject {
            put("draftSha256", draftSha256?.let(::JsonPrimitive) ?: JsonNull)
            put("rev", rev)
            if (confirmed) put("confirmed", true)
            put("deviceId", ChatClientId.value)
            // The app's id: a manager's `open_for_user` opens on the device its card was answered from.
            put(ChatClientId.PARAM, ChatClientId.value)
        },
    ),
)

/** A press on one of a card's choices, named by its id; [rev] and [confirmed] as for OK. */
suspend fun ApiClient.chooseAssistantCardOption(id: String, optionId: String, rev: Long = 0, confirmed: Boolean = false): CardPress = CardPress.from(
    call(
        "POST",
        "${cardPath(id)}/choose",
        body = buildJsonObject {
            put("optionId", optionId)
            put("rev", rev)
            if (confirmed) put("confirmed", true)
            put("deviceId", ChatClientId.value)
            // The app's id: a manager's `open_for_user` opens on the device its card was answered from.
            put(ChatClientId.PARAM, ChatClientId.value)
        },
    ),
)

suspend fun ApiClient.chooseAssistantCardOptions(id: String, optionIds: List<String>, rev: Long, confirmed: Boolean = false): CardPress =
    CardPress.from(
        call(
            "POST",
            "${cardPath(id)}/choose",
            body = buildJsonObject {
                putJsonArray("optionIds") { optionIds.forEach { add(it) } }
                put("rev", rev)
                if (confirmed) put("confirmed", true)
                put("deviceId", ChatClientId.value)
                put(ChatClientId.PARAM, ChatClientId.value)
            },
        ),
    )

/**
 * The user's own words to a card; [force] after the user confirmed a stale card, [confirmAge] to
 * confirm only its age. Pictures go as their bytes. A spoken reply names its recording with the
 * upload route's receipt ([voice]); [text] is then the transcript.
 */
suspend fun ApiClient.replyToAssistantCard(
    id: String,
    text: String,
    force: Boolean = false,
    images: List<InlineImage> = emptyList(),
    confirmAge: Boolean = false,
    voice: CardVoiceRoute? = null,
): CardPress = CardPress.from(
    call(
        "POST",
        "${cardPath(id)}/reply",
        body = buildJsonObject {
            put("text", text)
            if (force) put("force", true)
            if (confirmAge) put("confirmAge", true)
            put("deviceId", ChatClientId.value)
            // The app's id: a manager's `open_for_user` opens on the device its card was answered from.
            put(ChatClientId.PARAM, ChatClientId.value)
            if (images.isNotEmpty()) {
                put(
                    "images",
                    JsonArray(
                        images.map {
                            buildJsonObject {
                                put("data", it.data)
                                put("mediaType", it.mediaType)
                            }
                        },
                    ),
                )
            }
            if (voice != null) {
                put(
                    "voice",
                    buildJsonObject {
                        put("path", voice.path)
                        put("durationSec", voice.durationSec)
                        put("receipt", voice.receipt)
                    },
                )
            }
        },
    ),
)

/** A held rules change: approve or revert it, named by its hash. */
suspend fun ApiClient.decideRulesChange(project: String, approve: Boolean, hash: String, file: String = "rules") {
    call(
        "POST",
        // [file]: which of the manager's files holds the change: `rules`, `glossary` or `child-rules`.
        "$ASSISTANT/managers/${ApiClient.escape(project)}/$file/decision",
        body = buildJsonObject {
            put("action", if (approve) "approve" else "revert")
            put("hash", hash)
        },
    )
}

/** The main Assistant session, or null for none. */
suspend fun ApiClient.assistantMainSession(): MainSessionRef? = MainSessionRef.from(call("GET", "$ASSISTANT/main-session")["main"])

suspend fun ApiClient.setAssistantMainSession(sessionId: String) {
    call("PUT", "$ASSISTANT/main-session", body = buildJsonObject { put("sessionId", sessionId) })
}

suspend fun ApiClient.managerChats(): List<ManagerChatSummary> = ManagerChatSummary.list(call("GET", "$ASSISTANT/managers")["managers"])

suspend fun ApiClient.checkManagerChat(project: String, sessionId: String): ManagerAssignCheck = ManagerAssignCheck.from(
    call("GET", "$ASSISTANT/managers/${ApiClient.escape(project)}/check", listOf("sessionId" to sessionId)),
)

suspend fun ApiClient.setManagerChat(project: String, sessionId: String) {
    call("PUT", "$ASSISTANT/managers/${ApiClient.escape(project)}", body = buildJsonObject { put("sessionId", sessionId) })
}

suspend fun ApiClient.unsetManagerChat(project: String) {
    call("DELETE", "$ASSISTANT/managers/${ApiClient.escape(project)}")
}

suspend fun ApiClient.assistantTelegram(): AssistantTelegram = AssistantTelegram.from(call("GET", "$ASSISTANT/telegram"))

/** "Quiet while I'm at PPM" (`clawbot.quiet_while_in_ppm`). */
suspend fun ApiClient.setTelegramQuiet(on: Boolean) {
    call("PUT", "/api/settings/clawbot", body = buildJsonObject { put("quiet_while_in_ppm", on) })
}

/** The Assistant's settings the window needs: the persona's name and the default provider. */
data class AssistantBasics(val name: String?, val defaultProvider: String?)

suspend fun ApiClient.assistantBasics(): AssistantBasics {
    val settings = call("GET", "$ASSISTANT/settings")["settings"]
    return AssistantBasics(settings["persona"]["name"].string?.takeIf { it.isNotBlank() }, settings["default_provider"].string)
}

/**
 * The configured providers that can run the Assistant (`useAssistantProviders`): Claude or Codex,
 * and only when the server says it will enforce the Assistant's policy on them.
 */
suspend fun ApiClient.assistantProviders(): List<ProviderInfo> =
    call("GET", "${chatPath(ASSISTANT_PROJECT_NAME)}/providers").array.orEmpty()
        .filter { it["supportsAssistantSessions"].bool == true && it["id"].string in listOf("claude", "codex") }
        .mapNotNull(ProviderInfo::from)

/** What a refused OK, choice or reply said back (`cardRefusal`). */
data class CardRefusal(val error: String, val question: String?, val card: AssistantCard?) {
    companion object {
        fun of(error: Throwable): CardRefusal {
            val data = (error as? PpmError.Server)?.data
            return CardRefusal(error.message ?: error.toString(), data["question"].string, AssistantCard.from(data["card"]))
        }
    }
}

/** A design screenshot a manager put on a card (`/api/design-shots/<id>.png`, behind the login). */
suspend fun ApiClient.designShot(id: String): ByteArray =
    bytes(request("GET", "/api/design-shots/" + ApiClient.escape(id) + ".png"))
