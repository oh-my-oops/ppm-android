package dev.ohmyoops.ppm.app.ui.learning

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.learning
import dev.ohmyoops.ppm.app.ui.FormInput
import dev.ohmyoops.ppm.app.ui.InputKind
import dev.ohmyoops.ppm.app.ui.PpmSwitch
import dev.ohmyoops.ppm.app.ui.SelectField
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.client.learnRoomOrNull
import dev.ohmyoops.ppm.client.lockLesson
import dev.ohmyoops.ppm.client.measureLessonEffects
import dev.ohmyoops.ppm.client.putLearnSettings
import dev.ohmyoops.ppm.client.rejectLesson
import dev.ohmyoops.ppm.client.restoreLesson
import dev.ohmyoops.ppm.client.retireLesson
import dev.ohmyoops.ppm.client.saveLesson
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.protocol.LearnItem
import dev.ohmyoops.ppm.protocol.LearnItemsView
import dev.ohmyoops.ppm.protocol.LessonRoom
import dev.ohmyoops.ppm.state.LESSON_TARGET_LABEL
import dev.ohmyoops.ppm.state.isHeld
import dev.ohmyoops.ppm.state.lessonTargetLabel
import dev.ohmyoops.ppm.state.proposalTargets
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import java.util.Locale

/*
 * Learning's lesson tabs (`learning-lessons.tsx`, `lesson-room.tsx`): Proposals (Save, Not useful,
 * Dismiss, held rules changes), Learned (effect lines, Lock, Remove, Restore, Measure now) and
 * Settings; and the pick of a lesson to retire when the place a lesson would go is full.
 */

@Composable
internal fun LessonText(item: LearnItem, showProject: Boolean, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    Column(modifier) {
        T(item.lesson ?: "(text forgotten)", 13f, tokens.text.color, maxLines = 20)
        T("When: " + (item.cue ?: "—"), 12f, tokens.text2.color, maxLines = 6)
        item.replacesLesson?.let { T("Replaces: $it", 12f, tokens.text2.color, maxLines = 6) }
        item.patchOld?.let { T("In the ${item.skill} skill, replaces: $it", 12f, tokens.text2.color, maxLines = 6) }
        item.evidence?.let { T("Evidence: $it", 12f, tokens.text3.color, maxLines = 6) }
        if (showProject) T(item.project, 11f, tokens.text3.color)
    }
}

/** A row's busy id while a press is on its way, so its buttons are dead until it answers. */
private class Busy {
    var id by mutableStateOf<String?>(null)
}

private fun AppModel.act(busy: Busy, id: String, call: suspend (dev.ohmyoops.ppm.client.ApiClient) -> Any?, load: () -> Unit) {
    busy.id = id
    learning.run("That did not work.", call, always = { busy.id = null }) { load() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProposalsList(model: AppModel, items: List<LearnItem>, showProject: Boolean, phone: Boolean, load: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val busy = remember { Busy() }
    val targets = remember { mutableStateMapOf<String, String>() }
    if (items.isEmpty()) {
        EmptyNote(ProductIcon.Lightbulb, "No lessons waiting. With Learn from rough runs on, PPM proposes one after a run goes badly.")
        return
    }
    for (it in items) {
        val held = isHeld(it)
        val blocked = it.status == "blocked"
        val target = targets[it.id] ?: it.target
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (phone) 12.dp else 10.dp)
                .testTag("learning-proposal-" + if (held) "held" else it.status),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PpmIcon(
                    if (blocked) ProductIcon.ShieldAlert else ProductIcon.Lightbulb,
                    14.dp,
                    if (blocked) tokens.error.color else tokens.warning.color,
                    Modifier.padding(top = 2.dp),
                )
                LessonText(it, showProject, Modifier.weight(1f))
            }
            val inset = Modifier.padding(start = 22.dp)
            if (blocked) T("Blocked: " + it.lint.orEmpty().joinToString("; ") { h -> h.reason }, 12f, tokens.error.color, inset, maxLines = 6)
            if (held) {
                T(
                    "Saved to " + (LESSON_TARGET_LABEL[it.target] ?: it.target).lowercase() + ": waiting for you to approve the rules change.",
                    12f, tokens.text3.color, inset, maxLines = 4,
                )
            } else {
                FlowRow(inset, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                    if (!blocked) {
                        SelectField(
                            value = target,
                            options = proposalTargets(it).map { t -> SelectOption(t, lessonTargetLabel(t, it.skill)) },
                            onValueChange = { v -> targets[it.id] = v },
                            modifier = Modifier.width(170.dp).testTag("learning-keep-in"),
                            height = if (phone) 36.dp else 26.dp,
                        )
                        ProposalSave(model, it, target, busy.id == it.id) { id, call -> model.act(busy, id, call, load) }
                    }
                    LearnButton(if (blocked) "Dismiss" else "Not useful", enabled = busy.id != it.id) {
                        model.act(busy, it.id, { api -> api.rejectLesson(it.id) }, load)
                    }
                }
            }
        }
        RowDivider()
    }
}

