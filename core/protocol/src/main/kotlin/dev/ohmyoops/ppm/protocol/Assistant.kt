package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * The PPM Assistant as the server describes it (src/shared/assistant-cards.ts,
 * assistant-managers.ts, assistant-project.ts, assistant-ui-protocol.ts): cards, the waiting
 * counts, manager chats, the main session and the screen tools' frames. Read field by field, so a
 * server that adds a field breaks nothing here.
 */

/** The reserved project every Assistant session lives in (`ASSISTANT_PROJECT_NAME`). */
const val ASSISTANT_PROJECT_NAME = "__assistant__"

fun isAssistantProject(name: String?): Boolean = name == ASSISTANT_PROJECT_NAME

/** Kinds that wait on the user while open: the waiting counts are made of these. */
val WAITING_CARD_KINDS = setOf("needs_decision", "urgent", "approval", "question", "rules_change", "budget")
/** A finished or failed piece of work, to read rather than to answer (`REPORT_CARD_KINDS`). */
val REPORT_CARD_KINDS = setOf("done", "failed")
/** What the Waiting screen lists: what waits on the user and what is there to read. */
val SHOWN_WAITING_CARD_KINDS = WAITING_CARD_KINDS + REPORT_CARD_KINDS
val DISMISSABLE_CARD_KINDS = setOf("needs_decision", "urgent", "done", "failed", "budget")
val ANSWERABLE_CARD_KINDS = setOf("approval", "question")
val OK_CARD_KINDS = setOf("needs_decision", "urgent")
val MANAGER_REPLY_CARD_KINDS = setOf("needs_decision", "urgent", "approval", "question", "done", "failed")
val REPORT_KINDS = setOf("needs_decision", "urgent", "done", "failed", "digest")

const val NO_REPLY_TEXT = "[no reply]"

fun isNoReplyText(text: String?): Boolean = text != null && text.trim().lowercase() == NO_REPLY_TEXT

/** Who answered a card, where, and when. */
data class CardAnswer(
    val by: String,
    val channel: String,
    val at: Long,
    val approved: Boolean? = null,
    val note: String? = null,
    val ok: Boolean? = null,
    val choice: CardOption? = null,
    /** A card that takes several: every choice sent ([choice] then holds them joined). */
    val choices: List<CardOption> = emptyList(),
    val delivery: String? = null,
    /** Set when the card's author (a manager chat, or the Assistant) took it back. */
    val withdrawn: CardWithdrawal? = null,
) {
    companion object {
        fun from(json: JsonElement?): CardAnswer? {
            if (json?.obj == null) return null
            return CardAnswer(
                by = json["by"].string ?: "user",
                channel = json["channel"].string ?: "ppm",
                at = json["at"].long ?: 0,
                approved = json["approved"].bool,
                note = json["note"].string,
                ok = json["ok"].bool,
                choice = CardOption.from(json["choice"]),
                choices = json["choices"].array.orEmpty().mapNotNull(CardOption::from),
                delivery = json["delivery"].string,
                withdrawn = CardWithdrawal.from(json["withdrawn"]),
            )
        }
    }
}

/** How a card its author took back was taken back (`CardWithdrawal`). */
data class CardWithdrawal(val sessionId: String, val reason: String, val supersededById: String?, val supersededByTitle: String?) {
    companion object {
        fun from(json: JsonElement?): CardWithdrawal? {
            if (json?.obj == null) return null
            return CardWithdrawal(
                sessionId = json["sessionId"].string.orEmpty(),
                reason = json["reason"].string.orEmpty(),
                supersededById = json["supersededBy"]["id"].string,
                supersededByTitle = json["supersededBy"]["title"].string,
            )
        }
    }
}

