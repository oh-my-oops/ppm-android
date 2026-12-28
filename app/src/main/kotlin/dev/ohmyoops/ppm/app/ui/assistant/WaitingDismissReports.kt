package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.state.assistant.AssistantStore
import kotlinx.coroutines.launch

/** The web's "Dismiss all reports", with one Undo for everything it took. */
@Composable
internal fun WaitingDismissReports(
    model: AppModel,
    store: AssistantStore,
    project: String?,
    disabled: Boolean,
    modifier: Modifier = Modifier,
) {
    var busy by remember { mutableStateOf(false) }
    CardButton(
        if (busy) "Dismissing\u2026" else "Dismiss all reports",
        onClick = {
            busy = true
            // The app's scope: leaving the screen must not cut the batches short or lose the Undo.
            model.scope.launch {
                val done = store.dismissReports(project)
                busy = false
                done.error?.let { model.toast(ErrorToastMessage("Could not dismiss all reports", it)) }
                if (done.batches.isNotEmpty()) {
                    val undo = ErrorToastMessage.Action("Undo") {
                        model.scope.launch {
                            store.restoreReports(done.batches)?.let { model.toast(ErrorToastMessage("Could not restore reports", it)) }
                        }
                    }
                    model.toast(
                        ErrorToastMessage("Dismissed ${done.count} reports", action = undo, kind = ErrorToastMessage.Kind.SUCCESS),
                    )
                }
            }
        },
        modifier = modifier.testTag("waiting-dismiss-reports"),
        variant = CardButtonVariant.GHOST,
        enabled = !disabled && !busy,
    )
}