/** Save; when the place is full it first asks which lesson in force to retire. A fix never needs room. */
@Composable
private fun ProposalSave(model: AppModel, item: LearnItem, target: String, busy: Boolean, act: (String, suspend (dev.ohmyoops.ppm.client.ApiClient) -> Any?) -> Unit) {
    val needsRoom = item.replaces == null && item.patchOld == null
    var room by remember(item.id, target) { mutableStateOf<LessonRoom?>(null) }
    var retire by remember(item.id, target) { mutableStateOf<String?>(null) }
    val api = model.api
    LaunchedEffect(item.id, target, needsRoom, api) {
        room = if (needsRoom && api != null) api.learnRoomOrNull(item.id, target) else null
    }
    val full = room?.full == true
    LearnButton("Save", Modifier.testTag("learning-save"), primary = true, enabled = !busy && !(full && retire == null)) {
        act(item.id) { a -> a.saveLesson(item.id, target, retire = if (full) retire else null) }
    }
    room?.takeIf { it.full }?.let { RoomPicker(it, retire, busy) { id -> retire = id } }
}

/** `RoomPicker`: tick a lesson in force to remove so this one fits; locked ones are not offered. */
@Composable
internal fun RoomPicker(room: LessonRoom, value: String?, disabled: Boolean, onChange: (String) -> Unit) {
    if (!room.full) return
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    val choices = room.inForce.filter { !it.locked }
    Column(
        Modifier.fillMaxWidth().clip(shape).border(1.dp, tokens.warning.opacity(0.4).color, shape)
            .background(tokens.warning.opacity(0.05).color).padding(8.dp).testTag("lesson-room-picker"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        T("PPM already keeps ${room.cap} learned ${room.what} here. Tick one to remove so this one fits.", 12f, tokens.text.color, maxLines = 4)
        if (choices.isEmpty()) T("Every one is locked. Unlock one in Learning first.", 12f, tokens.text3.color, maxLines = 3)
        for (i in choices) {
            val on = value == i.id
            Row(
                Modifier.fillMaxWidth().heightIn(min = if (LocalPpmMobile.current) 44.dp else 0.dp).clip(RoundedCornerShape(4.dp))
                    .background(if (on) tokens.panel2.color else Color.Transparent)
                    .then(if (disabled) Modifier else Modifier.ppmClickable(onClickLabel = i.lesson ?: i.id) { onChange(i.id) })
                    .padding(4.dp)
                    .testTag("lesson-room-choice-" + i.id),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    Modifier.padding(top = 2.dp).size(14.dp).clip(CircleShape).border(1.5.dp, if (on) tokens.accent.color else tokens.text3.color, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { if (on) Box(Modifier.size(7.dp).clip(CircleShape).background(tokens.accent.color)) }
                Column(Modifier.weight(1f)) {
                    T(i.lesson.orEmpty(), 12f, tokens.text.color, maxLines = 6)
                    T(i.effect?.line ?: "Not measured yet", 12f, tokens.text3.color, maxLines = 3)
                }
            }
        }
    }
}

@Composable
internal fun TargetChip(target: String, skill: String?) {
    val tokens = LocalPpmTokens.current
    Box(Modifier.padding(top = 2.dp).clip(RoundedCornerShape(50)).background(tokens.panel2.color).padding(horizontal = 6.dp, vertical = 2.dp)) {
        T(lessonTargetLabel(target, skill), 10.5f, tokens.text2.color)
    }
}

@Composable
internal fun LearnedList(model: AppModel, items: List<LearnItem>, removed: List<LearnItem>, showProject: Boolean, phone: Boolean, load: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val busy = remember { Busy() }
    var measuring by remember { mutableStateOf(false) }
    if (items.isEmpty() && removed.isEmpty()) {
        Centered("Nothing learned yet. A lesson you Save shows here, with Remove.", tokens.text3.color)
        return
    }
    if (items.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Each lesson is compared with the runs before it, once a day. No tokens.", 11f, tokens.text3.color, Modifier.weight(1f), maxLines = 3)
            LearnButton("Measure now", Modifier.testTag("learning-measure"), enabled = !measuring) {
                measuring = true
                model.learning.run("Could not measure the lessons.", { it.measureLessonEffects() }, always = { measuring = false }) { (measured, cards) ->
                    model.learning.success(if (cards > 0) "Measured $measured lessons; $cards to check." else "Measured $measured lessons.")
                    load()
                }
            }
        }
        RowDivider()
    }
    @Composable
    fun row(it: LearnItem, inForce: Boolean) {
        Row(
            Modifier.fillMaxWidth().alpha(if (inForce) 1f else 0.7f).padding(horizontal = 12.dp, vertical = if (phone) 12.dp else 10.dp)
                .testTag(if (inForce) "learning-learned" else "learning-removed"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TargetChip(it.target, it.skill)
            Column(Modifier.weight(1f)) {
                LessonText(it, showProject)
                if (inForce) {
                    val verdict = it.effect?.verdict
                    T(
                        it.effect?.line ?: "Not measured yet: PPM measures lessons once a day.",
                        11.5f,
                        when (verdict) {
                            "hurt" -> tokens.error.color
                            "helped" -> tokens.success.color
                            else -> tokens.text3.color
                        },
                        Modifier.padding(top = 2.dp).testTag("learning-effect-" + (verdict ?: "none")),
                        maxLines = 4,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (inForce) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        PpmIcon(ProductIcon.Lock, 12.dp, tokens.text3.color)
                        T("Lock", 11f, tokens.text3.color)
                        Box(Modifier.testTag("learning-lock-" + it.id)) {
                            PpmSwitch(it.locked, { on -> model.act(busy, it.id, { api -> api.lockLesson(it.id, on) }, load) }, enabled = busy.id != it.id)
                        }
                    }
                    LearnButton("Remove", Modifier.testTag("learning-remove-" + it.id), enabled = busy.id != it.id && !it.locked) {
                        model.act(busy, it.id, { api -> api.retireLesson(it.id) }, load)
                    }
                } else {
                    LearnButton("Restore", Modifier.testTag("learning-restore-" + it.id), enabled = busy.id != it.id && it.lesson != null) {
                        model.act(busy, it.id, { api -> api.restoreLesson(it.id) }, load)
                    }
                }
            }
        }
        RowDivider()
    }
    for (it in items) row(it, true)
    if (removed.isNotEmpty()) SectionHeader("Removed · ${removed.size}")
    for (it in removed) row(it, false)
}

/** The reviewer's switches, the daily cap and today's spend (`LearningSettings`). */
@Composable
internal fun LearningSettings(model: AppModel, view: LearnItemsView, load: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val s = view.settings
    fun put(key: String, value: JsonElement) =
        model.learning.run("Could not save the setting.", { it.putLearnSettings(mapOf(key to value)) }) { load() }
    Column(Modifier.fillMaxWidth().padding(12.dp).testTag("learning-settings"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        @Composable
        fun switch(title: String, body: String, key: String, on: Boolean) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    T(title, 13f, tokens.text.color)
                    T(body, 12f, tokens.text2.color, maxLines = 8)
                }
                Box(Modifier.testTag("learning-$key-switch")) { PpmSwitch(on, { v -> put(key, JsonPrimitive(v)) }) }
            }
        }
        switch(
            "Learn from rough runs",
            "Once a chat is quiet after a run went badly, one Claude Haiku call proposes a lesson. Nothing is kept until you Save it.",
            "reflector", s.reflector,
        )
        switch(
            "Effect lines and retire cards",
            "Once a day each saved lesson is compared with the runs before it (no tokens). A lesson that seems to hurt, or is never used, gets a card asking you to remove it.",
            "effects", s.effects,
        )
        switch(
            "One \"Lessons today\" card",
            "Lessons the reviewer proposes on its own wait on one card a day, with Save all and Review each, instead of a card each. No tokens.",
            "daily_card", s.dailyCard,
        )
        switch(
            "Save sure lessons without asking",
            "Only a new lesson with high confidence, after you corrected a run or a spec check judged it, kept in project memory (every chat of the project reads it), an agent's own rules or a skill's lessons file (a file in your repository, usually tracked by git) — never the project's rules. Each shows on the day's card with Undo.",
            "auto_save", s.autoSave,
        )
        switch(
            "Offer unused lessons for archive",
            "A memory or skill lesson no run used for 30 days is listed on Learned with Archive. No tokens.",
            "archive_offers", s.archiveOffers,
        )
        switch(
            "Archive unused lessons automatically",
            "Once a day, archive them without asking (never on the first start after an update). Each one can be undone in Changes.",
            "auto_archive", s.autoArchive,
        )
        val cap = rememberTextFieldState(capText(s.dailyUsd))
        LaunchedEffect(s.dailyUsd) { cap.setTextAndPlaceCursorAtEnd(capText(s.dailyUsd)) }
        fun commit() {
            val n = cap.text.toString().toDoubleOrNull() ?: return
            if (n.isFinite() && n != s.dailyUsd) put("daily_usd", JsonPrimitive(n))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            T("Daily cap (USD)", 13f, tokens.text.color, Modifier.weight(1f))
            FormInput(
                cap, "", Modifier.width(80.dp).testTag("learning-cap"), kind = InputKind.Decimal,
                height = if (LocalPpmMobile.current) 40.dp else 28.dp,
                onFocusChanged = { focused -> if (!focused) commit() },
                onSubmit = { commit() },
            )
        }
        T(
            "Today: $" + money(view.spend.usd) + " of $" + money(view.spend.capUsd) + ", ${view.spend.calls} of ${view.spend.maxCalls} reviews. Model: ${s.model}.",
            12f, tokens.text2.color, Modifier.testTag("learning-spend"), maxLines = 3,
        )
    }
}

private fun money(v: Double) = String.format(Locale.US, "%.2f", v)

/** `String(n)` as JavaScript writes it: no `.0` on a whole number. */
private fun capText(v: Double): String = if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()
