package dev.ohmyoops.ppm.app.ui.learning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.text.BasicText
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.learning
import dev.ohmyoops.ppm.app.ui.tasks.T
import dev.ohmyoops.ppm.app.ui.tasks.txt
import dev.ohmyoops.ppm.client.archiveLesson
import dev.ohmyoops.ppm.client.learnLedger
import dev.ohmyoops.ppm.client.undoLearnChange
import dev.ohmyoops.ppm.client.unusedLessons
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.state.ledgerDiff
import dev.ohmyoops.ppm.state.ledgerHeadline

/*
 * Learning → Changes (`learning-changes.tsx`): every change to what PPM learned, newest first, with
 * what stood before and after and Undo on a lesson's newest change; and the lessons nobody used for
 * 30 days, offered for archive on Learned. No tokens.
 */

@Composable
internal fun ChangesList(model: AppModel, project: String?, showProject: Boolean, phone: Boolean, onChanged: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val ledger = rememberLoaded(model, project, "Could not load the changes.") { it.learnLedger(project) }
    var busy by remember { mutableStateOf<Long?>(null) }
    val entries = ledger.value
    when {
        ledger.error != null && entries == null -> return Centered(ledger.error.orEmpty(), tokens.error.color)
        entries == null -> return Centered("Loading…", tokens.text3.color)
        entries.isEmpty() -> return EmptyNote(ProductIcon.History, "No changes yet. Each lesson PPM keeps or takes out shows here, with Undo.")
    }
    T("Every change to what PPM learned. Undo works on a lesson's newest change.", 11f, tokens.text3.color, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), maxLines = 3)
    RowDivider()
    for (e in entries.orEmpty()) {
        val (before, after) = ledgerDiff(e)
        Row(
            Modifier.fillMaxWidth().alpha(if (e.undoneAt != null) 0.6f else 1f)
                .padding(horizontal = 12.dp, vertical = if (phone) 12.dp else 10.dp).testTag("learning-change-" + e.action),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                T(ledgerHeadline(e), 13f, tokens.text.color, maxLines = 3)
                e.cue?.let { T("When: $it", 12f, tokens.text3.color, maxLines = 4) }
                for ((mark, text, color) in listOf(Triple("− ", before, tokens.error.color), Triple("+ ", after, tokens.success.color))) {
                    if (text == null) continue
                    BasicText(
                        buildAnnotatedString {
                            withStyle(SpanStyle(color = color)) { append(mark) }
                            append(text)
                        },
                        style = txt(12f, tokens.text2.color),
                        maxLines = 8,
                    )
                }
                T(
                    learnWhen(e.at) + (if (showProject) " · " + e.project else "") + (if (e.undoneAt != null) " · undone" else ""),
                    11f, tokens.text3.color,
                )
            }
            if (e.canUndo) {
                LearnButton("Undo", Modifier.testTag("learning-undo"), enabled = busy != e.id) {
                    busy = e.id
                    model.learning.run("Could not undo that.", { it.undoLearnChange(e.id) }, always = { busy = null }) {
                        model.learning.success("Undone.")
                        ledger.reload()
                        onChanged()
                    }
                }
            }
        }
        RowDivider()
    }
}

/** Lessons nobody used for 30 days, each with Archive (Undo in Changes); nothing when there are none. */
@Composable
internal fun UnusedOffers(model: AppModel, project: String?, showProject: Boolean, onChanged: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val unused = rememberLoaded(model, project, "") { it.unusedLessons(project) }
    var busy by remember { mutableStateOf<String?>(null) }
    val items = unused.value.orEmpty()
    if (items.isEmpty()) return
    Column(Modifier.testTag("learning-unused")) {
        SectionHeader("Unused for 30 days · ${items.size}")
        for (it in items) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TargetChip(it.target, it.skill)
                Column(Modifier.weight(1f)) {
                    T(it.lesson.orEmpty(), 13f, tokens.text.color, maxLines = 8)
                    T("No run read it in 30 days." + if (showProject) " " + it.project else "", 11f, tokens.text3.color, maxLines = 2)
                }
                LearnButton("Archive", Modifier.testTag("learning-archive"), enabled = busy != it.id) {
                    busy = it.id
                    model.learning.run("Could not archive it.", { api -> api.archiveLesson(it.id) }, always = { busy = null }) {
                        unused.reload()
                        onChanged()
                    }
                }
            }
            RowDivider()
        }
    }
}
