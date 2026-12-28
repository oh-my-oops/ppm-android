package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.AccountInfo
import dev.ohmyoops.ppm.protocol.AccountUsageEntry
import dev.ohmyoops.ppm.protocol.AntigravityAccount
import dev.ohmyoops.ppm.protocol.ClaudeLimitResetAnswer
import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.protocol.CodexAccount
import dev.ohmyoops.ppm.protocol.ContributingRange
import dev.ohmyoops.ppm.protocol.RunningChat
import dev.ohmyoops.ppm.protocol.UsageContributing
import dev.ohmyoops.ppm.protocol.UsageInfo
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * `GET /chat/usage` (use-usage.ts): the quota of the account [sessionId] is bound to, or, for a tab
 * with no session, of the [accountId] it claimed. [refresh] makes the server read the provider
 * again first. Null when the server has no reading at all.
 */
suspend fun ApiClient.chatUsage(project: String, providerId: String, sessionId: String?, accountId: String?, refresh: Boolean): UsageInfo? {
    val query = mutableListOf("providerId" to providerId)
    if (sessionId != null) query += "session" to sessionId
    if (accountId != null) query += "accountId" to accountId
    if (refresh) query += "refresh" to "1"
    return UsageInfo.from(call("GET", "${chatPath(project)}/usage", query))
}

/**
 * `PUT /chat/sessions/:id/account {accountId}`: binds [sessionId] to another account from its next
 * message. Refused with the server's reason when that account cannot serve it.
 */
suspend fun ApiClient.setSessionAccount(project: String, sessionId: String, accountId: String) {
    call("PUT", "${chatPath(project)}/sessions/${ApiClient.escape(sessionId)}/account", body = buildJsonObject { put("accountId", accountId) })
}

/** `GET /api/accounts`: every Claude account PPM holds. */
suspend fun ApiClient.accounts(): List<AccountInfo> = call("GET", "/api/accounts").array.orEmpty().mapNotNull(AccountInfo::from)

/** `GET /api/accounts/active`: the account the rotation would pick next, if any. */
suspend fun ApiClient.activeAccount(): AccountInfo? = AccountInfo.from(call("GET", "/api/accounts/active"))

/**
 * `GET /api/accounts/usage`: every Claude account's windows. [refresh] (the refresh button, as the web's
 * `getAllAccountUsages({ refresh })`) has the server ask Anthropic for every account first, which can take seconds;
 * without it the server answers the readings it already holds.
 */
suspend fun ApiClient.accountUsages(refresh: Boolean = false): List<AccountUsageEntry> =
    call("GET", "/api/accounts/usage", query = if (refresh) listOf("refresh" to "1") else emptyList()).array.orEmpty()
        .mapNotNull(AccountUsageEntry::from)

/**
 * `GET /api/usage/contributing`: what has been consuming a Claude account's limits on this machine
 * (`fetchUsageContributing` in `usage-contributing.ts`, ppm/180). Read-only GET route.
 */
suspend fun ApiClient.usageContributing(range: ContributingRange, accountId: String? = null): UsageContributing {
    val query = mutableListOf("range" to range.wire)
    if (!accountId.isNullOrEmpty()) query += "account" to accountId
    return UsageContributing.from(call("GET", "/api/usage/contributing", query))
        ?: throw PpmError.BadResponse("Unexpected usage contributing response.")
}

/**
 * `PATCH /api/accounts/:id {status}`: switches a Claude account on or off. Switching one back on
 * makes the server prove its token first, which can take most of a minute and fail with a
 * message worth showing.
 */
suspend fun ApiClient.setAccountStatus(id: String, status: String) {
    call("PATCH", "/api/accounts/${ApiClient.escape(id)}", body = buildJsonObject { put("status", status) })
}

/** `PATCH /api/accounts/:id {priority}`: higher is used first; 0 is the default order. */
suspend fun ApiClient.setAccountPriority(id: String, priority: Int) {
    call("PATCH", "/api/accounts/${ApiClient.escape(id)}", body = buildJsonObject { put("priority", priority) })
}

/** `GET /api/accounts/running-chats`: the chats running right now on an account of any provider. */
suspend fun ApiClient.runningChats(): List<RunningChat> =
    call("GET", "/api/accounts/running-chats")["items"].array.orEmpty().mapNotNull(RunningChat::from)

/**
 * `PATCH /api/accounts/:id {label}`: gives a Claude account a name of its own (`account-rename-dialog.tsx`).
 * The server trims and caps it (80 characters) and refuses with a message worth showing.
 */
suspend fun ApiClient.renameAccount(id: String, label: String) {
    call("PATCH", "/api/accounts/${ApiClient.escape(id)}", body = buildJsonObject { put("label", label) })
}

/** `PATCH /api/accounts/:id {dailyGuardEnabled}`: a Claude account's Daily guard switch (ppm/232). */
suspend fun ApiClient.setAccountDailyGuard(id: String, enabled: Boolean) {
    call("PATCH", "/api/accounts/${ApiClient.escape(id)}", body = buildJsonObject { put("dailyGuardEnabled", enabled) })
}

/** `GET /api/codex-accounts`: the Codex accounts PPM manages; none means chats run on `~/.codex`. */
suspend fun ApiClient.codexAccounts(): List<CodexAccount> =
    call("GET", "/api/codex-accounts")["accounts"].array.orEmpty().mapNotNull(CodexAccount::from)

/** `GET /api/codex-accounts/usage`: each Codex account's quota, by account id. */
suspend fun ApiClient.codexUsages(): Map<String, UsageInfo> =
    call("GET", "/api/codex-accounts/usage").obj.orEmpty().mapNotNull { (id, usage) -> UsageInfo.from(usage)?.let { id to it } }.toMap()

