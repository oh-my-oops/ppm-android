package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.learning
import dev.ohmyoops.ppm.app.ui.FormTextArea
import dev.ohmyoops.ppm.app.ui.learning.LearnButton
import dev.ohmyoops.ppm.app.ui.learning.RoomPicker
import dev.ohmyoops.ppm.client.archiveLesson
import dev.ohmyoops.ppm.client.dailyLessonsReviewEach
import dev.ohmyoops.ppm.client.dailyLessonsSaveAll
import dev.ohmyoops.ppm.client.keepLesson
import dev.ohmyoops.ppm.client.learnRoomOrNull
import dev.ohmyoops.ppm.client.lockLesson
import dev.ohmyoops.ppm.client.rejectLesson
import dev.ohmyoops.ppm.client.retireLesson
import dev.ohmyoops.ppm.client.saveLesson
import dev.ohmyoops.ppm.client.undoLearnChange
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.LessonRoom
import dev.ohmyoops.ppm.state.LESSON_TARGET_LABEL
import dev.ohmyoops.ppm.state.lessonTargetLabel

/*
 * The lesson cards (ppm/154, kind `lesson`): "PPM learned something" (`lesson-card.tsx`), the
 * retire card "Lesson check" (`retire-card.tsx`) and "Lessons today" (`daily-lessons-card.tsx`).
 * The `assistant:card` event that follows a press brings the answered card.
 */

/** One kind, three cards: the day's card, a retire check, else a proposed lesson. */
@Composable
fun LessonKindCard(model: AppModel, card: AssistantCard) {
    when {
        card.payload.daily != null -> DailyLessonsCard(model, card)
        card.payload.retire != null -> RetireCard(model, card)
        else -> LessonCard(model, card)
    }
}

@Composable
private fun Field(label: String, text: String) {
    val tokens = LocalPpmTokens.current
    BasicText(
        buildAnnotatedString {
            withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.Medium)) { append("$label: ") }
            append(text)
        },
        style = ppmText(14f).copy(color = tokens.text2.color),
    )
}

@Composable
private fun Title(card: AssistantCard) {
    BasicText(card.title, style = ppmText(15f, FontWeight.SemiBold).copy(color = LocalPpmTokens.current.text.color))
}

