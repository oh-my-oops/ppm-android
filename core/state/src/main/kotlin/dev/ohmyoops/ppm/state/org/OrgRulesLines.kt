package dev.ohmyoops.ppm.state.org

import dev.ohmyoops.ppm.client.OrgRulesHistoryEntry
import dev.ohmyoops.ppm.client.orgRulesLayerMaxBytes
import dev.ohmyoops.ppm.client.OrgRuleScope
import dev.ohmyoops.ppm.client.OrgRulesLastChange
import dev.ohmyoops.ppm.client.OrgRulesLayerView
import dev.ohmyoops.ppm.client.OrgRulesReceivers
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * The Rules screen's pure parts (`org-rules-lines.ts`, `org-rules-sections.tsx`'s `layerRows`,
 * `org-rules-layer-style.ts`, `open-org-rules.ts`'s request): which lines of a text are rules, what
 * an edit adds and removes, the running line numbers of the merged view and the words for a layer's
 * history. Kept apart from the composables so a 16 KB layer is measured once per change and tested
 * on the JVM.
 */

private val HEADING = Regex("^#{1,6}(\\s|$)")
private val LINE_BREAK = Regex("\\r?\\n")
private val SPACES = Regex("\\s+")

/** Whether a line (trimmed) is a Markdown heading. */
fun isRuleHeading(line: String): Boolean = HEADING.containsMatchIn(line.trim())

/** The lines of [text] that are rules: non-blank and not a Markdown heading (`ruleLinesOf`). */
fun ruleLinesOf(text: String): List<String> = text.split(LINE_BREAK).filter { line ->
    val t = line.trim()
    t.isNotEmpty() && !HEADING.containsMatchIn(t)
}

/** How many rule lines [text] holds (`countRuleLines`). */
fun countRuleLines(text: String?): Int = if (text.isNullOrEmpty()) 0 else ruleLinesOf(text).size

data class EditedLines(val added: List<String>, val removed: List<String>) {
    val isEmpty: Boolean get() = added.isEmpty() && removed.isEmpty()
}

private fun lineKey(line: String): String = line.replace(SPACES, " ").trim()

/**
 * What saving [next] over [current] adds and removes, line by line, compared without regard to
 * spacing (`editedLines`). A line moved without change is neither; a repeated line counts once per copy.
 */
fun editedLines(current: String, next: String): EditedLines {
    val before = ruleLinesOf(current)
    val after = ruleLinesOf(next)
    val left = HashMap<String, Int>()
    for (line in before) left.merge(lineKey(line), 1, Int::plus)
    val added = ArrayList<String>()
    for (line in after) {
        val k = lineKey(line)
        val n = left[k] ?: 0
        if (n > 0) left[k] = n - 1 else added += line.trim()
    }
    val right = HashMap<String, Int>()
    for (line in after) right.merge(lineKey(line), 1, Int::plus)
    val removed = ArrayList<String>()
    for (line in before) {
        val k = lineKey(line)
        val n = right[k] ?: 0
        if (n > 0) right[k] = n - 1 else removed += line.trim()
    }
    return EditedLines(added, removed)
}

/** A size in KB with one decimal, the way the limits are worded (`kilobytes`). */
fun kilobytes(bytes: Int): String = String.format(Locale.US, "%.1f KB", bytes / 1024.0)

/** UTF-8 bytes of [text], as the server counts a layer. */
fun utf8Size(text: String): Int {
    var n = 0
    var i = 0
    while (i < text.length) {
        val c = text[i]
        n += when {
            c.code < 0x80 -> 1
            c.code < 0x800 -> 2
            Character.isHighSurrogate(c) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1]) -> { i++; 4 }
            else -> 3
        }
        i++
    }
    return n
}

/** What the editor shows of its text, measured off the main thread once per change. */
data class LayerEditMeasure(val bytes: Int, val over: Boolean, val edited: EditedLines, val unchanged: Boolean)

/**
 * The editor's counter, diff and Save gate (`LayerEditor`), against the limit of a layer of [kind]
 * (4 KB, the project layer 16 KB). Text already past it may be shortened step by step; only a save
 * that grows it is refused.
 */
