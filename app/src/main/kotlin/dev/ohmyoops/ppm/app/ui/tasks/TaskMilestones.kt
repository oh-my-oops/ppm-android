package dev.ohmyoops.ppm.app.ui.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.protocol.TaskDueAt
import dev.ohmyoops.ppm.protocol.TaskWakeWarning
import dev.ohmyoops.ppm.app.ui.FormInput
import dev.ohmyoops.ppm.state.tasks.MilestoneLimits
import dev.ohmyoops.ppm.state.tasks.dueTimeLabel
import dev.ohmyoops.ppm.state.tasks.milestoneAddedPatch
import dev.ohmyoops.ppm.state.tasks.milestoneInputError
import dev.ohmyoops.ppm.state.tasks.milestoneRemovedPatch
import dev.ohmyoops.ppm.state.tasks.milestoneWakeText
import dev.ohmyoops.ppm.state.tasks.milestoneWakes
import java.time.ZoneId

/** Times along the way that wake the working chat (`task-milestones-card.tsx`); nothing on a server without them. */
@Composable
internal fun TaskMilestonesCard(p: TaskPagePieces) {
    val tokens = LocalPpmTokens.current
    val task = p.task
    val list = task.milestones ?: return
    val device = ZoneId.systemDefault()
    var adding by remember(task.id) { mutableStateOf(false) }
    var busy by remember(task.id) { mutableStateOf(false) }
    var error by remember(task.id) { mutableStateOf<String?>(null) }
    var at by remember(task.id) { mutableStateOf<String?>(null) }
    var zone by remember(task.id) { mutableStateOf(device.id) }
    val label = rememberTextFieldState()
    fun close() {
        adding = false
        error = null
        at = null
        label.edit { replace(0, length, "") }
    }
    TaskSection("Milestones", count = "${list.size}", tag = "task-card-milestones", aside = {
        if (!adding && list.size < MilestoneLimits.COUNT) {
            LinkButton("Add", icon = ProductIcon.Plus, modifier = Modifier.testTag("task-milestone-add")) { adding = true }
        }
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (list.isEmpty() && !adding) {
                T("No milestones. Add a time along the way and the chat working on the task is woken at it.", 13f, tokens.text3.color, maxLines = 4)
            }
            val now = System.currentTimeMillis()
            for (m in list) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val wakes = milestoneWakes(m, now)
                    PpmIcon(if (wakes) ProductIcon.Bell else ProductIcon.BellOff, 14.dp, if (wakes) tokens.accent.color else tokens.text3.color)
                    Column(Modifier.weight(1f)) {
                        T(m.label, 13f, tokens.text.color, weight = FontWeight.Medium, maxLines = 3)
                        T(
                            dueTimeLabel(TaskDueAt(m.at, m.timezone, m.atMs), device) + " \u00b7 " + milestoneWakeText(m, now),
                            12f, tokens.text3.color, maxLines = 3,
                        )
                    }
                    IconBtn(ProductIcon.X, "Remove ${m.label}", size = 28.dp) {
                        p.actions.patch(task, milestoneRemovedPatch(list, m.id)) {}
                    }
                }
            }
            if (adding) {
                FormInput(label, "Name (e.g. Draft to Jim)", Modifier.fillMaxWidth().testTag("task-milestone-label"), height = 32.dp)
                ZonedTimeInput(
                    at, zone, "Milestone time", "task-milestone-time",
                    onPick = { at = it; error = null },
                    onClear = { at = null },
                    onZone = { zone = it },
                )
                error?.let { T(it, 12f, tokens.error.color, modifier = Modifier.testTag("task-milestone-error"), maxLines = 4) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                    LinkButton("Cancel", color = tokens.text2.color) { close() }
                    PillButton(
                        "Add",
                        enabled = !busy && label.text.isNotBlank() && at != null,
                        modifier = Modifier.testTag("task-milestone-submit"),
                    ) {
                        val time = at ?: return@PillButton
                        val name = label.text.toString().trim()
                        error = milestoneInputError(name, time, zone, list.size)
                        if (error != null) return@PillButton
                        busy = true
                        p.actions.patch(task, milestoneAddedPatch(list, name, time, zone)) { saved ->
                            busy = false
                            if (saved) close()
                        }
                    }
                }
            }
        }
    }
}

/** Times that were set but will wake nobody; nothing when the server reports none. */
@Composable
internal fun TaskWakeWarnings(warnings: List<TaskWakeWarning>) {
    if (warnings.isEmpty()) return
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .border(1.dp, tokens.warning.color.copy(alpha = 0.45f), shape)
            .background(tokens.warning.color.copy(alpha = 0.1f))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("task-wake-warnings"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        PpmIcon(ProductIcon.TriangleAlert, 16.dp, tokens.warning.color)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            T(
                if (warnings.size == 1) "Nothing will wake a chat for this time" else "Nothing will wake a chat for these times",
                13f, tokens.text.color, weight = FontWeight.SemiBold, maxLines = 3,
            )
            for (w in warnings) T(w.message, 12f, tokens.text2.color, maxLines = 6)
        }
    }
}
