package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.int
import dev.ohmyoops.ppm.protocol.long
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.string
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * The agent org chart's REST calls (`/api/org`, routes/org.ts) as the web's `org-api.ts` makes them,
 * and the shapes they answer (`shared/org.ts`), read field by field so a field the server adds later
 * never fails a decode. A server older than the chart answers 404 (or the web app's page): the app
 * then treats the chart as absent and shows no way into it.
 */

/** Announced on `/ws/global` after any change to members or departments. */
const val ORG_CHANGED_EVENT = "org:changed"

/** Active agents per project. */
const val ORG_MAX_MEMBERS_PER_PROJECT = 20
const val ORG_MAX_DEPARTMENTS_PER_PROJECT = 20
const val ORG_TITLE_MAX = 60
const val ORG_DEPARTMENT_NAME_MAX = 40

/** Icons an agent may carry (`ORG_ICONS`), kebab-case names of the app's product icons. */
val ORG_ICONS = listOf(
    "bot", "users", "user-round", "brain", "sparkles", "zap",
    "git-pull-request", "git-branch", "git-merge", "arrow-up-circle", "cloud-upload",
    "bug", "flask-conical", "code", "terminal", "database", "wrench",
    "send", "message-circle", "hash", "bell", "calendar-clock", "list-todo",
    "clipboard-list", "file-text", "search", "shield-check", "globe", "palette",
    "monitor-smartphone", "ticket", "lightbulb", "gauge",
)
const val ORG_DEFAULT_ICON = "bot"

/** A department of a project (`OrgDepartment`). */
data class OrgDepartment(val id: String, val projectName: String, val name: String, val headSessionId: String?, val createdAt: Long) {
    companion object {
        fun from(json: JsonElement?): OrgDepartment? {
            val id = json["id"].string ?: return null
            return OrgDepartment(id, json["projectName"].string.orEmpty(), json["name"].string.orEmpty(), json["headSessionId"].string, json["createdAt"].long ?: 0)
        }
    }
}

/** The open PPM task a chat works on. */
data class OrgTaskRef(val id: String, val ref: String, val title: String) {
    companion object {
        fun from(json: JsonElement?): OrgTaskRef? {
            val id = json["id"].string ?: return null
            return OrgTaskRef(id, json["ref"].string.orEmpty(), json["title"].string.orEmpty())
        }
    }
}

/** `working`, `needs` or `idle` (`OrgChatState`). */
object OrgChatState {
    const val WORKING = "working"
    const val NEEDS = "needs"
    const val IDLE = "idle"
    fun of(raw: String?): String = when (raw) { WORKING, NEEDS -> raw; else -> IDLE }
}

/** What a node shows of the chat behind it (`OrgChatInfo`); [parentSessionId] only for a child chat. */
data class OrgChatInfo(
    val sessionId: String,
    val providerId: String,
    val chatTitle: String?,
    val state: String,
    val schedules: Int,
    val currentTask: OrgTaskRef?,
    val parentSessionId: String? = null,
    /** Its newest activity, ms; absent from older servers. */
    val lastActiveAt: Long? = null,
    /** Running, waiting, scheduled or recently active; absent from older servers. */
    val inUse: Boolean? = null,
) {
    companion object {
        fun from(json: JsonElement?): OrgChatInfo? {
            val id = json["sessionId"].string ?: return null
            return OrgChatInfo(
                sessionId = id,
                providerId = json["providerId"].string.orEmpty(),
                chatTitle = json["chatTitle"].string,
                state = OrgChatState.of(json["state"].string),
                schedules = json["schedules"].int ?: 0,
                currentTask = OrgTaskRef.from(json["currentTask"]),
                parentSessionId = json["parentSessionId"].string,
                lastActiveAt = json["lastActiveAt"].long,
                inUse = json["inUse"].bool,
            )
        }
    }
}

/** Who an agent reports to once its own choice and the project's manager are taken into account. */
data class OrgReportsTo(val kind: String, val sessionId: String?)

/** One agent (`OrgMemberView`): its row plus what its chat is doing. */
data class OrgMember(
    val sessionId: String,
    val providerId: String,
    val projectName: String,
    val title: String,
    val icon: String,
    val superiorSessionId: String?,
    val departmentId: String?,
    /** `user`, `assistant` or `session`. */
    val createdByKind: String,
    val createdBySession: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val archivedAt: Long?,
    val chatTitle: String?,
    val state: String,
    val schedules: Int,
    val currentTask: OrgTaskRef?,
    val reportsTo: OrgReportsTo,
) {
    val archived: Boolean get() = archivedAt != null

    companion object {
        fun from(json: JsonElement?): OrgMember? {
            val id = json["sessionId"].string ?: return null
            val to = json["reportsTo"]
            return OrgMember(
                sessionId = id,
                providerId = json["providerId"].string.orEmpty(),
                projectName = json["projectName"].string.orEmpty(),
                title = json["title"].string.orEmpty(),
                icon = json["icon"].string?.takeIf { it in ORG_ICONS } ?: ORG_DEFAULT_ICON,
                superiorSessionId = json["superiorSessionId"].string,
                departmentId = json["departmentId"].string,
                createdByKind = json["createdByKind"].string ?: "user",
                createdBySession = json["createdBySession"].string,
                createdAt = json["createdAt"].long ?: 0,
                updatedAt = json["updatedAt"].long ?: 0,
                archivedAt = json["archivedAt"].long,
                chatTitle = json["chatTitle"].string,
                state = OrgChatState.of(json["state"].string),
                schedules = json["schedules"].int ?: 0,
                currentTask = OrgTaskRef.from(json["currentTask"]),
                reportsTo = OrgReportsTo(to["kind"].string ?: "manager", to["sessionId"].string),
            )
        }
    }
}

/** One project's part of the chart (`OrgProjectView`). */
data class OrgProjectView(
    val name: String,
    val path: String,
    val manager: OrgChatInfo?,
    val departments: List<OrgDepartment>,
    val members: List<OrgMember>,
    val children: List<OrgChatInfo>,
    val childCounts: Map<String, Int>,
    /** Of those, how many are in use; absent from older servers. */
    val activeChildCounts: Map<String, Int> = emptyMap(),
)

/** `GET /api/org` (`OrgView`). An answer with no project list reads as the chart turned off. */
data class OrgView(val enabled: Boolean, val assistantSessionId: String?, val projects: List<OrgProjectView>) {
    companion object {
        val OFF = OrgView(false, null, emptyList())

        fun from(json: JsonElement?): OrgView {
            val projects = json["projects"].array ?: return OFF
            return OrgView(
                enabled = json["enabled"].bool == true,
                assistantSessionId = json["assistant"]["sessionId"].string,
                projects = projects.mapNotNull { p ->
                    val name = p["name"].string ?: return@mapNotNull null
                    OrgProjectView(
                        name = name,
                        path = p["path"].string.orEmpty(),
                        manager = OrgChatInfo.from(p["manager"]),
                        departments = p["departments"].array.orEmpty().mapNotNull(OrgDepartment::from),
                        members = p["members"].array.orEmpty().mapNotNull(OrgMember::from),
                        children = p["children"].array.orEmpty().mapNotNull(OrgChatInfo::from).filter { it.parentSessionId != null },
                        childCounts = p["childCounts"].obj.orEmpty().mapNotNull { (k, v) -> v.int?.let { k to it } }.toMap(),
                        activeChildCounts = p["activeChildCounts"].obj.orEmpty().mapNotNull { (k, v) -> v.int?.let { k to it } }.toMap(),
                    )
                },
            )
        }
    }
}

/** What `POST /api/org/agents` answers: the new chat, and whether its first message went out. */
data class OrgCreatedAgent(val sessionId: String, val firstMessageSent: Boolean?, val firstMessageError: String?)

/**
 * A change to an agent (`PATCH /api/org/members/:id`). A null field is left as it is; [superior] and
 * [department] are set only when [changeSuperior] / [changeDepartment] say so, a null value then clearing it.
 */
data class OrgMemberPatch(
    val title: String? = null,
    val icon: String? = null,
    val changeSuperior: Boolean = false,
    val superior: String? = null,
    val changeDepartment: Boolean = false,
    val department: String? = null,
)

private fun optional(value: String?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull

suspend fun ApiClient.orgView(project: String? = null): OrgView =
    OrgView.from(call("GET", "/api/org", project?.let { listOf("project" to it) }.orEmpty()))

/** Turns the chart on or off (`PUT /api/org/settings`). */
suspend fun ApiClient.setOrgEnabled(enabled: Boolean) {
    call("PUT", "/api/org/settings", body = buildJsonObject { put("enabled", enabled) })
}

/** Makes an existing chat an agent (`POST /api/org/members`). */
suspend fun ApiClient.addOrgMember(
    project: String,
    sessionId: String,
    providerId: String?,
    title: String,
    icon: String?,
    superiorSessionId: String?,
    departmentId: String?,
): OrgMember? {
    val body = buildJsonObject {
        put("project", project)
        put("sessionId", sessionId)
        providerId?.let { put("providerId", it) }
        put("title", title)
        icon?.let { put("icon", it) }
        put("superiorSessionId", optional(superiorSessionId))
        put("departmentId", optional(departmentId))
    }
    return OrgMember.from(call("POST", "/api/org/members", body = body)["member"])
}

/** Creates a new chat and makes it an agent (`POST /api/org/agents`). */
suspend fun ApiClient.createOrgAgent(
    project: String,
    providerId: String,
    title: String,
    icon: String?,
    superiorSessionId: String?,
    departmentId: String?,
    firstMessage: String?,
): OrgCreatedAgent {
    val body = buildJsonObject {
        put("project", project)
        put("providerId", providerId)
        put("title", title)
        icon?.let { put("icon", it) }
        put("superiorSessionId", optional(superiorSessionId))
        put("departmentId", optional(departmentId))
        firstMessage?.takeIf { it.isNotBlank() }?.let { put("firstMessage", it) }
    }
    val data = call("POST", "/api/org/agents", body = body)
    val first = data["firstMessage"].takeIf { it.obj != null }
    return OrgCreatedAgent(
        sessionId = data["sessionId"].string ?: throw PpmError.BadResponse("The server did not name the new chat."),
        firstMessageSent = first?.let { it["sent"].bool == true },
        firstMessageError = first?.get("error")?.string,
    )
}

suspend fun ApiClient.updateOrgMember(sessionId: String, patch: OrgMemberPatch): OrgMember? {
    val body = buildJsonObject {
        patch.title?.let { put("title", it) }
        patch.icon?.let { put("icon", it) }
        if (patch.changeSuperior) put("superiorSessionId", optional(patch.superior))
        if (patch.changeDepartment) put("departmentId", optional(patch.department))
    }
    return OrgMember.from(call("PATCH", "/api/org/members/${ApiClient.escape(sessionId)}", body = body)["member"])
}

suspend fun ApiClient.archiveOrgMember(sessionId: String) {
    call("POST", "/api/org/members/${ApiClient.escape(sessionId)}/archive")
}

suspend fun ApiClient.restoreOrgMember(sessionId: String) {
    call("POST", "/api/org/members/${ApiClient.escape(sessionId)}/restore")
}

/** Removes the role; the chat itself stays. */
suspend fun ApiClient.removeOrgMember(sessionId: String) {
    call("DELETE", "/api/org/members/${ApiClient.escape(sessionId)}")
}

suspend fun ApiClient.createOrgDepartment(project: String, name: String, headSessionId: String? = null): OrgDepartment? {
    val body: JsonObject = buildJsonObject {
        put("project", project)
        put("name", name)
        put("headSessionId", optional(headSessionId))
    }
    return OrgDepartment.from(call("POST", "/api/org/departments", body = body)["department"])
}

/** Renames a department or changes its head; [changeHead] says whether [headSessionId] (null clears it) is sent. */
suspend fun ApiClient.updateOrgDepartment(id: String, name: String? = null, changeHead: Boolean = false, headSessionId: String? = null): OrgDepartment? {
    val body = buildJsonObject {
        name?.let { put("name", it) }
        if (changeHead) put("headSessionId", optional(headSessionId))
    }
    return OrgDepartment.from(call("PATCH", "/api/org/departments/${ApiClient.escape(id)}", body = body)["department"])
}

suspend fun ApiClient.deleteOrgDepartment(id: String) {
    call("DELETE", "/api/org/departments/${ApiClient.escape(id)}")
}

/** What a failed chart call shows (`orgErrorText`). */
fun orgErrorText(error: Throwable): String = when (error) {
    is PpmError.Server -> error.serverMessage.ifBlank { "Something went wrong" }
    else -> error.message?.takeIf { it.isNotBlank() } ?: "Something went wrong"
}

/** Whether the server has no chart at all (older than it), so the app hides every way into it. */
fun orgUnsupported(error: Throwable): Boolean =
    error is PpmError.OutdatedServer || (error is PpmError.Server && error.status == 404) ||
        (error is PpmError.BadResponse && error.message?.contains("404") == true)