data class CardFollowUp(
    val text: String,
    val truncated: Boolean,
    val at: Long,
    val newCards: List<Pair<String, String>>,
    /**
     * The user's reply this answers, cut to a few thousand characters by the server; older servers keep
     * a one-line plain-text preview, the oldest nothing, and a reply of images only has none.
     */
    val reply: String? = null,
    /** The id the reply was sent under: the round the answer belongs to. Absent on older rounds. */
    val id: String? = null,
    /**
     * Null once answered. `waiting`: sent, no answer yet. `stopped`: the manager's turn stopped or failed
     * before it answered. `unanswered`: no answer came back to the card (`CardFollowUpState`).
     */
    val state: String? = null,
    /** When the user sent the reply, on the Assistant's clock; absent on older answers. */
    val repliedAt: Long? = null,
) {
    companion object {
        fun from(json: JsonElement?): CardFollowUp? {
            if (json?.obj == null) return null
            return CardFollowUp(
                text = json["text"].string.orEmpty(),
                truncated = json["truncated"].bool ?: false,
                at = json["at"].long ?: 0,
                newCards = json["newCards"].array.orEmpty().mapNotNull { c ->
                    val id = c["id"].string ?: return@mapNotNull null
                    id to (c["title"].string ?: "")
                },
                reply = json["reply"].string,
                id = json["id"].string,
                state = json["state"].string?.takeIf { it in FOLLOW_UP_STATES },
                repliedAt = json["repliedAt"].long,
            )
        }
    }
}

/** A chat a card can open for the user, as PPM knows it now (`CardOpenChat`). */
data class CardOpenChat(
    val sessionId: String,
    val providerId: String,
    val title: String,
    /** How the card names it: `chat`, the chat the report named, or `task`, the chat working on its task. */
    val via: String,
    /** The task's code when [via] is `task` (`ppm/12`). */
    val taskRef: String? = null,
) {
    /** How the row says which chat it is: "Working on ppm/12" or "About" (`workingChatCaption`). */
    val caption: String get() = if (via == "task" && !taskRef.isNullOrEmpty()) "Working on " + taskRef else "About"

    companion object {
        fun from(json: JsonElement?): CardOpenChat? {
            val sessionId = json["sessionId"].string?.takeIf { it.isNotEmpty() } ?: return null
            return CardOpenChat(
                sessionId = sessionId,
                providerId = json["providerId"].string ?: "claude",
                title = json["title"].string.orEmpty(),
                via = json["via"].string ?: "chat",
                taskRef = json["taskRef"].string,
            )
        }
    }
}

/** The states a round of reply and answer can be in before (or without) its answer (`CARD_FOLLOWUP_STATES`). */
val FOLLOW_UP_STATES = setOf("waiting", "stopped", "unanswered")

data class CardOption(
    val id: String,
    val label: String,
    val description: String? = null,
    /** Picking it cannot be undone: the server asks once before it sends the answer. */
    val irreversible: Boolean = false,
    val effectsText: String? = null,
) {
    companion object {
        fun from(json: JsonElement?): CardOption? {
            val id = json["id"].string ?: return null
            return CardOption(
                id,
                json["label"].string ?: id,
                json["description"].string,
                irreversible = json["irreversible"].bool ?: false,
                effectsText = json["effectsText"].string,
            )
        }
    }
}

data class CardDraft(val to: String, val text: String, val sha256: String)

data class CardImage(val id: String, val designTitle: String, val file: String, val label: String)

data class DecidingFact(val label: String, val value: String)

/** An approval card's part a person must see before Allow means anything. */
data class CardDeciding(
    val kind: String,
    val title: String,
    val facts: List<DecidingFact>,
    val text: String,
    val label: String?,
    val complete: Boolean,
    val incompleteReason: String?,
)

data class CardQuestionOption(val label: String, val description: String?)

data class CardQuestion(
    val id: String,
    val question: String,
    val header: String?,
    val multiSelect: Boolean,
    val allowsFreeText: Boolean,
    val options: List<CardQuestionOption>,
    /** Asks for a secret: typed in the chat, never on a card other screens show. */
    val secret: Boolean = false,
)

data class RulesLine(val add: Boolean, val line: String)

/** The layer of the agent org chart's rules a held change belongs to (`rulesScope`), decided at `/api/org/rules/layer/decision`. */
data class CardRulesScope(val kind: String, val id: String)

/** One field of an agent as it was ([from], null for a new agent) and as it is now. */
data class CardTeamFact(val label: String, val from: String?, val to: String)

/**
 * A rules note about the team rather than the rules (`payload.teamChange`): an agent an AI created
 * or changed without asking. The note opens the agent's chat.
 */
