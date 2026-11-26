package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.RememberedApprovalsState
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * `/api/approval-rules` (Settings → Approvals): lists the remembered rules, flips the feature's
 * switch, removes one rule. A rule is only ever made by a person's "Allow & remember" on a card.
 * Not to be confused with `/api/settings/approval-rules` ("Always in this project" on a Claude card).
 */

suspend fun ApiClient.rememberedApprovals(): RememberedApprovalsState = RememberedApprovalsState.from(call("GET", "/api/approval-rules"))

suspend fun ApiClient.setRememberedApprovalsEnabled(enabled: Boolean) {
    call("PUT", "/api/approval-rules/enabled", body = buildJsonObject { put("enabled", enabled) })
}

suspend fun ApiClient.removeRememberedApproval(id: String) {
    call("DELETE", "/api/approval-rules/" + ApiClient.escape(id))
}