fun measureLayerEdit(accepted: String, text: String, kind: String = "self"): LayerEditMeasure {
    val bytes = utf8Size(text)
    val over = bytes > orgRulesLayerMaxBytes(kind) && bytes > utf8Size(accepted)
    return LayerEditMeasure(bytes, over, editedLines(accepted, text), text == accepted)
}

/** The size line under the editor: "1.2 KB of 4.0 KB" (16.0 KB for the project layer), with why it cannot be saved when too long. */
fun layerSizeLine(bytes: Int, over: Boolean, kind: String = "self"): String =
    "${kilobytes(bytes)} of ${kilobytes(orgRulesLayerMaxBytes(kind))}" + if (over) ": too long, shorten it to save" else ""

/** "2 agents and 1 child chat receive this layer." (`receiversLine`). */
fun receiversLine(r: OrgRulesReceivers): String {
    if (r.agents + r.childChats == 0) return "No chat receives this layer yet."
    val agents = "${r.agents} agent${if (r.agents == 1) "" else "s"}"
    val children = "${r.childChats} child chat${if (r.childChats == 1) "" else "s"}"
    return "$agents and $children receive this layer."
}

/** The editor's note under the text. */
fun layerSaveNote(scope: OrgRuleScope, receivers: OrgRulesReceivers): String =
    "Saving applies at once, without a card. ${receiversLine(receivers)} Each reads the new version at its next turn; nothing restarts." +
        if (scope.kind == "project") " The project's rules file is kept in step." else ""

/** One line of a layer as the chat reads it. A heading is shown but not numbered. */
data class RuleRow(val text: String, val heading: Boolean, val added: Boolean, val number: Int?)

/** A layer's rows with their numbers in the merged view: numbering runs across layers, so "line 7" is one line. */
data class RuleSection(val layer: OrgRulesLayerView, val rows: List<RuleRow>)

/** The lines of a layer in the order the chat reads them: approved text, then lines an AI added (`layerRows`). */
fun layerRows(layer: OrgRulesLayerView, firstNo: Int = 1): List<RuleRow> {
    val rows = ArrayList<RuleRow>()
    var no = firstNo
    for (line in layer.approved.split(LINE_BREAK)) {
        val t = line.trim()
        if (t.isEmpty()) continue
        val heading = HEADING.containsMatchIn(t)
        rows += RuleRow(t, heading, added = false, number = if (heading) null else no++)
    }
    for (line in layer.added) rows += RuleRow(line.trim(), heading = false, added = true, number = no++)
    return rows
}

/** Every layer's rows, numbered from 1 across layers in merge order (`MergedSections`). */
fun mergedSections(layers: List<OrgRulesLayerView>): List<RuleSection> {
    var next = 1
    return layers.map { layer ->
        val rows = layerRows(layer, next)
        next += rows.count { !it.heading }
        RuleSection(layer, rows)
    }
}

/** A heading's text without its marks. */
fun headingText(text: String): String = text.replaceFirst(Regex("^#+\\s*"), "")

/** The held change's title (`HeldChangeCard`). */
fun heldTitle(layer: OrgRulesLayerView): String {
    val removes = (layer.held?.removed?.size ?: 0) > 0
    return "A change to “${layer.label}” is waiting on you" + if (removes) ": it removes lines" else ""
}