data class CardTeamChange(
    val project: String,
    val agentSessionId: String,
    val agentTitle: String,
    val providerId: String?,
    val facts: List<CardTeamFact>,
) {
    companion object {
        fun from(json: JsonElement?): CardTeamChange? {
            if (json?.obj == null) return null
            val project = json["project"].string ?: return null
            val session = json["agentSessionId"].string ?: return null
            return CardTeamChange(
                project = project,
                agentSessionId = session,
                agentTitle = json["agentTitle"].string.orEmpty(),
                providerId = json["providerId"].string,
                facts = json["facts"].array.orEmpty().mapNotNull { f ->
                    val label = f["label"].string ?: return@mapNotNull null
                    CardTeamFact(label, f["from"].string, f["to"].string.orEmpty())
                },
            )
        }
    }
}

data class DigestProject(val name: String, val answered: Boolean, val items: List<String>, val waitingSummary: String?)

data class CardTaskChange(val ref: String?, val summary: String)

data class CardTask(val taskId: String, val sessionId: String, val ref: String, val title: String?)

/** What "approve this kind next time" would remember, and whether the card suggests it. */
data class CardRememberOffer(val label: String, val suggest: Boolean)

/** A card this one replaces (`supersedes`). */
data class CardRef(val id: String, val title: String)

/** The PPM task a report is about (`aboutTask`). */
data class CardAboutTask(val taskId: String, val ref: String, val title: String?)

/** A waiting card's task closed since (`taskClosed`): `done`, `dropped` or null. */
data class CardTaskClosed(val closedAs: String?, val at: Long)

