package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.int
import dev.ohmyoops.ppm.protocol.long
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * The agent org chart's layered rules (`/api/org/rules…`, routes/org-rules.ts) as the web's
 * `org-rules-api.ts` calls them, and the shapes they answer (`shared/org-rules.ts`), read field by
 * field. Every route answers 409 while the chart is off, 400 for text past a size limit (with the
 * reason) and 409 for a held change no longer waiting; the screen shows the message as it is. A
 * server older than the rules answers 404 or its web page ([orgRulesErrorText]).
 */

/** A layer holds at most this many bytes of text; a save past it is refused. The project layer is larger (below). */
const val ORG_RULES_LAYER_MAX_BYTES = 4 * 1024

/**
 * The project layer holds up to 16 KB: it is also the project's `.ppm/manager.md`, which allowed
 * 16 KB before the org chart existed, so a manager's rules are never cut to fit.
 */
const val ORG_RULES_PROJECT_LAYER_MAX_BYTES = 16 * 1024

/** What one chat receives, merged, is at most this many bytes: a full project layer and the four 4 KB layers around it. */
const val ORG_RULES_MERGED_MAX_BYTES = 32 * 1024

/** The most a layer of this kind may hold (`orgRulesLayerMaxBytes`). */
fun orgRulesLayerMaxBytes(kind: String): Int = if (kind == "project") ORG_RULES_PROJECT_LAYER_MAX_BYTES else ORG_RULES_LAYER_MAX_BYTES

/** The global layer's one id. */
const val ORG_GLOBAL_SCOPE_ID = "*"

/** Rule scopes in the order rules are merged, outermost first (`ORG_RULE_SCOPES`). */
val ORG_RULE_SCOPES = listOf("global", "project", "dept", "reports", "self")

/** One layer's address: `global` has the id `*`, `project` the project key, `dept` a department id, `reports`/`self` a session id. */
data class OrgRuleScope(val kind: String, val id: String) {
    /** One string per layer, for keys and tags. */
    val key: String get() = "$kind/$id"

    companion object {
        val GLOBAL = OrgRuleScope("global", ORG_GLOBAL_SCOPE_ID)

        fun from(json: JsonElement?): OrgRuleScope? {
            val kind = json["kind"].string ?: return null
            val id = json["id"].string ?: return null
            return OrgRuleScope(kind, id)
        }
    }
}

/** A change waiting on the user, as the lines it adds and removes against the rules in force. */
data class OrgRulesHeldChange(val hash: String, val proposed: String, val added: List<String>, val removed: List<String>)

/** Who wrote a layer last, as its history says. */
data class OrgRulesLastChange(val at: Long, val actor: String, val change: String)

/** One layer of a chat's rules, as the screen shows it (`OrgRulesLayerView`). */
data class OrgRulesLayerView(
    val scope: OrgRuleScope,
    val label: String,
    val who: String,
    val edit: String,
    /** What the user approved: authoritative. */
    val approved: String,
    /** Lines in force the user has not approved yet, in order. */
    val added: List<String>,
    /** The rules in force whole: what the editor starts from. */
    val accepted: String,
    val lines: Int,
    val bytes: Int,
    val held: OrgRulesHeldChange?,
    val lastChange: OrgRulesLastChange?,
) {
    companion object {
        fun from(json: JsonElement?): OrgRulesLayerView? {
            val scope = OrgRuleScope.from(json["scope"]) ?: return null
            val approved = json["approved"].string.orEmpty()
            val added = json["added"].array.orEmpty().mapNotNull { it.string }
            val held = json["held"].takeIf { it.obj != null }?.let { h ->
                h["hash"].string?.let { hash ->
                    OrgRulesHeldChange(
                        hash = hash,
                        proposed = h["proposed"].string.orEmpty(),
                        added = h["added"].array.orEmpty().mapNotNull { it.string },
                        removed = h["removed"].array.orEmpty().mapNotNull { it.string },
                    )
                }
            }
            val last = json["lastChange"].takeIf { it.obj != null }?.let { l ->
                OrgRulesLastChange(l["at"].long ?: 0, l["actor"].string.orEmpty(), l["change"].string.orEmpty())
            }
            return OrgRulesLayerView(
                scope = scope,
                label = json["label"].string ?: scope.kind,
                who = json["who"].string.orEmpty(),
                edit = json["edit"].string.orEmpty(),
                approved = approved,
                added = added,
                // A server before `accepted` (b0c056d8c): the approved text with the added lines after it.
                accepted = json["accepted"].string ?: listOf(approved, *added.toTypedArray()).filter { it.isNotEmpty() }.joinToString("\n"),
                lines = json["lines"].int ?: 0,
                bytes = json["bytes"].int ?: 0,
                held = held,
                lastChange = last,
            )
        }
    }
}

/** Who the merged view is about. */
data class OrgRulesSubject(
    /** `manager`, `agent`, `child` or `project`. */
    val kind: String,
    /** The chat; null for a project-only view. */
    val sessionId: String?,
    val name: String,
    val projectName: String?,
)

