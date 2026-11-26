package dev.ohmyoops.ppm.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.voiceSettings
import dev.ohmyoops.ppm.protocol.VoiceSettingsView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * The voice-message settings each project's composers read (`useVoiceMessageSettings`): whether
 * the feature is on, whether a transcript waits to be read, whether Whisper is installed. Fetched
 * once per project, read again when Settings or the "PPM has new features" question changes them.
 * A failed read counts as off: the mic then dictates as it always did.
 */
class VoiceMessages(private val scope: CoroutineScope, private val api: () -> ApiClient?) {
    private val views = mutableStateMapOf<String, VoiceSettingsView>()
    private val pending = HashMap<String, Deferred<VoiceSettingsView?>>()

    /** Moves when they changed elsewhere (another device, the Assistant, the new-features question), so an open Settings pane reads them again; never on its own save. */
    var revision by mutableIntStateOf(0)
        private set

    /** What is known for [project] now, asking for it once when nothing is; null until it answers. */
    fun view(project: String): VoiceSettingsView? {
        views[project]?.let { return it }
        load(project)
        return null
    }

    private fun load(project: String): Deferred<VoiceSettingsView?> {
        pending[project]?.let { return it }
        val client = api()
        val job = scope.async {
            val next = try {
                client?.voiceSettings(project.ifEmpty { null })
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            pending.remove(project)
            if (next != null) views[project] = next
            next
        }
        pending[project] = job
        return job
    }

    /** Read [project]'s again now, as the mic does to see whether Whisper was installed meanwhile. */
    suspend fun refresh(project: String): VoiceSettingsView? {
        pending.remove(project)?.cancel()
        return load(project).await()
    }

    /** Settings saved [view] for every project: the switches are global, so each composer re-reads. */
    fun changed(view: VoiceSettingsView? = null, project: String? = null) {
        pending.values.forEach { it.cancel() }
        pending.clear()
        val known = views.keys.toList()
        views.clear()
        if (view != null && project != null) views[project] = view else revision++
        known.filter { it != project }.forEach(::load)
    }
}