/** What a card carries beyond its title and body; every field is kind-specific. */
data class CardPayload(
    val draft: CardDraft? = null,
    val options: List<CardOption> = emptyList(),
    /** Several options may be ticked and sent together, [min] to [max] of them. */
    val multiple: Boolean = false,
    val min: Int? = null,
    val max: Int? = null,
    /** Which version of the card this is; every press names it, so an updated card refuses an old press. */
    val rev: Long = 0,
    /** What OK does, and whether it can be undone (a card without options). */
    val does: String? = null,
    val irreversible: Boolean = false,
    val effectsText: String? = null,
    val items: List<String> = emptyList(),
    val date: String? = null,
    val projects: List<DigestProject> = emptyList(),
    val resurfaced: List<Triple<String, String, String>> = emptyList(),
    val images: List<CardImage> = emptyList(),
    /** Report cards: files from the manager's disk (`report_to_assistant { files }`); none from an older server. */
    val files: List<CardFile> = emptyList(),
    val subagent: Boolean = false,
    val urgentCapped: Boolean = false,
    val requestId: String? = null,
    val chatTitle: String? = null,
    /** The provider of that other chat (`payload.chat.providerId`). */
    val chatProvider: String? = null,
    val expiresAt: Long? = null,
    val answerInPpm: String? = null,
    val deciding: CardDeciding? = null,
    val questions: List<CardQuestion> = emptyList(),
    val added: List<String> = emptyList(),
    val removed: List<String> = emptyList(),
    val changes: List<RulesLine> = emptyList(),
    val rulesComplete: Boolean = false,
    val rulesHash: String? = null,
    val rulesReason: String? = null,
    /** A held change of an org rules layer other than a managed project's: the layer its buttons decide. */
    val rulesScope: CardRulesScope? = null,
    /** A rules note that opens the agent org chart's Rules screen for this project (`openRules`). */
    val openRulesProject: String? = null,
    /** A note about the team: the agent an AI created or changed without asking (`teamChange`). */
    val teamChange: CardTeamChange? = null,
    val detected: Boolean = false,
    val tasks: List<CardTask> = emptyList(),
    val taskChanges: List<CardTaskChange> = emptyList(),
    val taskChangesMore: Int = 0,
    /** Waits behind another card of the same chat: nothing to press until it reaches the front. */
    val queued: Boolean = false,
    /** Left unanswered long enough that its chat counts as stopped: since when. */
    val waitingSince: Long? = null,
    /** An overdue card of a turn a schedule started. */
    val scheduledTurn: Boolean = false,
    /** A Design chat's card: the design that opens it. */
    val designSlug: String? = null,
    /** An MCP sign-in card: the server that needs signing in to. */
    val mcpServer: String? = null,
    val remember: CardRememberOffer? = null,
    val supersedes: List<CardRef> = emptyList(),
    val aboutTask: CardAboutTask? = null,
    val taskClosed: CardTaskClosed? = null,
    /** A `lesson` card (ppm/154): the lesson it is about, and its proposal, retire check or day's list. */
    val learnItem: String? = null,
    val learn: LessonCardData? = null,
    val retire: RetireCardData? = null,
    val daily: DailyLessonsData? = null,
    /** The morning digest: lessons waiting in Learning. */
    val learningWaiting: Int = 0,
    /** An Overnight card (ppm/162): its night, and on a report how the night went. */
    val overnight: CardOvernight? = null,
    /** On a report about a task: what the user last said about it, newest first. */
    val userSaid: List<CardUserSaid> = emptyList(),
    /** The reply on an older card that this card answers. */
    val replyTo: CardReplyTo? = null,
    val handedTo: CardHandedTo? = null,
) {
    /** OK is the press that cannot be undone; with options, the choice carries the mark instead. */
    val okIrreversible: Boolean get() = irreversible && options.isEmpty()

    /** What a lone OK does, in the card's own words or from its draft (web `okDoes`); not yet escaped. */
    val okDoes: String? get() = does?.trim()?.ifEmpty { null } ?: draft?.let { "Sends this message to ${it.to}." }

    companion object {
        private fun strings(json: JsonElement?) = json.array.orEmpty().mapNotNull { it.string }

        fun from(json: JsonElement?): CardPayload {
            if (json?.obj == null) return CardPayload()
            val draft = json["draft"]?.takeIf { it.obj != null }?.let {
                CardDraft(it["to"].string.orEmpty(), it["text"].string.orEmpty(), it["sha256"].string.orEmpty())
            }
            val deciding = json["deciding"]?.takeIf { it.obj != null }?.let { d ->
                CardDeciding(
                    kind = d["kind"].string.orEmpty(),
                    title = d["title"].string.orEmpty(),
                    facts = d["facts"].array.orEmpty().map { DecidingFact(it["label"].string.orEmpty(), it["value"].string.orEmpty()) },
                    text = d["text"].string.orEmpty(),
                    label = d["label"].string,
                    complete = d["complete"].bool ?: false,
                    incompleteReason = d["incompleteReason"].string,
                )
            }
            return CardPayload(
                draft = draft,
                options = json["options"].array.orEmpty().mapNotNull(CardOption::from),
                rev = json["rev"].long ?: 0,
                multiple = json["multiple"].bool ?: false,
                min = json["min"].int,
                max = json["max"].int,
                does = json["does"].string,
                irreversible = json["irreversible"].bool ?: false,
                effectsText = json["effectsText"].string,
                items = strings(json["items"]),
                date = json["date"].string,
                projects = json["projects"].array.orEmpty().mapNotNull { p ->
                    val name = p["name"].string ?: return@mapNotNull null
                    val waiting = p["waiting"].array
                    val summary = if (waiting == null) null else {
                        val total = waiting.size + (p["waitingMore"].int ?: 0)
                        val mine = p["waitingMine"].int ?: waiting.count { it["mine"].bool == true }
                        "$total ${if (total == 1) "task" else "tasks"} waiting" + if (mine > 0) ", $mine on you" else ""
                    }
                    DigestProject(name, p["state"].string != "no_answer", strings(p["items"]), summary.takeIf { waiting?.isNotEmpty() == true })
                },
                resurfaced = json["resurfaced"].array.orEmpty().map { Triple(it["project"].string.orEmpty(), it["ref"].string.orEmpty(), it["title"].string.orEmpty()) },
                images = json["images"].array.orEmpty().mapNotNull { i ->
                    val id = i["id"].string ?: return@mapNotNull null
                    CardImage(id, i["designTitle"].string.orEmpty(), i["file"].string.orEmpty(), i["label"].string.orEmpty())
                },
                files = CardFile.listFrom(json["files"]),
                subagent = json["subagent"].bool ?: false,
                urgentCapped = json["urgentCapped"].bool ?: false,
                requestId = json["requestId"].string,
                chatTitle = json["chat"]["title"].string,
                chatProvider = json["chat"]["providerId"].string,
                expiresAt = json["expiresAt"].long,
                answerInPpm = json["answerInPpm"].string,
                deciding = deciding,
                questions = json["questions"].array.orEmpty().mapNotNull { q ->
                    val id = q["id"].string ?: return@mapNotNull null
                    CardQuestion(
                        id = id,
                        question = q["question"].string.orEmpty(),
                        header = q["header"].string,
                        multiSelect = q["multiSelect"].bool ?: false,
                        allowsFreeText = q["allowsFreeText"].bool ?: false,
                        options = q["options"].array.orEmpty().map { CardQuestionOption(it["label"].string.orEmpty(), it["description"].string) },
                        secret = q["secret"].bool ?: false,
                    )
                },
                added = strings(json["added"]),
                removed = strings(json["removed"]),
                changes = json["changes"].array.orEmpty().mapNotNull { c ->
                    val line = c["line"].string ?: return@mapNotNull null
                    RulesLine(c["op"].string == "add", line)
                },
                rulesComplete = json["rulesComplete"].bool ?: false,
                rulesHash = json["rulesHash"].string,
                rulesReason = json["rulesReason"].string,
                rulesScope = json["rulesScope"]["kind"].string?.let { kind -> json["rulesScope"]["id"].string?.let { CardRulesScope(kind, it) } },
                openRulesProject = json["openRules"]["project"].string,
                teamChange = CardTeamChange.from(json["teamChange"]),
                detected = json["detected"].bool ?: false,
                tasks = json["tasks"].array.orEmpty().mapNotNull { t ->
                    val taskId = t["taskId"].string ?: return@mapNotNull null
                    CardTask(taskId, t["sessionId"].string.orEmpty(), t["ref"].string.orEmpty(), t["title"].string)
                },
                taskChanges = json["taskChanges"].array.orEmpty().mapNotNull { c ->
                    val summary = c["summary"].string ?: return@mapNotNull null
                    CardTaskChange(c["ref"].string, summary)
                },
                taskChangesMore = json["taskChangesMore"].int ?: 0,
                queued = json["queued"].bool ?: false,
                waitingSince = json["waitingSince"].long,
                scheduledTurn = json["scheduledTurn"].bool ?: false,
                designSlug = json["design"]["slug"].string?.takeIf { it.isNotEmpty() },
                mcpServer = json["mcpServer"].string,
                remember = json["remember"]["label"].string?.let { CardRememberOffer(it, json["remember"]["suggest"].bool ?: false) },
                supersedes = json["supersedes"].array.orEmpty().mapNotNull { c ->
                    val id = c["id"].string ?: return@mapNotNull null
                    CardRef(id, c["title"].string.orEmpty())
                },
                aboutTask = json["aboutTask"]["taskId"].string?.let { CardAboutTask(it, json["aboutTask"]["ref"].string.orEmpty(), json["aboutTask"]["title"].string) },
                taskClosed = json["taskClosed"].takeIf { it?.obj != null }?.let { CardTaskClosed(it["closedAs"].string, it["at"].long ?: 0) },
                learnItem = json["learnItem"].string,
                learn = LessonCardData.from(json["learn"]),
                retire = RetireCardData.from(json["retire"]),
                daily = DailyLessonsData.from(json["daily"]),
                learningWaiting = json["learning"]["waiting"].int ?: 0,
                overnight = CardOvernight.from(json["overnight"]),
                replyTo = json["replyTo"]["cardId"].string?.let { CardReplyTo(it, json["replyTo"]["replyId"].string.orEmpty(), json["replyTo"]["title"].string) },
                handedTo = json["handedTo"]["state"].string?.let { CardHandedTo(it, json["handedTo"]["reason"].string, json["handedTo"]["project"].string, json["handedTo"]["kind"].string) },
                userSaid = json["userSaid"].array.orEmpty().mapNotNull { CardUserSaid(it["at"].long ?: 0, it["text"].string ?: return@mapNotNull null) },
            )
        }
    }
}