/** The words for a history entry (`CHANGE_LABEL`). */
fun changeLabel(change: String): String = when (change) {
    "user_edit" -> "Edited by you"
    "ai_added" -> "Changed by an AI"
    "ai_proposed" -> "Change proposed by an AI"
    "approved" -> "Change approved"
    "declined" -> "Change kept out"
    "reverted" -> "Reverted"
    "imported" -> "Imported"
    else -> change.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/** Changes whose text was the rules in force once written (`WAS_IN_FORCE`); a proposal or a declined change never was. */
private val WAS_IN_FORCE = setOf("user_edit", "ai_added", "approved", "reverted", "imported")

/**
 * Whether a history entry offers Restore (`LayerHistory`): it was once the rules in force and differs
 * from [current], the rules in force now. Restoring saves its text again as the user's own edit: how a
 * change an AI made (in force at once) is undone.
 */
fun canRestore(entry: OrgRulesHistoryEntry, current: String?): Boolean =
    current != null && entry.change in WAS_IN_FORCE && entry.text.trim() != current.trim()

/** `user`, `ppm` or the AI that wrote the line, in words. */
fun actorName(actor: String): String = when (actor) {
    "user" -> "you"
    "ppm" -> "PPM"
    else -> actor
}

/** `12:18` today, else `3 Nov 12:18` (`shortTime`). */
fun shortTime(at: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(at).atZone(zone)
    val time = day.format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
    val sameDay = Instant.ofEpochMilli(now).atZone(zone).toLocalDate() == day.toLocalDate()
    return if (sameDay) time else "${day.format(DateTimeFormatter.ofPattern("d MMM", Locale.US))} $time"
}

/** The newest change across [layers], for the footer. */
fun lastChangeOf(layers: List<OrgRulesLayerView>): OrgRulesLastChange? = layers.mapNotNull { it.lastChange }.maxByOrNull { it.at }

/** The layer History shows: the focused one, else the project's (the layer most often asked about), else the first. */
fun historyScopeOf(selected: OrgRuleScope?, layers: List<OrgRulesLayerView>): OrgRuleScope? =
    selected ?: layers.firstOrNull { it.scope.kind == "project" }?.scope ?: layers.firstOrNull()?.scope

// ---- What the Rules tab is asked to show (`open-org-rules.ts`) ----

/** A chat ([sessionId], the merged rules it receives), else a project by name, and optionally the layer to open on. */
data class OrgRulesRequest(
    val sessionId: String? = null,
    val project: String? = null,
    val layer: OrgRuleScope? = null,
    /** Moves with every open, so a screen already showing the same thing starts over. */
    val requestedAt: Long? = null,
) {
    /** The tab's metadata; the keys not named are cleared (written as null). */
    fun toMetadata(): List<Pair<String, JsonElement?>> = listOf(
        "sessionId" to sessionId?.let(::JsonPrimitive),
        "project" to project?.let(::JsonPrimitive),
        "layer" to layer?.let { l -> buildJsonObject { put("kind", l.kind); put("id", l.id) } },
        "orgRulesRequest" to requestedAt?.let(::JsonPrimitive),
    )

    fun toMetadataObject(): JsonObject = JsonObject(toMetadata().mapNotNull { (k, v) -> v?.let { k to it } }.toMap())

    /** Whether the request names anything to show. */
    val names: Boolean get() = !sessionId.isNullOrEmpty() || !project.isNullOrEmpty() || layer != null
}

private fun JsonElement?.stringValue(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

/** What the tab's metadata names, read back out of it (`orgRulesRequestOf`); anything that is not a layer is ignored. */
fun orgRulesRequestOf(metadata: JsonObject?): OrgRulesRequest {
    val layer = metadata?.get("layer") as? JsonObject
    val kind = layer?.get("kind").stringValue()
    val id = layer?.get("id").stringValue()
    return OrgRulesRequest(
        sessionId = metadata?.get("sessionId").stringValue(),
        project = metadata?.get("project").stringValue(),
        layer = if (kind != null && id != null) OrgRuleScope(kind, id) else null,
        requestedAt = (metadata?.get("orgRulesRequest") as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull,
    )
}

/**
 * Which view a request reads: with no chat or project named, a layer request (the Assistant root's
 * global layer) still has to be shown inside some view, so the screen falls back to [fallbackProject].
 */
fun mergedQueryOf(request: OrgRulesRequest, fallbackProject: String?): Pair<String?, String?>? = when {
    !request.sessionId.isNullOrEmpty() -> request.sessionId to null
    !request.project.isNullOrEmpty() -> null to request.project
    !fallbackProject.isNullOrEmpty() -> null to fallbackProject
    else -> null
}
