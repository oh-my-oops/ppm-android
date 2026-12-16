package dev.ohmyoops.ppm.app.ui.learning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.learning
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.client.sessionLessons
import dev.ohmyoops.ppm.client.undoLearnChange
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.protocol.RunOutcome
import dev.ohmyoops.ppm.protocol.SessionLessons
import dev.ohmyoops.ppm.protocol.TurnStop
import dev.ohmyoops.ppm.protocol.isAssistantProject
import dev.ohmyoops.ppm.state.describeRunOutcome
import dev.ohmyoops.ppm.state.sessionLessonsText
import dev.ohmyoops.ppm.state.showsRunLine
import dev.ohmyoops.ppm.state.stopCoversRun
import kotlinx.coroutines.CancellationException

/*
 * The two quiet lines under a chat (ppm/154, `run-outcome-line.tsx`, `lessons-line.tsx`): how the
 * last turn went when the scorecard graded it rough or failed ("Runs" opens Learning on the
 * project), and what PPM suggested or learned from this chat ("Review" or "Undo"). Neither shows in
 * a PPM Assistant chat, nor while a turn runs.
 */

private class LessonsHolder {
    var lessons by mutableStateOf<SessionLessons?>(null)
    var reload by mutableIntStateOf(0)
}

/** What the lines show for one chat; [shown] tells the footer whether anything sits above it. */
class ChatLearning internal constructor(val run: RunOutcome?, val lessons: SessionLessons?, val lessonsText: String?, val reload: () -> Unit) {
    val shown: Boolean get() = run != null || lessonsText != null
}

@Composable
fun rememberChatLearning(model: AppModel, sessionId: String?, project: String, idle: Boolean, outcome: RunOutcome?, stop: TurnStop?): ChatLearning {
    val holder = remember(sessionId) { LessonsHolder() }
    val learning = model.learning
    LaunchedEffect(model.events) { learning.bindEvents(model.events) }
    val assistant = isAssistantProject(project)
    val api = model.api
    LaunchedEffect(holder, api, sessionId, assistant, learning.changes, holder.reload) {
        if (assistant || sessionId == null || api == null) {
            holder.lessons = null
            return@LaunchedEffect
        }
        holder.lessons = try {
            api.sessionLessons(sessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }
    return ChatLearning(
        run = outcome.takeIf { !assistant && idle && !stopCoversRun(stop, it) && showsRunLine(it) },
        lessons = holder.lessons,
        lessonsText = if (!assistant && idle) sessionLessonsText(holder.lessons) else null,
        reload = { holder.reload++ },
    )
}

@Composable
fun ChatLearningLines(model: AppModel, state: ChatLearning, project: String) {
    state.run?.let { o ->
        Line(
            ProductIcon.Gauge,
            if (o.grade == "failed") LocalPpmTokens.current.error.color else LocalPpmTokens.current.warning.color,
            describeRunOutcome(o),
            "run-outcome-line-" + o.grade,
            "Runs",
        ) { model.learning.open(o.project) }
    }
    val text = state.lessonsText ?: return
    val learned = state.lessons?.learned?.firstOrNull()
    var busy by remember { mutableStateOf(false) }
    if (learned?.canUndo == true) {
        Line(ProductIcon.Lightbulb, LocalPpmTokens.current.warning.color, text, "lessons-line-learned", "Undo", enabled = !busy) {
            busy = true
            model.learning.run("Could not undo that.", { it.undoLearnChange(learned.ledgerId) }, always = { busy = false }) {
                model.learning.success("Undone.")
                state.reload()
            }
        }
    } else {
        Line(ProductIcon.Lightbulb, LocalPpmTokens.current.warning.color, text, if (learned != null) "lessons-line-learned" else "lessons-line-suggested", "Review") {
            model.learning.open(project.ifEmpty { null })
        }
    }
}

@Composable
private fun Line(
    icon: ProductIcon,
    tint: androidx.compose.ui.graphics.Color,
    text: String,
    tag: String,
    action: String,
    enabled: Boolean = true,
    onAction: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val phone = LocalPpmMobile.current
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 4.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(icon, 14.dp, tint)
        T(text, if (phone) 13f else 12f, tokens.text3.color, Modifier.weight(1f))
        Box(
            Modifier.heightIn(min = if (phone) 44.dp else 0.dp)
                .then(if (enabled) Modifier.ppmClickable(onClickLabel = action, onClick = onAction) else Modifier)
                .padding(horizontal = if (phone) 8.dp else 0.dp),
            contentAlignment = Alignment.Center,
        ) {
            T(action, if (phone) 13f else 12f, tokens.text2.opacity(if (enabled) 1.0 else 0.5).color)
        }
    }
}