/** `urgency`: today, week, later or now; `importance`: must, should or nice. */
data class CardPriority(val urgency: String, val importance: String)

/** A snoozed card: when it is back, when it was put away, by whom (`user`, `assistant`) and from where. */
data class CardSnooze(val until: Long, val at: Long?, val by: String?, val channel: String?)

/** One thing the user said about a card's task. */
data class CardUserSaid(val at: Long, val text: String)

data class CardReplyTo(val cardId: String, val replyId: String, val title: String?)

/** Where a report went: `handed` to a [kind] ("manager"/"assistant"), or `not_handed` for [reason]. */
data class CardHandedTo(val state: String, val reason: String?, val project: String?, val kind: String?)

/** A reply sent on a card whose result is still tracked; `state`: pending, blocked, result or closed. */
data class CardReplyRequest(
    val id: String,
    val cardId: String,
    val state: String,
    val reply: String,
    val result: String?,
    val outcome: String?,
    val resultCard: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val unread: Boolean = false,
    val managerReminded: Boolean = false,
    val userNotified: Boolean = false,
) {
    companion object {
        fun from(json: JsonElement?): CardReplyRequest? = CardReplyRequest(
            id = json["id"].string ?: return null,
            cardId = json["cardId"].string.orEmpty(),
            state = json["state"].string ?: return null,
            reply = json["reply"].string.orEmpty(),
            result = json["result"].string,
            outcome = json["outcome"].string,
            resultCard = json["resultCard"].string,
            createdAt = json["createdAt"].long ?: 0,
            updatedAt = json["updatedAt"].long ?: 0,
            unread = json["unread"].bool ?: false,
            managerReminded = json["managerReminded"].bool ?: false,
            userNotified = json["userNotified"].bool ?: false,
        )
    }
}