/** What one chat receives: its layers in merge order and the text they make (`OrgRulesMergedView`). */
data class OrgRulesMergedView(
    val subject: OrgRulesSubject,
    val layers: List<OrgRulesLayerView>,
    /** The text the chat is sent; empty when no layer holds a line. */
    val text: String,
    val lines: Int,
    val bytes: Int,
) {
    val isProject: Boolean get() = subject.kind == "project"

    companion object {
        fun from(json: JsonElement?): OrgRulesMergedView? {
            val s = json["subject"].takeIf { it.obj != null } ?: return null
            return OrgRulesMergedView(
                subject = OrgRulesSubject(s["kind"].string ?: "agent", s["sessionId"].string, s["name"].string.orEmpty(), s["projectName"].string),
                layers = json["layers"].array.orEmpty().mapNotNull(OrgRulesLayerView::from),
                text = json["text"].string.orEmpty(),
                lines = json["lines"].int ?: 0,
                bytes = json["bytes"].int ?: 0,
            )
        }
    }
}

data class OrgRulesHistoryEntry(val id: Long, val scope: OrgRuleScope, val text: String, val change: String, val actor: String, val at: Long) {
    companion object {
        fun from(json: JsonElement?): OrgRulesHistoryEntry? {
            val id = json["id"].long ?: return null
            val scope = OrgRuleScope.from(json["scope"]) ?: return null
            return OrgRulesHistoryEntry(id, scope, json["text"].string.orEmpty(), json["change"].string.orEmpty(), json["actor"].string.orEmpty(), json["at"].long ?: 0)
        }
    }
}

/** Chats that receive a layer, for "who will get this change". */
data class OrgRulesReceivers(val agents: Int, val childChats: Int, val names: List<String>)

/** A layer with its history (`OrgRulesLayerDetail`). */
data class OrgRulesLayerDetail(val layer: OrgRulesLayerView, val history: List<OrgRulesHistoryEntry>, val receivers: OrgRulesReceivers) {
    companion object {
        fun from(json: JsonElement?): OrgRulesLayerDetail? {
            val layer = OrgRulesLayerView.from(json["layer"]) ?: return null
            val r = json["receivers"]
            return OrgRulesLayerDetail(
                layer = layer,
                history = json["history"].array.orEmpty().mapNotNull(OrgRulesHistoryEntry::from),
                receivers = OrgRulesReceivers(r["agents"].int ?: 0, r["childChats"].int ?: 0, r["names"].array.orEmpty().mapNotNull { it.string }),
            )
        }
    }
}

private fun layerQuery(scope: OrgRuleScope) = listOf("kind" to scope.kind, "id" to scope.id)

private fun answered(what: String): Nothing = throw PpmError.BadResponse("The server did not answer with $what.")

/** What a chat is told ([sessionId]), else what a project's agents are told ([project], by name). */
suspend fun ApiClient.orgRulesMerged(sessionId: String? = null, project: String? = null): OrgRulesMergedView {
    val query = when {
        !sessionId.isNullOrEmpty() -> listOf("session" to sessionId)
        !project.isNullOrEmpty() -> listOf("project" to project)
        else -> emptyList()
    }
    return OrgRulesMergedView.from(call("GET", "/api/org/rules/merged", query)["view"]) ?: answered("the rules")
}

/** One layer with its history and who receives it. */
suspend fun ApiClient.orgRulesLayer(scope: OrgRuleScope): OrgRulesLayerDetail =
    OrgRulesLayerDetail.from(call("GET", "/api/org/rules/layer", layerQuery(scope))["detail"]) ?: answered("the layer")

/** A layer's history, newest first. */
suspend fun ApiClient.orgRulesHistory(scope: OrgRuleScope): List<OrgRulesHistoryEntry> =
    call("GET", "/api/org/rules/history", layerQuery(scope))["history"].array.orEmpty().mapNotNull(OrgRulesHistoryEntry::from)

/** The user's own text for a layer: in force at once. */
suspend fun ApiClient.saveOrgRulesLayer(scope: OrgRuleScope, text: String): OrgRulesLayerView? {
    val body = buildJsonObject {
        put("kind", scope.kind)
        put("id", scope.id)
        put("text", text)
    }
    return OrgRulesLayerView.from(call("PUT", "/api/org/rules/layer", body = body)["layer"])
}

/** Approve a held change ([approve]) or keep the rules as they are, naming the change by its hash. */
suspend fun ApiClient.decideOrgRulesLayer(scope: OrgRuleScope, approve: Boolean, hash: String): OrgRulesLayerView? {
    val body = buildJsonObject {
        put("kind", scope.kind)
        put("id", scope.id)
        put("action", if (approve) "approve" else "revert")
        put("hash", hash)
    }
    return OrgRulesLayerView.from(call("POST", "/api/org/rules/layer/decision", body = body)["layer"])
}

/**
 * What a failed rules call shows: the server's own reason (the chart is off, a size limit, a change
 * no longer waiting, a chat no rules apply to), or — for a server older than the rules, which has no
 * such route — that PPM needs updating.
 */
fun orgRulesErrorText(error: Throwable): String {
    if (error is PpmError.Server) {
        val message = error.serverMessage.trim()
        val bare = message.isEmpty() || message.equals("Not found", ignoreCase = true)
        if (!(error.status == 404 && bare)) return message.ifEmpty { "Something went wrong" }
    }
    if (orgUnsupported(error)) return ORG_RULES_UNSUPPORTED
    return orgErrorText(error)
}

const val ORG_RULES_UNSUPPORTED = "This PPM has no layered rules yet. Update PPM on that machine to use the Rules screen."