@Composable
private fun Note(text: String, tag: String? = null) {
    BasicText(text, if (tag != null) Modifier.testTag(tag) else Modifier, style = ppmText(12f).copy(color = LocalPpmTokens.current.text3.color))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LessonCard(model: AppModel, card: AssistantCard) {
    val learn = card.payload.learn ?: return
    val itemId = card.payload.learnItem ?: return
    val tokens = LocalPpmTokens.current
    val action = rememberCardAction()
    val open = card.status == "open"
    val blocked = learn.blocked
    var target by remember(card.id) { mutableStateOf(learn.target) }
    var editing by remember(card.id) { mutableStateOf(false) }
    val text = rememberTextFieldState(learn.lesson)
    var retire by remember(card.id, target) { mutableStateOf<String?>(null) }
    // A fix takes the place of the lesson it corrects, and a skill patch adds nothing to count.
    val needsRoom = open && learn.status == "proposed" && learn.replaces == null && learn.patchOld == null
    var room by remember(card.id, target) { mutableStateOf<LessonRoom?>(null) }
    val api = model.api
    LaunchedEffect(card.id, target, needsRoom, api) { room = if (needsRoom && api != null) api.learnRoomOrNull(itemId, target) else null }
    val trimmed = text.text.toString().trim()
    val edited = trimmed != learn.lesson.trim()
    val needsPick = room?.full == true && retire == null
    CardShell(
        model, card,
        if (blocked) CardLook("Lesson blocked", ProductIcon.ShieldAlert, CardTone.FAIL) else CardLook("PPM learned something", ProductIcon.Lightbulb, CardTone.NEED),
        error = action.error,
        actions = if (open && !blocked) {
            {
                CardButton(
                    "Save",
                    {
                        action.run {
                            val a = model.api ?: return@run null
                            a.saveLesson(itemId, target, if (edited) trimmed else null, if (room?.full == true) retire else null)
                            null
                        }
                    },
                    Modifier.testTag("lesson-card-save"),
                    icon = ProductIcon.Save, variant = CardButtonVariant.PRIMARY,
                    enabled = !action.busy && trimmed.isNotEmpty() && !needsPick,
                )
                CardButton(if (editing) "Done editing" else "Edit", { editing = !editing }, icon = ProductIcon.Pencil, enabled = !action.busy)
            }
        } else {
            null
        },
        secondary = if (open) {
            {
                CardButton(
                    if (blocked) "Dismiss" else "Not useful",
                    { action.run { model.api?.rejectLesson(itemId); null } },
                    icon = ProductIcon.X, variant = CardButtonVariant.GHOST, enabled = !action.busy, secondary = true,
                )
            }
        } else {
            null
        },
    ) {
        Title(card)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Field("When", learn.cue)
            if (editing && open) {
                BasicText("Lesson", style = ppmText(14f, FontWeight.Medium).copy(color = tokens.text.color))
                FormTextArea(text, "", Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("lesson-card-text"))
            } else {
                Field("Lesson", text.text.toString())
            }
            learn.replacesLesson?.let { Field("Replaces", it) }
            learn.skill?.let { Field("Skill", it) }
            learn.patchOld?.let { Field("In the skill, replaces", it) }
            Field("Evidence", learn.evidence)
            Field("Confidence", learn.confidence)
            if (blocked) {
                BasicText(
                    "Blocked: " + learn.lint.orEmpty().joinToString("; ") { it.reason },
                    Modifier.testTag("lesson-card-blocked"),
                    style = ppmText(14f).copy(color = tokens.error.color),
                )
            }
        }
        if (open && !blocked) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                BasicText("Keep it in:", style = ppmText(14f).copy(color = tokens.text3.color))
                for (t in learn.targets) {
                    val on = target == t
                    val shape = RoundedCornerShape(50)
                    BasicText(
                        if (t == "skill" && learn.skill != null) "Skill: " + learn.skill else LESSON_TARGET_LABEL[t] ?: t,
                        Modifier.heightIn(min = if (LocalPpmMobile.current) 32.dp else 0.dp).clip(shape)
                            .border(1.dp, if (on) tokens.accent.color else tokens.border.color, shape)
                            .background(if (on) tokens.accentWash.color else Color.Transparent)
                            .ppmClickable(shape = shape, onClickLabel = t) { if (!action.busy) target = t }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("lesson-card-target-$t"),
                        style = ppmText(12f).copy(color = if (on) tokens.accent.color else tokens.text2.color),
                    )
                }
            }
            room?.let { RoomPicker(it, retire, action.busy) { id -> retire = id } }
            if (target == "agent_rules" || target == "project_rules") {
                Note("Saving opens a rules change for you to approve; it is not in force until then.")
            }
            if (target == "skill") {
                Note(
                    (if (learn.patchOld != null) "Saving changes that sentence in the skill's SKILL.md." else "Saving adds it to the skill's references/ppm-lessons.md.") +
                        " Remove in Learning undoes it.",
                    "lesson-card-skill-note",
                )
            }
        }
    }
}

@Composable
private fun RetireCard(model: AppModel, card: AssistantCard) {
    val retire = card.payload.retire ?: return
    val itemId = card.payload.learnItem ?: return
    val tokens = LocalPpmTokens.current
    val action = rememberCardAction()
    val open = card.status == "open"
    CardShell(
        model, card, CardLook("Lesson check", ProductIcon.Gauge, CardTone.NEED),
        error = action.error,
        actions = if (open) {
            {
                CardButton("Remove", { action.run { model.api?.retireLesson(itemId); null } }, icon = ProductIcon.Trash2, variant = CardButtonVariant.PRIMARY, enabled = !action.busy)
                CardButton("Keep", { action.run { model.api?.keepLesson(itemId); null } }, icon = ProductIcon.Check, enabled = !action.busy)
            }
        } else {
            null
        },
        secondary = if (open) {
            { CardButton("Lock", { action.run { model.api?.lockLesson(itemId, true); null } }, icon = ProductIcon.Lock, variant = CardButtonVariant.GHOST, enabled = !action.busy, secondary = true) }
        } else {
            null
        },
    ) {
        Title(card)
        BasicText("“" + retire.lesson.orEmpty() + "”", Modifier.testTag("retire-lesson"), style = ppmText(14f).copy(color = tokens.text.color))
        BasicText(retire.line, style = ppmText(12f).copy(color = tokens.text2.color))
        Note(
            "Kept in " + (LESSON_TARGET_LABEL[retire.target] ?: retire.target).lowercase() +
                ". Remove takes it out the way Learning → Remove does; Lock keeps it and stops these checks.",
        )
    }
}