/** A time the server offers to snooze a card to; [afterDeadline] is past the card's own expiry. */
data class CardSnoozeChoice(val id: String, val at: Long, val label: String, val detail: String, val afterDeadline: Boolean)

/** `GET /cards/snooze-choices`: the times in the user's [zone], and when the card expires if it does. */
data class CardSnoozeOffer(val choices: List<CardSnoozeChoice>, val expiresAt: Long?, val zone: String?) {
    companion object {
        fun from(json: JsonElement?) = CardSnoozeOffer(
            json["choices"].array.orEmpty().mapNotNull { c ->
                val id = c["id"].string ?: return@mapNotNull null
                val at = c["at"].long ?: return@mapNotNull null
                CardSnoozeChoice(id, at, c["label"].string.orEmpty(), c["detail"].string.orEmpty(), c["afterDeadline"].bool ?: false)
            },
            json["expiresAt"].long,
            json["zone"].string,
        )
    }
}

/** `GET /cards/open?snoozed=1`: the soonest back first. */
data class SnoozedCards(val cards: List<AssistantCard>, val zone: String?) {
    companion object {
        fun from(json: JsonElement?) = SnoozedCards(AssistantCard.list(json["cards"]), json["zone"].string)
    }
}

/** One of the PPM Assistant's cards (`AssistantCard`). */
data class AssistantCard(
    val id: String,
    val kind: String,
    val projectName: String?,
    val projectKey: String?,
    /** The manager chat the card came from, when it came from one. */
    val sessionId: String?,
    val title: String,
    val body: String,
    val payload: CardPayload,
    val status: String,
    val answer: CardAnswer?,
    val followUp: CardFollowUp?,
    val provenance: String?,
    val okOffered: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    /** Whether it went to Telegram: `sent`, `held`, `skipped`, `pending`; null from an older server. */
    val outbound: String? = null,
    /** Every round of reply and answer, in the order the replies were sent; empty from an older server. */
    val followUps: List<CardFollowUp> = emptyList(),
    /** The chat doing the work a report is about, which the card offers to open; null when it names none. */
    val openChat: CardOpenChat? = null,
    /** How much the card's task presses, on an open card about a task. */
    val priority: CardPriority? = null,
    /** How many cards of the same matter the server holds until this one is answered. */
    val heldBehind: Int = 0,
    /** When it last came back from a snooze. */
    val resurfacedAt: Long? = null,
    /** Set while the card is out of Waiting on you. */
    val snooze: CardSnooze? = null,
    /** Replies to this card that wait for the manager's result. */
    val replyRequests: List<CardReplyRequest> = emptyList(),
) {
    /** The rounds the card shows: [followUps], or the one [followUp] an older server keeps (`followUpRounds`). */
    val followUpRounds: List<CardFollowUp> get() = followUps.ifEmpty { listOfNotNull(followUp) }

    /** The withdrawal on a card its author took back; null for any other (`cardWithdrawal`). */
    val withdrawal: CardWithdrawal? get() = if (status == "dismissed") answer?.withdrawn else null

    val isOpen: Boolean get() = status == "open"

    /** Open and of a kind that waits on the user (`isWaitingCard`). */
    val isWaiting: Boolean get() = isOpen && kind in WAITING_CARD_KINDS

    companion object {
        fun from(json: JsonElement?): AssistantCard? {
            val id = json["id"].string ?: return null
            val kind = json["kind"].string ?: return null
            return AssistantCard(
                id = id,
                kind = kind,
                projectName = json["projectName"].string,
                projectKey = json["projectKey"].string,
                sessionId = json["sessionId"].string,
                title = json["title"].string.orEmpty(),
                body = json["body"].string.orEmpty(),
                payload = CardPayload.from(json["payload"]),
                status = json["status"].string ?: "open",
                answer = CardAnswer.from(json["answer"]),
                followUp = CardFollowUp.from(json["followUp"]),
                provenance = json["provenance"].string,
                okOffered = json["okOffered"].bool ?: false,
                createdAt = json["createdAt"].long ?: 0,
                updatedAt = json["updatedAt"].long ?: 0,
                outbound = json["outbound"].string,
                followUps = json["followUps"].array.orEmpty().mapNotNull { CardFollowUp.from(it) },
                openChat = CardOpenChat.from(json["openChat"]),
                priority = json["priority"]["urgency"].string?.let { CardPriority(it, json["priority"]["importance"].string.orEmpty()) },
                heldBehind = json["heldBehind"].int ?: 0,
                resurfacedAt = json["resurfacedAt"].long,
                snooze = json["snoozedUntil"].long?.let { CardSnooze(it, json["snoozedAt"].long, json["snoozeBy"].string, json["snoozeChannel"].string) },
                replyRequests = json["replyRequests"].array.orEmpty().mapNotNull(CardReplyRequest::from),
            )
        }

        fun list(json: JsonElement?): List<AssistantCard> = json.array.orEmpty().mapNotNull(::from)
    }
}

