package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/**
 * A Claude account as `GET /api/accounts` lists it (`AccountInfo` of api-settings.ts), narrowed
 * to what an account card reads. [expiresAt] and [grantExpiresAt] are Unix seconds.
 */
data class AccountInfo(
    val id: String,
    val label: String?,
    val email: String?,
    /** `active`, `cooldown` or `disabled`. */
    val status: String,
    val expiresAt: Long?,
    val hasRefreshToken: Boolean,
    /** The OAuth server rejected this account's refresh token; only signing in again fixes it. */
    val reauthRequired: Boolean,
    /** When the sign-in stops working, where the server knows. */
    val grantExpiresAt: Long?,
    /** Plan flags from `profileData.account` (`claudePlanLabel`). */
    val hasClaudeMax: Boolean = false,
    val hasClaudePro: Boolean = false,
    /** Email and organization from `profileData` (`AccountUsageDialog` / `claudePlanLine`). */
    val profileEmail: String? = null,
    val organizationType: String? = null,
    val organizationName: String? = null,
    /** `usageCaps` and `capState` of the record: the caps the card names and the server's verdict on them. */
    val caps: AccountCaps = AccountCaps(),
    /** Which account a chat takes first: -100..100, higher first, 0 by default. */
    val priority: Int = 0,
    /** A limit the server is waiting out, and until when (Unix seconds). */
    val limitUntil: Long? = null,
    val limitReason: String? = null,
    /** While [status] is `cooldown`: when the account comes back (Unix seconds). */
    val cooldownUntil: Long? = null,
) {
    companion object {
        fun from(value: JsonElement?): AccountInfo? {
            val id = value["id"].string ?: return null
            val profileData = value["profileData"]
            val profileAccount = profileData["account"]
            val profileOrg = profileData["organization"]
            return AccountInfo(
                id = id,
                label = value["label"].string,
                email = value["email"].string,
                status = value["status"].string ?: "active",
                expiresAt = value["expiresAt"].long,
                hasRefreshToken = value["hasRefreshToken"].bool == true,
                reauthRequired = value["reauthRequired"].bool == true,
                grantExpiresAt = value["grantExpiresAt"].long,
                hasClaudeMax = profileAccount["has_claude_max"].bool == true,
                hasClaudePro = profileAccount["has_claude_pro"].bool == true,
                profileEmail = profileAccount["email"].string,
                organizationType = profileOrg["organization_type"].string,
                organizationName = profileOrg["name"].string,
                caps = AccountCaps.from(value),
                priority = (value["priority"].int ?: 0).coerceIn(-100, 100),
                limitUntil = value["limitUntil"].long,
                limitReason = value["limitReason"].string,
                cooldownUntil = value["cooldownUntil"].long,
            )
        }
    }
}

/** One account's windows as `GET /api/accounts/usage` reports them (`AccountUsageEntry.usage`). */
data class AccountUsage(
    val lastFetchedAt: String? = null,
    val session: LimitBucket? = null,
    val weekly: LimitBucket? = null,
    val weeklyOpus: LimitBucket? = null,
    val weeklySonnet: LimitBucket? = null,
    val weeklyScoped: List<LimitBucket> = emptyList(),
    /** Claude's free limit resets the account holds. */
    val limitResets: ClaudeLimitResets? = null,
    /** The server's Daily guard reading; absent when the account reports no weekly window. */
    val dailyGuard: DailyGuard? = null,
) {
    val hasBuckets: Boolean
        get() = session != null || weekly != null || weeklyOpus != null || weeklySonnet != null || weeklyScoped.isNotEmpty()

    companion object {
        fun from(value: JsonElement?) = AccountUsage(
            lastFetchedAt = value["lastFetchedAt"].string,
            session = LimitBucket.from(value["session"]),
            weekly = LimitBucket.from(value["weekly"]),
            weeklyOpus = LimitBucket.from(value["weeklyOpus"]),
            weeklySonnet = LimitBucket.from(value["weeklySonnet"]),
            weeklyScoped = value["weeklyScoped"].array.orEmpty().mapNotNull(LimitBucket::from),
            limitResets = ClaudeLimitResets.from(value["limitResets"]),
            dailyGuard = DailyGuard.from(value["dailyGuard"]),
        )
    }
}