/** `PATCH /api/codex-accounts/:id {status}`, which answers at once: there is no token to prove. */
suspend fun ApiClient.setCodexAccountStatus(id: String, status: String) {
    call("PATCH", "/api/codex-accounts/${ApiClient.escape(id)}", body = buildJsonObject { put("status", status) })
}

/** `PATCH /api/codex-accounts/:id {dailyGuardEnabled}`. */
suspend fun ApiClient.setCodexDailyGuard(id: String, enabled: Boolean) {
    call("PATCH", "/api/codex-accounts/${ApiClient.escape(id)}", body = buildJsonObject { put("dailyGuardEnabled", enabled) })
}

/**
 * `POST /api/codex-accounts/:id/reset-credit {creditId?}`: spends one free rate-limit reset, the
 * [creditId] picked or, without one, the soonest to lapse. Answers how it went — `reset`,
 * `nothingToReset`, `noCredit` or `alreadyRedeemed` — and is refused (409) unless a limit is
 * reached right now and the credit is still listed.
 */
suspend fun ApiClient.spendCodexResetCredit(id: String, creditId: String? = null): String =
    call(
        "POST",
        "/api/codex-accounts/${ApiClient.escape(id)}/reset-credit",
        body = buildJsonObject { if (creditId != null) put("creditId", creditId) },
    )["outcome"].string.orEmpty()

/**
 * `POST /api/accounts/:id/limit-reset {grantId}`: spends one of a Claude account's free limit
 * resets. Refused (409) unless Anthropic lists that grant as usable right now, read live.
 */
suspend fun ApiClient.spendClaudeLimitReset(id: String, grantId: String): ClaudeLimitResetAnswer =
    ClaudeLimitResetAnswer.from(
        call("POST", "/api/accounts/${ApiClient.escape(id)}/limit-reset", body = buildJsonObject { put("grantId", grantId) }),
    )

/** `GET /api/antigravity-accounts`: the Antigravity accounts PPM manages (ambient `~/.gemini` + isolated logins). */
suspend fun ApiClient.antigravityAccounts(): List<AntigravityAccount> =
    call("GET", "/api/antigravity-accounts")["accounts"].array.orEmpty().mapNotNull(AntigravityAccount::from)

/** `GET /api/antigravity-accounts/usage`: each Antigravity account's quota, by account id. */
suspend fun ApiClient.antigravityUsages(): Map<String, UsageInfo> =
    call("GET", "/api/antigravity-accounts/usage").obj.orEmpty().mapNotNull { (id, usage) -> UsageInfo.from(usage)?.let { id to it } }.toMap()

/** `PATCH /api/antigravity-accounts/:id {status}`: switches an Antigravity account on or off and returns the updated account. */
suspend fun ApiClient.setAntigravityAccountStatus(id: String, status: String): AntigravityAccount? =
    AntigravityAccount.from(call("PATCH", "/api/antigravity-accounts/${ApiClient.escape(id)}", body = buildJsonObject { put("status", status) }))

/** `PATCH /api/antigravity-accounts/:id {dailyGuardEnabled}`: an Antigravity account's Daily guard switch (ppm/232), which holds every model group it has a weekly window for. */
suspend fun ApiClient.setAntigravityDailyGuard(id: String, enabled: Boolean): AntigravityAccount? =
    AntigravityAccount.from(call("PATCH", "/api/antigravity-accounts/${ApiClient.escape(id)}", body = buildJsonObject { put("dailyGuardEnabled", enabled) }))

/**
 * A change to one set of usage caps (ppm/236): only the windows that changed, a whole percent each, or null to remove that
 * cap (`UsageCapsPatch` in `shared/account-usage-caps.ts`). The server merges it window by window, so a window left out keeps
 * what another device set. Never empty: there is nothing to send then.
 */
typealias UsageCapsPatch = Map<CapWindow, Int?>

private fun capsBody(patch: UsageCapsPatch): JsonObject {
    require(patch.isNotEmpty()) { "A usage caps change names at least one window." }
    return buildJsonObject { patch.forEach { (window, percent) -> put(window.key, percent) } }
}

/** `PATCH /api/accounts/:id {usageCaps}`: a Claude account's caps. The server's refusal (400) is thrown with its own words. */
suspend fun ApiClient.setAccountUsageCaps(id: String, patch: UsageCapsPatch) {
    val caps = capsBody(patch)
    call("PATCH", "/api/accounts/${ApiClient.escape(id)}", body = buildJsonObject { put("usageCaps", caps) })
}

/** `PATCH /api/codex-accounts/:id {usageCaps}`: a Codex account's caps. Sent alone: the route ignores a `status` beside it. */
suspend fun ApiClient.setCodexUsageCaps(id: String, patch: UsageCapsPatch) {
    val caps = capsBody(patch)
    call("PATCH", "/api/codex-accounts/${ApiClient.escape(id)}", body = buildJsonObject { put("usageCaps", caps) })
}

/**
 * `PATCH /api/antigravity-accounts/:id {usageCaps: {groups: {<group>: {…}}}}`: the caps of one model group ([group] is
 * `gemini` or `claudeGpt`). One group per call, and never `null` or `{}` for it: that would clear the group.
 */
suspend fun ApiClient.setAntigravityUsageCaps(id: String, group: String, patch: UsageCapsPatch) {
    val caps = capsBody(patch)
    call(
        "PATCH",
        "/api/antigravity-accounts/${ApiClient.escape(id)}",
        body = buildJsonObject { put("usageCaps", buildJsonObject { put("groups", buildJsonObject { put(group, caps) }) }) },
    )
}
