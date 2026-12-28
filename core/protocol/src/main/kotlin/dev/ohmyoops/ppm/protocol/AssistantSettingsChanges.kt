package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject

/*
 * The settings the PPM Assistant changed (`src/shared/assistant-settings-changes.ts`), as Settings →
 * PPM Assistant → Changes lists them and the chat card shows them. Read field by field: a row the
 * app cannot read is left out, a field it does not know is ignored. A secret never appears here.
 */

/** On `/ws/global` after the change log moved: the Changes tab reads it again. */
const val SETTING_CHANGES_EVENT = "assistant:settings_changes_changed"

/** `/api/assistant/settings-changes`. */
const val SETTING_CHANGES_API = "/api/assistant/settings-changes"

/** Why a row cannot be undone now (`SettingUndoBlock`); none when Undo is offered. */
sealed interface SettingUndoBlock {
    data object Undone : SettingUndoBlock

    data class Moved(val current: String) : SettingUndoBlock

    data class NotUndoable(val detail: String) : SettingUndoBlock

    companion object {
        fun from(json: JsonElement?): SettingUndoBlock? = when (json["reason"].string) {
            "undone" -> Undone
            "moved" -> Moved(json["current"].string.orEmpty())
            "not_undoable" -> NotUndoable(json["detail"].string.orEmpty())
            else -> null
        }
    }
}

/** One row of the change log (`SettingChangeView`). */
data class SettingChange(
    val id: Long,
    val at: Long,
    val sessionId: String?,
    /** `ppm` or `telegram`. */
    val origin: String,
    /** `full`, `card` or `user`. */
    val approval: String,
    /** `setting`, `install` or `uninstall`. */
    val kind: String,
    val key: String,
    val label: String,
    val beforeText: String?,
    val afterText: String?,
    val note: String?,
    val undoes: Long?,
    val undoneAt: Long?,
    val undoneBy: Long?,
    val undo: SettingUndoBlock?,
) {
    companion object {
        fun from(json: JsonElement?): SettingChange? {
            if (json !is JsonObject) return null
            val id = json["id"].long ?: return null
            return SettingChange(
                id = id,
                at = json["at"].long ?: 0,
                sessionId = json["sessionId"].string,
                origin = json["origin"].string ?: "ppm",
                approval = json["approval"].string.orEmpty(),
                kind = json["kind"].string ?: "setting",
                key = json["key"].string.orEmpty(),
                label = json["label"].string ?: json["key"].string.orEmpty(),
                beforeText = json["beforeText"].string,
                afterText = json["afterText"].string,
                note = json["note"].string,
                undoes = json["undoes"].long,
                undoneAt = json["undoneAt"].long,
                undoneBy = json["undoneBy"].long,
                // A row whose block the app cannot read offers no Undo rather than a wrong one.
                undo = json["undo"].let { u -> if (u == null || u is JsonNull) null else SettingUndoBlock.from(u) ?: SettingUndoBlock.NotUndoable("") },
            )
        }
    }
}

/** `GET /api/assistant/settings-changes` (`SettingChangesList`). */
data class SettingChangesList(val enabled: Boolean, val changes: List<SettingChange>) {
    companion object {
        fun from(json: JsonElement?) = SettingChangesList(
            enabled = json["enabled"].bool == true,
            changes = json["changes"].array.orEmpty().mapNotNull(SettingChange::from),
        )
    }
}

/** The Changes tab's filters (`ChangesFilter`). */
enum class SettingChangesFilter(val id: String, val label: String) {
    ALL("all", "All"),
    SETTINGS("settings", "Settings"),
    INSTALLS("installs", "Installs"),
    UNDONE("undone", "Undone"),
}

/** `filterChanges`. */
fun filterSettingChanges(changes: List<SettingChange>, filter: SettingChangesFilter): List<SettingChange> = when (filter) {
    SettingChangesFilter.ALL -> changes
    SettingChangesFilter.SETTINGS -> changes.filter { it.kind == "setting" }
    SettingChangesFilter.INSTALLS -> changes.filter { it.kind != "setting" }
    SettingChangesFilter.UNDONE -> changes.filter { it.undoneAt != null || it.undoes != null }
}

/** A badge saying how a change came about (`ChangeBadge`): tone `full`, `card` or `plain`. */
data class SettingChangeBadge(val label: String, val tone: String)

/** `changeHowBadges`. */
fun settingChangeBadges(c: SettingChange): List<SettingChangeBadge> {
    val via = SettingChangeBadge(if (c.origin == "telegram") "Telegram" else "PPM", "plain")
    val how = when (c.approval) {
        "full" -> SettingChangeBadge("Full · no card", "full")
        "card" -> SettingChangeBadge("Allowed on card", "card")
        else -> SettingChangeBadge("Your undo", "plain")
    }
    return if (c.undoes != null) listOf(via, SettingChangeBadge("Undoes #${c.undoes}", "plain"), how) else listOf(via, how)
}

/** `undoNote`: why there is no Undo, as one line; null when Undo is offered. [time] formats `undoneAt`. */
fun settingUndoNote(c: SettingChange, time: (Long) -> String): String? = when (val u = c.undo) {
    null -> null
    SettingUndoBlock.Undone -> c.undoneAt?.let { "Undone ${time(it)}." } ?: "Undone."
    is SettingUndoBlock.Moved -> "Changed again since (now ${u.current}) — can't undo."
    is SettingUndoBlock.NotUndoable -> if (c.kind == "setting") u.detail.takeIf { it.isNotEmpty() } else null
}

/** One change a settings tool answered with (`SettingsToolChange`). */
data class SettingsToolChange(val changeId: Long, val key: String, val label: String, val before: String?, val after: String?, val note: String?)

/** What `settings_set`, `settings_undo` and `settings_install` answer (`SettingsToolResult`). */
data class SettingsToolResult(
    /** `changed`, `unchanged`, `stale`, `installing`, `installed`, `uninstalled` or `undone`. */
    val outcome: String,
    val approval: String?,
    val changes: List<SettingsToolChange>,
    /** A background install still running: its component and option. */
    val installComponent: String?,
    val installOption: String?,
    val note: String?,
) {
    companion object {
        private val OUTCOMES = setOf("changed", "unchanged", "stale", "installing", "installed", "uninstalled", "undone", "done")
        private val APPROVALS = setOf("full", "card", "user")

        private fun change(v: JsonElement?): SettingsToolChange? {
            val id = v["changeId"].long ?: return null
            val label = v["label"].string ?: return null
            val key = v["key"].string ?: return null
            return SettingsToolChange(id, key, label, v["before"].string, v["after"].string, v["note"].string)
        }

        /** The tool's JSON answer, or null for an error, a refusal or anything unexpected. */
        fun from(json: JsonElement?): SettingsToolResult? {
            if (json !is JsonObject) return null
            val outcome = json["outcome"].string?.takeIf { it in OUTCOMES } ?: return null
            val install = json["install"] as? JsonObject
            return SettingsToolResult(
                outcome = outcome,
                approval = json["approval"].string?.takeIf { it in APPROVALS },
                changes = json["changes"].array.orEmpty().mapNotNull(::change),
                installComponent = install?.get("component").string,
                installOption = install?.get("option").string,
                note = json["note"].string,
            )
        }
    }
}
