package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/*
 * Chat permission modes and Smart approvals as a client sees them (`src/shared/chat-permission-mode.ts`,
 * `project-approval-settings.ts`, `hard-limit-category.ts`, `remembered-approvals.ts`): the modes and
 * their names, what a project's settings say about its chats, why a card asks in every mode, and
 * the calls Smart's judge let run. Read field by field, so a server without them breaks nothing.
 */

/** The four modes, least permissive first (`CHAT_PERMISSION_MODES`). */
val CHAT_PERMISSION_MODES: List<String> = listOf("plan", "default", "acceptEdits", "bypassPermissions")

/** How each mode is named on screen (`CHAT_MODE_LABELS`). */
val CHAT_MODE_LABELS: Map<String, String> = mapOf(
    "plan" to "Plan mode",
    "default" to "Ask before edits",
    "acceptEdits" to "Smart",
    "bypassPermissions" to "Bypass permissions",
)

/** The project settings key holding the mode its new chats start in. */
const val PROJECT_DEFAULT_MODE_KEY = "defaultPermissionMode"

/** The project settings key recording that the user allowed Bypass for its chats once, on a mode card. */
const val PROJECT_BYPASS_APPROVAL_KEY = "bypassApproval"

const val PROJECT_STRICTNESS_KEY = "approvalStrictness"
const val PROJECT_PROD_KEYWORDS_KEY = "productionKeywords"
const val PROJECT_PROD_HOSTS_KEY = "productionHosts"

/** Most production keywords or hosts a project lists, and the longest one (`MAX_PRODUCTION_MARKERS`). */
const val MAX_PRODUCTION_MARKERS = 30
const val MAX_PRODUCTION_MARKER_LENGTH = 100

/** How strict Smart's judge is in a project (`APPROVAL_STRICTNESS_LEVELS`), with its label and description. */
enum class ApprovalStrictness(val wire: String, val label: String, val description: String) {
    STRICT("strict", "Strict", "The judge lets through only what is clearly routine; anything unsure asks you."),
    BALANCED("balanced", "Balanced", "Routine work runs; anything that could surprise you asks."),
    RELAXED("relaxed", "Relaxed", "Most work runs; the judge asks only when a call looks risky."),
    ;

    companion object {
        val DEFAULT = BALANCED

        fun of(value: String?): ApprovalStrictness? = entries.firstOrNull { it.wire == value }
    }
}

/** `isChatPermissionMode`. */
fun isChatPermissionMode(value: String?): Boolean = value != null && value in CHAT_PERMISSION_MODES

/** `cleanMarkers`: strings only, trimmed, no empties, no repeats (any case), capped. */
fun cleanProductionMarkers(raw: List<String?>): List<String> {
    val out = mutableListOf<String>()
    for (v in raw) {
        val t = v?.trim()?.take(MAX_PRODUCTION_MARKER_LENGTH) ?: continue
        if (t.isNotEmpty() && out.none { it.equals(t, ignoreCase = true) }) out += t
        if (out.size >= MAX_PRODUCTION_MARKERS) break
    }
    return out
}

/** "prod, live , ,staging" → ["prod", "live", "staging"] (`splitMarkers`). */
fun splitProductionMarkers(text: String): List<String> = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }

/**
 * What a project's settings say about its chats' permissions (Project menu → Permissions): the mode
 * its new chats start in (null: the provider's default), when the user allowed Bypass for it on a
 * mode card (null: never, or revoked), and Smart's strictness and production words and hosts there.
 */
data class ProjectPermissions(
    val defaultMode: String?,
    val bypassApprovedAt: String?,
    val strictness: ApprovalStrictness = ApprovalStrictness.DEFAULT,
    val productionKeywords: List<String> = emptyList(),
    val productionHosts: List<String> = emptyList(),
) {
    companion object {
        /** `projectDefaultModeOf`, `projectBypassApprovalOf` and `projectApprovalSettingsOf` of a settings JSON. */
        fun from(settings: JsonElement?): ProjectPermissions = ProjectPermissions(
            defaultMode = settings[PROJECT_DEFAULT_MODE_KEY].string?.takeIf(::isChatPermissionMode),
            bypassApprovedAt = settings[PROJECT_BYPASS_APPROVAL_KEY]["at"].string?.takeIf { it.isNotEmpty() },
            strictness = ApprovalStrictness.of(settings[PROJECT_STRICTNESS_KEY].string) ?: ApprovalStrictness.DEFAULT,
            productionKeywords = cleanProductionMarkers(settings[PROJECT_PROD_KEYWORDS_KEY].array.orEmpty().map { it.string }),
            productionHosts = cleanProductionMarkers(settings[PROJECT_PROD_HOSTS_KEY].array.orEmpty().map { it.string }),
        )
    }
}

/** The kinds of call that always ask (`HardLimitCategory`), with the names a card gives them (`HARD_LIMIT_LABELS`). */
val HARD_LIMIT_LABELS: Map<String, String> = mapOf(
    "message" to "Message to other people",
    "production" to "Production",
    "destructive" to "Deletes data that is hard to get back",
    "money" to "Spends money",
    "secrets" to "Reads secrets",
    "permissions" to "Changes what an AI may do",
)

/** A hard limit a call hits (`HardLimitHit`): its category and a short English reason. */
data class HardLimitHit(val category: String, val reason: String) {
    val label: String get() = HARD_LIMIT_LABELS[category] ?: category

    companion object {
        /** `hardLimitsFromWire`: only known categories with a reason. */
        fun list(json: JsonElement?): List<HardLimitHit> = json.array.orEmpty().mapNotNull { hit ->
            val category = hit["category"].string?.takeIf { it in HARD_LIMIT_LABELS } ?: return@mapNotNull null
            val reason = hit["reason"].string ?: return@mapNotNull null
            HardLimitHit(category, reason)
        }
    }
}

/**
 * A call Smart's judge let run (`AiApprovedMark`): the tool call it is pinned to, and the judge's
 * reason, which the "AI-approved" mark under that call's card shows when opened.
 */
data class AiApprovedMark(val toolUseId: String, val tool: String, val reason: String, val requestId: String) {
    companion object {
        /** `marksFromGreeting`: a greeting's `aiApproved`, keyed by tool call; none for anything but a list. */
        fun list(json: JsonElement?): List<AiApprovedMark> = json.array.orEmpty().mapNotNull { m ->
            val toolUseId = m["toolUseId"].string?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val tool = m["tool"].string ?: return@mapNotNull null
            AiApprovedMark(toolUseId, tool, m["reason"].string.orEmpty(), m["requestId"].string ?: toolUseId)
        }
    }
}
