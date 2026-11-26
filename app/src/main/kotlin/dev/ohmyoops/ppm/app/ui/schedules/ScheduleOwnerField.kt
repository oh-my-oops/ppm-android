package dev.ohmyoops.ppm.app.ui.schedules

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.ScheduleChatOption
import dev.ohmyoops.ppm.app.ui.SelectField
import dev.ohmyoops.ppm.app.ui.SelectOption
import dev.ohmyoops.ppm.client.schedulesSetOwner
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ppmText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** The select's value for "no chat owns it" (`NO_OWNER`). */
internal const val NO_OWNER = "__none__"

/**
 * The owner select's choices (`schedule-owner-field.tsx`): No chat, the current owner when it is no
 * longer among the project's recent chats (by its title, else "Its current chat"), then those chats.
 */
internal fun scheduleOwnerOptions(value: String, ownerTitle: String?, chats: List<ScheduleChatOption>): List<SelectOption> = buildList {
    add(SelectOption(NO_OWNER, "No chat"))
    if (value != NO_OWNER && chats.none { it.id == value }) add(SelectOption(value, ownerTitle?.takeIf { it.isNotBlank() } ?: "Its current chat"))
    chats.forEach { add(SelectOption(it.id, it.title)) }
}

/**
 * The owner the field shows, and its save (`ScheduleOwnerField`'s `change`): the new owner is shown
 * at once, saved, and put back with the server's sentence when refused.
 */
@androidx.compose.runtime.Stable
internal class ScheduleOwnerChoice(ownerId: String?) {
    var value by mutableStateOf(ownerId ?: NO_OWNER)
        private set
    var saving by mutableStateOf(false)
        private set
    private var lastOwner = ownerId

    /**
     * Follows a change made elsewhere (another device, a chat claiming it) only when the owner given
     * moves: comparing it with the value shown would put the old owner back as a save ends.
     */
    fun follow(ownerId: String?) {
        if (ownerId == lastOwner) return
        lastOwner = ownerId
        if (!saving) value = ownerId ?: NO_OWNER
    }

    suspend fun change(next: String, save: suspend (String?) -> Unit, onResult: (ErrorToastMessage) -> Unit) {
        if (next == value || saving) return
        val previous = value
        value = next
        saving = true
        val sessionId = next.takeIf { it != NO_OWNER }
        try {
            save(sessionId)
            onResult(
                ErrorToastMessage(
                    if (sessionId != null) "Its chat lists this schedule now" else "No chat lists this schedule now",
                    kind = ErrorToastMessage.Kind.SUCCESS,
                ),
            )
        } catch (e: CancellationException) {
            value = previous
            throw e
        } catch (e: Exception) {
            value = previous
            onResult(ErrorToastMessage(e.message?.takeIf { it.isNotBlank() } ?: "Could not change the owner"))
        } finally {
            saving = false
        }
    }
}

/**
 * "Owned by chat": which chat of the project lists a script or prompt schedule in its footer chip.
 * A change is saved at once (`PATCH /api/schedules/:id/owner`, which refuses a chat of another
 * project) and every open PPM re-reads its schedules on the `schedules:changed` that follows. Used
 * in the Settings form and on the Schedules window's card ([compact]: no label or caption, the card
 * says what it is). A session schedule has no such field: the chat it sends into is its chat.
 *
 * The field is a text control's height, 28 dp on a tablet and 26 dp on a phone, as the chat
 * footer's chips (3d7702165).
 */
@Composable
internal fun ScheduleOwnerField(
    scheduleId: Int,
    projectName: String?,
    ownerId: String?,
    ownerTitle: String?,
    loadChats: (suspend (String) -> List<ScheduleChatOption>)?,
    save: suspend (sessionId: String?) -> Unit,
    onResult: (ErrorToastMessage) -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val scope = rememberCoroutineScope()
    var chats by remember(projectName) { mutableStateOf<List<ScheduleChatOption>?>(null) }
    LaunchedEffect(projectName, loadChats) {
        chats = if (projectName == null || loadChats == null) {
            emptyList()
        } else {
            try {
                loadChats(projectName)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
    val choice = remember(scheduleId) { ScheduleOwnerChoice(ownerId) }
    choice.follow(ownerId)
    val value = choice.value

    fun change(next: String) {
        scope.launch { choice.change(next, save, onResult) }
    }

    val loaded = chats
    val select = @Composable {
        SelectField(
            value = value,
            options = scheduleOwnerOptions(value, ownerTitle, loaded.orEmpty()),
            onValueChange = ::change,
            modifier = Modifier.fillMaxWidth().testTag("schedule-owner-$scheduleId"),
            enabled = !choice.saving && projectName != null,
            placeholder = if (loaded == null) "Loading chats…" else "No chat",
            height = if (mobile) 26.dp else 28.dp,
            textSize = 11.5f,
            horizontalPadding = if (mobile) 5.dp else 10.dp,
        )
    }
    if (compact) {
        Column(modifier.fillMaxWidth()) { select() }
        return
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        BasicText("Owned by chat", style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text.color))
        select()
        BasicText(
            "That chat's footer lists this schedule. It changes nothing else, and is saved at once.",
            style = ppmText(11f, lineHeight = 16f).copy(color = tokens.text2.color),
        )
    }
}

/** [ScheduleOwnerField] on the app's own server, its toasts and its project's recent chats. */
@Composable
internal fun ScheduleOwnerField(
    model: AppModel,
    scheduleId: Int,
    projectName: String?,
    ownerId: String?,
    ownerTitle: String?,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val api = model.api
    ScheduleOwnerField(
        scheduleId = scheduleId,
        projectName = projectName,
        ownerId = ownerId,
        ownerTitle = ownerTitle,
        loadChats = api?.let { client ->
            { project -> client.sessions(project, limit = 50, offset = 0).sessions.map { ScheduleChatOption(it.id, it.title.trim().ifEmpty { "Untitled chat" }) } }
        },
        save = { sessionId -> (api ?: error("Not connected")).schedulesSetOwner(scheduleId, sessionId) },
        onResult = model::toast,
        compact = compact,
        modifier = modifier,
    )
}

/** Where a schedule form draws "Owned by chat" for the schedule it edits, in that schedule's project. */
internal typealias ScheduleOwnerSlot = @Composable (schedule: dev.ohmyoops.ppm.state.settings.ScheduleRowState, projectName: String?) -> Unit

/** The form's "Owned by chat" on [model]'s server. */
internal fun scheduleOwnerSlot(model: AppModel): ScheduleOwnerSlot = { schedule, projectName ->
    ScheduleOwnerField(model, schedule.id, projectName, schedule.createdBySessionId, schedule.ownerTitle)
}
