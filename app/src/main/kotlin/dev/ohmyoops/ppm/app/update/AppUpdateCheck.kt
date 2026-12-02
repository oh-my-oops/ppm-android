package dev.ohmyoops.ppm.app.update

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Settings' "Check for updates" on the PPM Android App row: asks [AppUpdater.checkNow] and keeps the
 * line shown under the row. A newer version is then offered by the updater's own toast, as at start.
 */
@Stable
class AppUpdateCheck internal constructor(
    private val scope: CoroutineScope,
    private val check: suspend () -> AppUpdater.CheckResult?,
) {
    var checking by mutableStateOf(false)
        private set

    /** What the last check found, or null before one. */
    var note by mutableStateOf<String?>(null)
        private set

    val label: String get() = if (checking) "Checking…" else "Check for updates"

    fun run() {
        if (checking) return
        checking = true
        note = null
        scope.launch {
            try {
                note = appUpdateNote(check())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                // A release list GitHub answered in an unexpected shape, say: a line, never a crash.
                note = error.message ?: "Check failed"
            } finally {
                checking = false
            }
        }
    }
}

/** The line under the row for [result]; null when this run of the app has no updater. */
internal fun appUpdateNote(result: AppUpdater.CheckResult?): String = when (result) {
    null -> "Updates are not available right now."
    is AppUpdater.CheckResult.UpToDate -> "App is up to date (v${result.version})"
    is AppUpdater.CheckResult.Available -> "v${result.version} is available"
    is AppUpdater.CheckResult.Failed -> result.reason
}

@Composable
fun rememberAppUpdateCheck(
    check: suspend () -> AppUpdater.CheckResult? = { AppUpdater.activeInstance?.get()?.checkNow() },
): AppUpdateCheck {
    val scope = rememberCoroutineScope()
    return remember(scope) { AppUpdateCheck(scope, check) }
}
