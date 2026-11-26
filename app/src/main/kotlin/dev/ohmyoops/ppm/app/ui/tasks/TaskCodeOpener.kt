package dev.ohmyoops.ppm.app.ui.tasks

import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.TaskTarget
import dev.ohmyoops.ppm.app.tasks
import dev.ohmyoops.ppm.chat.TaskCodeOpener

/**
 * The app's answer to a PPM tool card's task button (`TaskCodeButton`): the task its code names,
 * looked up on the server, in its quick view. A bare `#12` is the chat's own project's task; with no
 * project (the Assistant) a code several projects share is not opened at random.
 */
fun taskCodeOpener(model: AppModel) = TaskCodeOpener { code, chatProject ->
    val api = model.api ?: return@TaskCodeOpener
    val found = lookupTasksByCode(api, code, chatProject).orEmpty()
    when {
        found.size > 1 -> model.toast(ErrorToastMessage("Several projects have a task $code"))
        found.isEmpty() -> model.toast(ErrorToastMessage("No task $code found"))
        else -> {
            val task = found.single()
            model.tasks.peek = TaskTarget(task.id, task.project, task.title, task.number)
        }
    }
}