/** An account in the shape every account card speaks (`AccountUsageEntry`): a Claude one, or a Codex one made to fit. */
data class AccountUsageEntry(
    val accountId: String,
    val accountLabel: String?,
    val accountStatus: String,
    /** A sign-in rather than a static API key. */
    val isOAuth: Boolean,
    val usage: AccountUsage,
) {
    companion object {
        fun from(value: JsonElement?): AccountUsageEntry? {
            val id = value["accountId"].string ?: return null
            return AccountUsageEntry(
                accountId = id,
                accountLabel = value["accountLabel"].string,
                accountStatus = value["accountStatus"].string ?: "active",
                isOAuth = value["isOAuth"].bool == true,
                usage = AccountUsage.from(value["usage"]),
            )
        }
    }
}

/** A Codex account as `GET /api/codex-accounts` lists it (`CodexAccount` of use-codex-accounts.ts). */
data class CodexAccount(
    val id: String,
    val label: String,
    /** `chatgpt` (a sign-in) or `apiKey`. */
    val type: String,
    val planType: String?,
    val status: String,
    val dailyGuardEnabled: Boolean,
    /** The server saw this account's login refused (revoked or expired). Live, not stored. */
    val signedOut: Boolean,
    val caps: AccountCaps = AccountCaps(),
    val creditHold: CreditHold? = null,
) {
    companion object {
        fun from(value: JsonElement?): CodexAccount? {
            val id = value["id"].string ?: return null
            return CodexAccount(
                id = id,
                label = value["label"].string.orEmpty(),
                type = value["type"].string.orEmpty(),
                planType = value["planType"].string,
                status = value["status"].string ?: "active",
                dailyGuardEnabled = value["dailyGuardEnabled"].bool == true,
                signedOut = value["signedOut"].bool == true,
                caps = AccountCaps.from(value),
                creditHold = value["creditHold"].takeIf { it.obj != null }
                    ?.let { CreditHold(it["until"].long, it["clearedAt"].long != null, it["reason"].string) },
            )
        }
    }
}

/** A Codex account the server keeps back from spending credits; no [until] means until it is cleared. */
data class CreditHold(val until: Long?, val cleared: Boolean, val reason: String? = null)

/** One chat running on an account now (`GET /api/accounts/running-chats`). */
data class RunningChat(
    val provider: String,
    val accountId: String,
    val sessionId: String,
    val project: String,
    val title: String?,
) {
    companion object {
        fun from(value: JsonElement?): RunningChat? {
            return RunningChat(
                provider = value["provider"].string ?: return null,
                accountId = value["accountId"].string ?: return null,
                sessionId = value["sessionId"].string ?: return null,
                project = value["project"].string.orEmpty(),
                title = value["title"].string,
            )
        }
    }
}

/**
 * An Antigravity account as `GET /api/antigravity-accounts` lists it (`AntigravityAccount` of
 * antigravity-account.service.ts). The ambient IDE/CLI account has `id == "default"` and `home == ""`.
 */
data class AntigravityAccount(
    val id: String,
    val label: String,
    val email: String? = null,
    val planType: String? = null,
    val home: String = "",
    val status: String = "active",
    val addedAt: String = "",
    /** Caps and their verdict per model group, by `gemini` / `claudeGpt`. */
    val groupCaps: Map<String, AccountCaps> = emptyMap(),
    /** Google refused this account's sign-in. */
    val authFailed: Boolean = false,
) {
    val isDefault: Boolean
        get() = id == DEFAULT_ID

    /** `formatAntigravityAccountLabel`: label with its plan badge for the chat toolbar. */
    val displayLabel: String
        get() = if (!planType.isNullOrEmpty()) "$label · $planType" else label

    companion object {
        const val DEFAULT_ID = "default"

        fun from(value: JsonElement?): AntigravityAccount? {
            val id = value["id"].string ?: return null
            return AntigravityAccount(
                id = id,
                label = value["label"].string.orEmpty(),
                email = value["email"].string,
                planType = value["planType"].string,
                home = value["home"].string.orEmpty(),
                status = value["status"].string ?: "active",
                addedAt = value["addedAt"].string.orEmpty(),
                groupCaps = AccountCaps.groupsFrom(value),
                authFailed = value["authFailed"].bool == true,
            )
        }
    }
}
