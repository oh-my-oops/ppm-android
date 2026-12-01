package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.ReleaseNotes
import dev.ohmyoops.ppm.client.applyUpgrade
import dev.ohmyoops.ppm.client.setUpdateChannel
import dev.ohmyoops.ppm.client.upgradeStatus
import dev.ohmyoops.ppm.protocol.ChangelogSection
import dev.ohmyoops.ppm.protocol.UpdateChannel
import dev.ohmyoops.ppm.protocol.UpdateChannelChange
import dev.ohmyoops.ppm.protocol.compareSemver
import dev.ohmyoops.ppm.protocol.isPrerelease
import dev.ohmyoops.ppm.protocol.newestSectionVersion
import dev.ohmyoops.ppm.protocol.notesForChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The status bar's version chip for one server (upgrade-button.tsx): the version it runs and a
 * newer one, asked once a minute ([watch]) and afresh when the popover opens ([refresh]), the
 * release notes ([loadNotes]), Later ([dismiss]) and Update now ([update]) through the server's
 * restart, after which [reopen] reads the server again as the web reloads the page.
 *
 * [dismissed] holds the versions Later was chosen for while the app runs, as the web keeps them
 * in `sessionStorage`; it outlives this object, which a reopened server replaces.
 *
 * It also holds the machine's update channel (`update-channel-store.ts`), which Settings → General
 * changes through [changeChannel]: a stable machine is never offered, nor shown the notes of, a beta.
 */