@Composable
private fun DailyLessonsCard(model: AppModel, card: AssistantCard) {
    val daily = card.payload.daily ?: return
    val tokens = LocalPpmTokens.current
    val action = rememberCardAction()
    var rowBusy by remember(card.id) { mutableStateOf<String?>(null) }
    val open = card.status == "open"
    val learning = model.learning
    fun say(call: suspend (dev.ohmyoops.ppm.client.ApiClient) -> String) = action.run {
        val a = model.api ?: return@run null
        learning.success(call(a))
        null
    }
    fun row(key: String, done: String, call: suspend (dev.ohmyoops.ppm.client.ApiClient) -> Any?) {
        rowBusy = key
        learning.run("That did not work.", call, always = { rowBusy = null }) { learning.success(done) }
    }
    CardShell(
        model, card, CardLook("Lessons today", ProductIcon.Lightbulb, if (daily.waitingCount > 0) CardTone.NEED else CardTone.INFO),
        error = action.error,
        actions = if (open && daily.waitingCount > 0) {
            {
                if (daily.saveable > 0) {
                    CardButton("Save all", { say { it.dailyLessonsSaveAll() } }, icon = ProductIcon.Save, variant = CardButtonVariant.PRIMARY, enabled = !action.busy)
                }
                CardButton("Review each", { say { it.dailyLessonsReviewEach() } }, icon = ProductIcon.ListChecks, enabled = !action.busy)
            }
        } else {
            null
        },
    ) {
        Title(card)
        if (daily.waiting.isNotEmpty()) {
            Column(Modifier.testTag("daily-waiting"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (w in daily.waiting) {
                    Column {
                        BasicText(w.lesson.orEmpty(), style = ppmText(14f).copy(color = tokens.text.color))
                        Note(
                            w.project + " · " +
                                (if (w.status == "blocked") "blocked: only Review each can dismiss it" else "to " + lessonTargetLabel(w.target, w.skill).lowercase()) +
                                (w.cue?.let { " · when $it" } ?: ""),
                        )
                    }
                }
                if (daily.waitingCount > daily.waiting.size) Note("…and ${daily.waitingCount - daily.waiting.size} more")
            }
        }
        if (daily.autoSaved.isNotEmpty()) {
            Column(Modifier.testTag("daily-auto"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText("PPM saved on its own today", style = ppmText(12f, FontWeight.Medium).copy(color = tokens.text2.color))
                for (a in daily.autoSaved) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PpmIcon(ProductIcon.CheckCircle2, 14.dp, tokens.success.color, Modifier.padding(top = 2.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(a.lesson, style = ppmText(14f).copy(color = tokens.text.color))
                            Note(a.project + " · " + lessonTargetLabel(a.place))
                        }
                        if (a.canUndo) {
                            LearnButton("Undo", Modifier.testTag("daily-undo"), enabled = rowBusy != "u" + a.ledgerId) {
                                row("u" + a.ledgerId, "Undone.") { it.undoLearnChange(a.ledgerId) }
                            }
                        }
                    }
                }
            }
        }
        if (daily.unused.isNotEmpty()) {
            Column(Modifier.testTag("daily-unused"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText("Nobody used these for 30 days", style = ppmText(12f, FontWeight.Medium).copy(color = tokens.text2.color))
                for (u in daily.unused) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            BasicText(u.lesson.orEmpty(), style = ppmText(14f).copy(color = tokens.text.color))
                            Note(u.project + " · " + lessonTargetLabel(u.target, u.skill))
                        }
                        LearnButton("Archive", Modifier.testTag("daily-archive"), enabled = rowBusy != "a" + u.id) {
                            row("a" + u.id, "Archived. Undo in Learning → Changes.") { it.archiveLesson(u.id) }
                        }
                    }
                }
                if (daily.unusedCount > daily.unused.size) Note("…and ${daily.unusedCount - daily.unused.size} more in Learning")
            }
        }
    }
}