/** `GET /cards`: a page, newest first, and where the next older one starts. */
data class AssistantCardsPage(val cards: List<AssistantCard>, val nextBefore: Long?) {
    companion object {
        fun from(json: JsonElement?) = AssistantCardsPage(AssistantCard.list(json["cards"]), json["nextBefore"].long)
    }
}

/** Cards waiting on the user, in all and per project (`GET /waiting`, `assistant:waiting_changed`). */
data class AssistantWaiting(
    val total: Int,
    val byProject: Map<String, Int>,
    /** How [total] splits; a server that does not count reports leaves everything a decision. */
    val decisions: Int = total,
    val reports: Int = 0,
    val replies: Int = 0,
) {
    companion object {
        val NONE = AssistantWaiting(0, emptyMap())

        fun from(json: JsonElement?): AssistantWaiting {
            val by = json["byProject"].obj.orEmpty().mapNotNull { (k, v) -> v.int?.let { k to it } }.toMap()
            val total = json["total"].int ?: by.values.sum()
            return AssistantWaiting(total, by, json["decisions"].int ?: total, json["reports"].int ?: 0, json["replies"].int ?: 0)
        }
    }
}

/** What every surface listing a project's manager shows (`ManagerChatSummary`). */
data class ManagerChatSummary(
    val projectName: String,
    val projectPath: String,
    val sessionId: String,
    val providerId: String,
    val title: String?,
    val phase: String,
    val permissionMode: String,
    val waiting: Int,
    val rulesPending: Boolean,
    /** Whether the morning digest asks this manager; on unless switched off. */
    val digest: Boolean = true,
    /** What Telegram shows of this project's cards: `full` or `title`. */
    val telegramDetail: String = "full",
    /** The chat's stream started before it became the manager: its tools arrive at its next start. */
    val toolsPending: Boolean = false,
    /** The user allowed the manager to manage the project's specs; null from a server older than that. */
    val approves: Boolean? = null,
) {
    companion object {
        fun from(json: JsonElement?): ManagerChatSummary? {
            val project = json["projectName"].string ?: return null
            val session = json["sessionId"].string ?: return null
            return ManagerChatSummary(
                projectName = project,
                projectPath = json["projectPath"].string.orEmpty(),
                sessionId = session,
                providerId = json["providerId"].string ?: "claude",
                title = json["title"].string,
                phase = json["phase"].string ?: "idle",
                permissionMode = json["permissionMode"].string ?: "default",
                waiting = json["waiting"].int ?: 0,
                rulesPending = json["rulesPending"].bool ?: false,
                digest = json["digest"].bool ?: true,
                telegramDetail = json["telegramDetail"].string?.takeIf { it == "full" || it == "title" } ?: "full",
                toolsPending = json["toolsPending"].bool ?: false,
                approves = json["approves"].bool,
            )
        }

        fun list(json: JsonElement?): List<ManagerChatSummary> = json.array.orEmpty().mapNotNull(::from)
    }
}