class ServerUpgrade(
    private val api: ApiClient,
    parent: CoroutineScope,
    private val dismissed: MutableSet<String>,
    private val notify: (UpgradeNotice) -> Unit,
    private val reopen: () -> Unit,
    private val releaseNotes: suspend () -> List<ChangelogSection> = { ReleaseNotes.recent() },
    private val now: () -> Long = System::currentTimeMillis,
) {
    data class State(
        /** `/api/upgrade`'s `currentVersion`, once it has answered. */
        val currentVersion: String? = null,
        val availableVersion: String? = null,
        val dismissed: Boolean = false,
        /** The release notes, once the popover has asked for them. */
        val notes: List<ChangelogSection>? = null,
        val notesLoading: Boolean = false,
        val phase: Phase = Phase.IDLE,
        /**
         * The server machine's update channel as `/api/upgrade` last said it; null before it answered
         * and from a server older than channels, which sends none. Unknown counts as stable.
         */
        val channel: UpdateChannel? = null,
        /** `/api/upgrade` has answered at least once, so a null [channel] means a server without channels. */
        val checked: Boolean = false,
    ) {
        /**
         * What the chip shows, given the version `/api/info` reported ([serverVersion]) for the
         * time before `/api/upgrade` answers.
         */
        fun offer(serverVersion: String?): UpgradeOffer {
            val current = currentVersion ?: serverVersion
            // Unknown counts as stable until the first poll answers: a beta is never offered on a guess.
            val channel = channel ?: UpdateChannel.STABLE
            // A stable machine reads only the stable sections: a beta announced there is not an update for it.
            val channelNotes = notes?.let { notesForChannel(it, channel) }
            val offered = UpgradeOffer.reported(availableVersion, current, channel) ?: UpgradeOffer.announced(channelNotes, current)
            val hasUpdate = offered != null && !dismissed
            return UpgradeOffer(
                current, offered, hasUpdate, UpgradeOffer.visibleNotes(channelNotes, hasUpdate, current),
                beta = hasUpdate && isPrerelease(offered!!),
            )
        }
    }

    enum class Phase {
        IDLE,

        /** Update now was pressed and the install runs: "Updating…". */
        UPGRADING,

        /** The server restarts into the new version: "Updating, reconnecting…" until it answers. */
        RESTARTING,
    }

    private val job = SupervisorJob(parent.coroutineContext[Job])
    private val scope = CoroutineScope(parent.coroutineContext + job)
    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState

    /** The web's mount check and its interval, for as long as the caller runs it. */
    suspend fun watch() {
        while (true) {
            check()
            delay(POLL_MS)
        }
    }

    /** An opened popover asks again past the server's cache, so its notes and its button agree. */
    fun refresh(): Job = scope.launch { check(force = true) }

    /**
     * `check`: a failure leaves the chip as it was. A dismissal is read again only for a version
     * the server reports, so Later on an update only the changelog names holds until one is.
     */
    suspend fun check(force: Boolean = false) {
        val status = try {
            api.upgradeStatus(refresh = force)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            return
        }
        val available = status.availableVersion
        val channel = status.channel?.let(UpdateChannel::parse)
        val previous = mutableState.value.channel
        mutableState.update {
            if (available != null) {
                it.copy(currentVersion = status.currentVersion, availableVersion = available, dismissed = available in dismissed, channel = channel, checked = true)
            } else {
                it.copy(currentVersion = status.currentVersion, availableVersion = null, channel = channel, checked = true)
            }
        }
        // A switch seen from elsewhere (another device's Settings) asks again past the cache at once,
        // so a beta appears or disappears as soon as the channel changes.
        if (!force && previous != null && channel != null && previous != channel) check(force = true)
    }

    /** A view that needs the channel (Settings) asks once when nothing has answered yet. */
    fun ensureChecked() {
        if (!mutableState.value.checked) scope.launch { check() }
    }

    /**
     * Settings → General → Update channel: stores [channel] on the server and answers what it now
     * offers; throws when the server refuses or has no such route. The chip asks again past the
     * server's cache at once (`upgrade-button.tsx`'s re-check on a channel switch), so a beta appears
     * or disappears with the switch.
     */
    suspend fun changeChannel(channel: UpdateChannel): UpdateChannelChange {
        val change = api.setUpdateChannel(channel)
        mutableState.update { it.copy(channel = change.channel) }
        check(force = true)
        return change
    }

    /** Each opening reads the notes again: a failed or early read must not stay for the session. */
    fun loadNotes(): Job {
        mutableState.update { it.copy(notesLoading = true) }
        return scope.launch {
            val notes = try {
                releaseNotes()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyList()
            }
            mutableState.update { it.copy(notes = notes, notesLoading = false) }
        }
    }

    /** Later, for the version on offer, which may be known only from the changelog. */
    fun dismiss(offered: String?) {
        offered?.let { dismissed += it }
        mutableState.update { it.copy(dismissed = true) }
    }

    /** Update now, [offered] being the version the chip showed. */
    fun update(offered: String?): Job {
        mutableState.update { it.copy(phase = Phase.UPGRADING) }
        return scope.launch {
            try {
                val result = api.applyUpgrade()
                if (result.restart) {
                    awaitRestart()
                } else {
                    notify(UpgradeNotice(result.message?.takeIf { it.isNotEmpty() } ?: "Upgrade installed. Restart PPM manually."))
                    offered?.let { dismissed += it }
                    mutableState.update { it.copy(phase = Phase.IDLE, dismissed = true) }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                when (val failure = UpgradeOffer.failure(error)) {
                    UpgradeFailure.Restarting -> awaitRestart()
                    UpgradeFailure.NotPublished -> {
                        notify(UpgradeNotice("v$offered is announced but not published yet — try again shortly."))
                        mutableState.update { it.copy(phase = Phase.IDLE) }
                    }
                    is UpgradeFailure.Failed -> {
                        notify(UpgradeNotice("Upgrade failed: ${failure.message}", error = true))
                        mutableState.update { it.copy(phase = Phase.IDLE) }
                    }
                }
            }
        }
    }

    /**
     * `reloadWhenServerReady`: the server is asked every 2 s, for a minute at most, before it is
     * read again, so the app does not open a server that is not back yet.
     */
    private suspend fun awaitRestart() {
        mutableState.update { it.copy(phase = Phase.RESTARTING) }
        val deadline = now() + RESTART_WAIT_MS
        while (now() < deadline) {
            try {
                api.health()
                break
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Still restarting.
            }
            delay(RESTART_POLL_MS)
        }
        reopen()
    }

    /** The server was closed or replaced: nothing started here goes on. */
    fun close() = scope.cancel()

    companion object {
        const val POLL_MS = 60_000L
        const val RESTART_WAIT_MS = 60_000L
        const val RESTART_POLL_MS = 2_000L
    }
}

/** A toast Update now raises: `toast.info`, or `toast.error` when [error]. */
data class UpgradeNotice(val text: String, val error: Boolean = false)

/**
 * What the chip shows: the [current] version, the newer one [offered] (by the server, else by the
 * changelog), whether it is still on offer ([hasUpdate], until Later) and the release notes the
 * popover lists.
 */
data class UpgradeOffer(
    val current: String?,
    val offered: String?,
    val hasUpdate: Boolean,
    val visibleNotes: List<ChangelogSection>?,
    /** `betaUpdate`: the version on offer is a beta ("Beta available"). */
    val beta: Boolean = false,
) {
    companion object {
        /**
         * `realUpdate`: the version the server reports, when it is newer than the one it runs. The
         * server already filters by channel; checked again so a stable machine is never shown a beta.
         */
        fun reported(available: String?, current: String?, channel: UpdateChannel = UpdateChannel.STABLE): String? =
            available?.takeIf { current != null && channel.allows(it) && compareSemver(it, current) > 0 }

        /**
         * `changelogUpdate`: the newest release in the notes, when it is newer than the one that
         * runs. The changelog is published as a release is pushed, before the registry has it.
         */
        fun announced(notes: List<ChangelogSection>?, current: String?): String? {
            if (notes == null || current == null) return null
            return newestSectionVersion(notes)?.takeIf { compareSemver(it, current) > 0 }
        }

        /** `visibleNotes`: with an update on offer only the releases it brings, or every one when none of them is newer. */
        fun visibleNotes(notes: List<ChangelogSection>?, hasUpdate: Boolean, current: String?): List<ChangelogSection>? {
            if (notes == null || !hasUpdate || current == null) return notes
            return notes.filter { compareSemver(it.version, current) > 0 }.ifEmpty { notes }
        }

        /**
         * `looksLikeServerRestart`, and what else a failed `POST /api/upgrade/apply` means. The
         * server going down for the restart loses the answer, or a proxy in front answers 502-504
         * (Cloudflare 520-529) while it is gone. An answer from PPM itself is a real failure,
         * whatever it says: the web also takes any message naming "fetch" or "network" for a
         * restart, so an install that failed on npm's network went by as a reload.
         */
        fun failure(error: Exception): UpgradeFailure = when {
            error is PpmError.Unreachable -> UpgradeFailure.Restarting
            error is PpmError.BadResponse && GATEWAY.containsMatchIn(error.reason) -> UpgradeFailure.Restarting
            NOT_PUBLISHED.containsMatchIn(error.message.orEmpty()) -> UpgradeFailure.NotPublished
            else -> UpgradeFailure.Failed(error.message ?: error.javaClass.simpleName)
        }

        private val GATEWAY = Regex("""HTTP 5(0[234]|2\d)\b""")
        private val NOT_PUBLISHED = Regex("already on latest", RegexOption.IGNORE_CASE)
    }
}

/** How Update now went wrong. */
sealed interface UpgradeFailure {
    /** The answer was lost to the server restarting into the new version: the upgrade went on. */
    data object Restarting : UpgradeFailure

    /** Offered from the changelog before the registry has it: it cannot be installed yet. */
    data object NotPublished : UpgradeFailure

    data class Failed(val message: String) : UpgradeFailure
}
