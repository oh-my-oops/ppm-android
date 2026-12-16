package dev.ohmyoops.ppm.app

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.client.learnFromTurn
import dev.ohmyoops.ppm.protocol.RunOutcome
import dev.ohmyoops.ppm.state.GlobalEvents
import dev.ohmyoops.ppm.state.LEARN_TURN_COST_NOTE
import dev.ohmyoops.ppm.state.learnTurnText
import dev.ohmyoops.ppm.state.windows.MAX_WINDOWS
import dev.ohmyoops.ppm.state.windows.cascadeSpawnRect
import dev.ohmyoops.ppm.state.workspace.isWindowPanelId
import dev.ohmyoops.ppm.state.workspace.windowIdFromPanelId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.WeakHashMap

/**
 * Learning on this model (`open-learning.ts`, ppm/154): opening the window (a floating window on a
 * tablet, the Learning area on a phone), the project the last caller asked for, and a counter that
 * moves on every `learn:*` event so whatever shows runs or lessons reads them again. Main thread only.
 */
@Stable
class AppLearning internal constructor(private val model: AppModel) {
    /** The project the last caller named (null = every project); a window shows it when it opens. */
    var project by mutableStateOf<String?>(null)
        private set

    /** Moves with every open that names a project, so a window already up switches to it. */
    var projectStamp by mutableLongStateOf(0L)
        private set

    /** Moves on every `learn:*` event (a run graded, a lesson proposed, saved or undone). */
    var changes by mutableIntStateOf(0)
        private set

    /** Moves with every open, which the phone follows to its Learning area. */
    var requestedAt by mutableLongStateOf(0L)
        private set

    private var followed = 0L
    private var unbind: (() -> Unit)? = null
    private var boundEvents: GlobalEvents? = null

    fun bindEvents(events: GlobalEvents?) {
        if (events === boundEvents && unbind != null) return
        unbind?.invoke()
        boundEvents = events
        unbind = events?.onLearnChanged { changes++ }
    }

    /** Whether the phone has yet to show the area for the last open; true once per open. */
    fun takePhoneVisit(): Boolean {
        val stamp = requestedAt
        if (stamp == 0L || stamp == followed) return false
        followed = stamp
        return true
    }

    /** `openLearning`: a [project] given points the window at it; none keeps the one shown. */
    fun open(project: String? = null) {
        if (project != null) {
            this.project = project
            projectStamp++
        }
        requestedAt = maxOf(System.currentTimeMillis(), requestedAt + 1)
        if (!model.wide) return
        val shown = model.layout?.panels?.values?.firstOrNull { p -> p.tabs.any { it.id == TAB_ID } }
        val windows = model.windows
        if (shown != null) {
            model.activate(TAB_ID, shown.id)
            if (isWindowPanelId(shown.id)) windowIdFromPanelId(shown.id)?.let { windows?.focus(it) }
            return
        }
        model.openWorkspaceTab(type = TAB_TYPE, title = TITLE, projectId = null)
        if (windows == null) return
        val panel = model.layout?.panels?.values?.firstOrNull { p -> p.tabs.any { it.id == TAB_ID } } ?: return
        val state = windows.state.value
        if (isWindowPanelId(panel.id) || state.windows.size >= MAX_WINDOWS) return
        val rect = cascadeSpawnRect(state.windows.values.map { it.rect }, state.bounds, WINDOW_W, WINDOW_H)
        model.popOutTab(TAB_ID, panel.id, rect = rect, closeTabsOnClose = true)
    }

    /** A rough or failed run's chat (`openRun`). */
    fun openRun(r: RunOutcome) {
        if (model.projects.none { it.name == r.project }) {
            model.actionError("${r.project} is not a project in this PPM any more.")
            return
        }
        model.openLinkedSession(r.project, r.sessionId, r.providerId, r.title ?: "")
    }

    /**
     * Runs [call] on the open server; a failure is a toast titled by the server's words or [fallback].
     * [done] runs on success, [always] either way.
     */
    fun <T> run(fallback: String, call: suspend (ApiClient) -> T, always: () -> Unit = {}, done: (T) -> Unit = {}) {
        val api = model.api ?: return always()
        model.scope.launch {
            try {
                done(call(api))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                model.actionError(e.message?.takeIf { it.isNotBlank() } ?: fallback)
            } finally {
                always()
            }
        }
    }

    fun success(text: String) = model.toast(ErrorToastMessage(text, kind = ErrorToastMessage.Kind.SUCCESS))

    private var prefs: KeyValueStore? = null

    fun attachPrefs(store: KeyValueStore) {
        if (prefs == null) prefs = store
    }

    /**
     * The menu's Learn from this turn (`askLearnFromTurn`): it spends one call, so the first time each
     * day it says so and waits for Learn; later the same day it runs at once.
     */
    fun askLearnFromTurn(sessionId: String, today: String = LocalDate.now().toString()) {
        if (prefs?.get(CONFIRMED_KEY) == today) {
            runLearnFromTurn(sessionId)
            return
        }
        model.toast(
            ErrorToastMessage(
                LEARN_TURN_COST_NOTE,
                kind = ErrorToastMessage.Kind.PLAIN,
                durationMillis = 15_000,
                action = ErrorToastMessage.Action("Learn") {
                    prefs?.put(CONFIRMED_KEY, today)
                    runLearnFromTurn(sessionId)
                },
            ),
        )
    }

    /** One review of the chat's newest graded turn, "Reviewing the turn…" while it runs (`runLearnFromTurn`). */
    fun runLearnFromTurn(sessionId: String) {
        val api = model.api ?: return
        val pending = ErrorToastMessage("Reviewing the turn…", kind = ErrorToastMessage.Kind.INFO, persistent = true)
        model.toast(pending)
        model.scope.launch {
            val next = try {
                val r = api.learnFromTurn(sessionId)
                ErrorToastMessage(
                    learnTurnText(r.verdict, r.message),
                    kind = if (r.verdict == "lesson") ErrorToastMessage.Kind.SUCCESS else ErrorToastMessage.Kind.INFO,
                )
            } catch (e: CancellationException) {
                model.dismissToast(pending)
                throw e
            } catch (e: Exception) {
                ErrorToastMessage(e.message?.takeIf { it.isNotBlank() } ?: "Could not review the turn.")
            }
            if (!model.replaceToast(pending, next)) model.toast(next)
        }
    }

    companion object {
        const val TAB_ID = "learning"
        const val TAB_TYPE = "learning"
        const val TITLE = "Learning"

        /** `LEARNING_WINDOW_SIZE`. */
        const val WINDOW_W = 860.0
        const val WINDOW_H = 620.0

        /** The day Learn from this turn's cost was last confirmed (`ppm.learn.turnConfirmedDay`). */
        const val CONFIRMED_KEY = "ppm.learn.turnConfirmedDay"
    }
}

private val holders = WeakHashMap<AppModel, AppLearning>()

/** Learning's state on this model. */
val AppModel.learning: AppLearning
    get() = holders.getOrPut(this) { AppLearning(this) }