/** `GET /managers/:project/check`: what the assign dialog states before it opens. */
data class ManagerAssignCheck(val permissionMode: String, val replacesSessionId: String?, val replacesTitle: String?, val already: Boolean) {
    companion object {
        fun from(json: JsonElement?) = ManagerAssignCheck(
            permissionMode = json["permissionMode"].string ?: "default",
            replacesSessionId = json["replaces"]["sessionId"].string,
            replacesTitle = json["replaces"]["title"].string,
            already = json["already"].bool ?: false,
        )
    }
}

/** The main Assistant session (`parseMainSession`); null for none. */
data class MainSessionRef(val sessionId: String, val providerId: String) {
    companion object {
        fun from(json: JsonElement?): MainSessionRef? {
            val id = json["sessionId"].string?.takeIf { it.isNotEmpty() } ?: return null
            return MainSessionRef(id, json["providerId"].string?.takeIf { it.isNotEmpty() } ?: "claude")
        }
    }
}

/** `GET /api/assistant/telegram`: what the head's bell and label need. */
data class AssistantTelegram(
    val enabled: Boolean,
    val running: Boolean,
    val quietWhileInPpm: Boolean,
    /** The Assistant sessions a connected Telegram chat talks to. */
    val chatSessionIds: List<String> = emptyList(),
    /** Every connected chat and the session it talks to (`parseAssistantTelegramState`). */
    val chats: List<AssistantTelegramChat> = emptyList(),
) {
    /** Chats that may be pointed at a session: only while the bridge is switched on. */
    val bindableChats: List<AssistantTelegramChat> get() = if (enabled) chats else emptyList()

    fun chatsOn(sessionId: String): List<AssistantTelegramChat> = chats.filter { it.sessionId == sessionId }

    companion object {
        fun from(json: JsonElement?) = AssistantTelegram(
            enabled = json["enabled"].bool ?: false,
            running = json["running"].bool ?: false,
            quietWhileInPpm = json["quietWhileInPpm"].bool ?: false,
            chatSessionIds = json["chats"].array.orEmpty().mapNotNull { it["sessionId"].string },
            chats = json["chats"].array.orEmpty().mapNotNull(AssistantTelegramChat::from),
        )
    }
}

/** One connected Telegram chat; [sessionId] is null until its first message makes one. */
data class AssistantTelegramChat(val chatId: String, val name: String, val sessionId: String?, val sessionTitle: String?) {
    companion object {
        fun from(json: JsonElement?): AssistantTelegramChat? {
            val id = json["chatId"].string?.takeIf { it.isNotEmpty() } ?: return null
            return AssistantTelegramChat(
                chatId = id,
                name = json["name"].string?.takeIf { it.isNotEmpty() } ?: id,
                sessionId = json["sessionId"].string?.takeIf { it.isNotEmpty() },
                sessionTitle = json["sessionTitle"].string,
            )
        }
    }
}

/** The screen tools' operations (`ASSISTANT_UI_OPS`). */
val ASSISTANT_UI_OPS = listOf(
    "get_state", "open_tab", "focus_tab", "close_tab", "move_tab", "switch_project",
    "reveal_path", "describe_tab", "list_commands", "run_command",
)

/** `assistant_ui`: a screen tool asking the device that sent the Assistant's last message. */
data class AssistantUiRequest(val requestId: String, val op: String, val args: JsonObject) {
    companion object {
        fun from(json: JsonElement): AssistantUiRequest? {
            val id = json["requestId"].string ?: return null
            return AssistantUiRequest(id, json["op"].string.orEmpty(), (json["args"] as? JsonObject) ?: JsonObject(emptyMap()))
        }
    }
}

/** `assistant_ui_result`: [data] when it went, [error] when it did not. */
data class AssistantUiResult(val requestId: String, val data: JsonElement?, val error: String?) : ChatClientMessage {
    override val json: JsonObject
        get() = buildJsonObject {
            put("type", "assistant_ui_result")
            put("requestId", requestId)
            if (error == null) {
                put("ok", true)
                put("data", data ?: JsonNull)
            } else {
                put("ok", false)
                put("error", error.take(MAX_ASSISTANT_UI_ERROR_CHARS))
            }
        }

    companion object {
        const val MAX_ASSISTANT_UI_ERROR_CHARS = 500
    }
}
