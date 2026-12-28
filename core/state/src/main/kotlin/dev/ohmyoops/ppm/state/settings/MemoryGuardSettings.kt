package dev.ohmyoops.ppm.state.settings

import dev.ohmyoops.ppm.protocol.AiSettings
import kotlin.math.floor

/**
 * Settings → AI Provider: the memory guard's numbers (`src/shared/memory-guard.ts`,
 * `memory-guard-settings.tsx`). Saved as a field loses the focus; an out-of-range number is brought
 * into range, and a field holding no number shows the saved value again rather than looking saved.
 */
object MemoryGuardSettings {
    const val DEFAULT_WARN_FREE_GB = 15.0
    const val DEFAULT_BLOCK_FREE_GB = 10.0
    /**
     * Ten minutes: long enough to keep the process for a quick follow-up, short enough that chats left
     * idle do not each hold ~1.2 GB (CLI plus MCP servers) for an hour.
     */
    const val DEFAULT_IDLE_CLI_RELEASE_MINUTES = 10
    const val MAX_FREE_GB = 512.0
    const val MAX_IDLE_CLI_RELEASE_MINUTES = 7 * 24 * 60
    const val DEFAULT_HEAVY_MAX_PARALLEL = 1
    const val MAX_HEAVY_MAX_PARALLEL = 8
    const val DEFAULT_CHAT_MEMORY_MAX_GB = 16.0
    const val MAX_CHAT_MEMORY_MAX_GB = 1024.0
    const val DEFAULT_STALL_WAKE_MINUTES = 10.0
    const val DEFAULT_WAIT_CHAIN_WAKE_MINUTES = 15.0
    const val MAX_CHAT_WAKE_MINUTES = 24 * 60.0

    const val HEAVY_GATE_LABEL = "Queue heavy jobs (tests, builds)"
    const val HEAVY_GATE_DESCRIPTION =
        "On: test runs, type checks, builds and e2e runs of all chats wait for each other, and so does a commit whose git " +
            "hooks run one. Off: a job never waits for another one, but it is still held while free memory is under the " +
            "number above (0 there holds nothing)."

    /** One field: what it is stored as, what it says, and how it rounds. */
    data class Field(
        val key: String,
        val label: String,
        val description: String,
        val max: Double,
        val step: Double,
        val tag: String,
    )

    val warn = Field(
        "memory_warn_free_gb",
        "Warn when free memory falls under (GB, 0 = off)",
        "Free commit is what Windows can still hand out (on Linux, available memory plus free swap). Under this, you get a Low memory notification naming the chat whose processes are growing fastest, and the subprocesses of chats quiet for 5 minutes are released, up to 3 at a time.",
        MAX_FREE_GB, 0.5, "ai-memory-warn",
    )
    val block = Field(
        "memory_block_free_gb",
        "Hold heavy commands under (GB, 0 = off)",
        "Under this, test runs, type checks, builds and e2e runs a chat starts are refused with a note to wait for memory, chats quiet for 2 minutes are released, and PPM waits for memory before restarting itself.",
        MAX_FREE_GB, 0.5, "ai-memory-block",
    )
    val heavyParallel = Field(
        "heavy_max_parallel",
        "Heavy jobs at once (0 = no limit, 1 = one at a time)",
        "How many may run side by side on this machine, each only when it fits above the number of free GB set above. Heavy jobs started outside PPM count too. A job waits up to 5 minutes for its turn.",
        MAX_HEAVY_MAX_PARALLEL.toDouble(), 1.0, "ai-heavy-jobs-max",
    )
    val idleRelease = Field(
        "idle_cli_release_minutes",
        "Release a quiet chat's subprocess after (minutes, 0 = never)",
        "Even with its tab open. The subprocess and its MCP servers take about 1.2 GB; the chat's next message starts a new one, which takes a few seconds.",
        MAX_IDLE_CLI_RELEASE_MINUTES.toDouble(), 1.0, "ai-idle-cli-release",
    )
    val chatMemory = Field(
        "chat_memory_max_gb",
        "Memory cap per chat (GB, 0 = off)",
        "The most one chat's commands may hold at once, RAM and swap together: its test runs, builds, servers and MCP servers, not the chat's own Claude process. The command that crosses it is stopped by the kernel, and you and the chat are told which. A change applies to running chats within seconds. Linux with systemd only.",
        MAX_CHAT_MEMORY_MAX_GB, 1.0, "ai-chat-memory-max",
    )

    /** When PPM wakes a quiet chat by itself (`chat-wake-settings.tsx`), shown right under the memory guard. */
    val stallWake = Field(
        "stall_wake_minutes",
        "Wake a chat on duty that went quiet after (minutes, 0 = off)",
        "A chat whose task is In progress, or that said it would carry on once something finishes, and that has nothing left to wake it (no background task, schedule, memory wait or card) gets a note from PPM to check on its work. Twice in a row at most; then the chat that gave it the work is told.",
        MAX_CHAT_WAKE_MINUTES, 1.0, "ai-stall-wake",
    )
    val waitChainWake = Field(
        "wait_chain_wake_minutes",
        "Wake a chat another chat waits on after (minutes, 0 = off)",
        "When a chat asks another for an answer and that chat goes quiet without writing back, PPM reminds it once and tells the manager.",
        MAX_CHAT_WAKE_MINUTES, 1.0, "ai-wait-chain-wake",
    )

    /** The fields above the heavy-jobs switch, then those below it; the job limit shows only while the switch is on. */
    val beforeGate: List<Field> = listOf(warn, block)
    fun afterGate(settings: AiSettings): List<Field> = listOfNotNull(heavyParallel.takeIf { gateOn(settings) }, idleRelease, chatMemory, stallWake, waitChainWake)

    /** `heavy_gate_enabled !== false`: on until switched off. */
    fun gateOn(settings: AiSettings): Boolean = settings.heavyGateEnabled != false

    /** `isValidFreeGB`: 0 (off) to 512 GB, halves allowed. */
    fun isValidFreeGb(v: Double?): Boolean = v != null && v.isFinite() && v in 0.0..MAX_FREE_GB && Math.round(v * 2) * 1.0 == v * 2

    private fun wakeMinutes(saved: Double?, default: Double): Double =
        saved?.takeIf { it in 0.0..MAX_CHAT_WAKE_MINUTES && it % 1 == 0.0 } ?: default

    /** `memoryGuardSettings`: the value in force for [field], a missing or invalid one falling back to its default. */
    fun current(settings: AiSettings, field: Field): Double = when (field.key) {
        warn.key -> settings.memoryWarnFreeGb?.takeIf(::isValidFreeGb) ?: DEFAULT_WARN_FREE_GB
        block.key -> settings.memoryBlockFreeGb?.takeIf(::isValidFreeGb) ?: DEFAULT_BLOCK_FREE_GB
        heavyParallel.key -> (
            listOfNotNull(settings.heavyMaxParallel, settings.heavyJobsMax).firstOrNull { it in 0..MAX_HEAVY_MAX_PARALLEL }
                ?: DEFAULT_HEAVY_MAX_PARALLEL
            ).toDouble()
        chatMemory.key -> settings.chatMemoryMaxGb?.takeIf { it in 0.0..MAX_CHAT_MEMORY_MAX_GB && it % 1 == 0.0 } ?: DEFAULT_CHAT_MEMORY_MAX_GB
        stallWake.key -> wakeMinutes(settings.stallWakeMinutes, DEFAULT_STALL_WAKE_MINUTES)
        waitChainWake.key -> wakeMinutes(settings.waitChainWakeMinutes, DEFAULT_WAIT_CHAIN_WAKE_MINUTES)
        else -> (settings.idleCliReleaseMinutes?.takeIf { it in 0..MAX_IDLE_CLI_RELEASE_MINUTES } ?: DEFAULT_IDLE_CLI_RELEASE_MINUTES).toDouble()
    }

    /**
     * What a blur saves: the typed number rounded to the field's step and brought into 0..max, or
     * null for a field holding no number.
     */
    fun typed(text: String, field: Field): Double? {
        val raw = text.trim().takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return null
        // `Math.round` rounds a half up, toward +∞.
        val rounded = floor(raw / field.step + 0.5) * field.step
        return rounded.coerceIn(0.0, field.max)
    }

    /** `String(n)`: 15, 7.5. */
    fun format(n: Double): String = if (n == floor(n)) n.toLong().toString() else n.toString()

    /** The number as the server stores it: whole minutes, jobs and cap GB, free GB as given. */
    fun wire(field: Field, n: Double): Number = if (field.key == warn.key || field.key == block.key) n else n.toInt()

    /** The settings with [field] set to [n], as a save shows it before the server answers. */
    fun applied(settings: AiSettings, field: Field, n: Double): AiSettings = when (field.key) {
        warn.key -> settings.copy(memoryWarnFreeGb = n)
        block.key -> settings.copy(memoryBlockFreeGb = n)
        heavyParallel.key -> settings.copy(heavyMaxParallel = n.toInt())
        chatMemory.key -> settings.copy(chatMemoryMaxGb = n)
        stallWake.key -> settings.copy(stallWakeMinutes = n)
        waitChainWake.key -> settings.copy(waitChainWakeMinutes = n)
        else -> settings.copy(idleCliReleaseMinutes = n.toInt())
    }
}

/** `resume_recovery !== false`: on until switched off. */
fun AiSettings.recoversLostChats(): Boolean = resumeRecovery != false

/** The switch's copy (`ai-settings-section.tsx`). */
object ResumeRecoveryCopy {
    const val LABEL = "Recover lost Claude chats"
    const val DESCRIPTION =
        "When Claude Code no longer has a chat (its folder was deleted, the chat is over 30 days old, or it " +
            "moved to another machine), start a new Claude session in that chat with the messages and answers PPM " +
            "kept. Off, the chat says the history is gone and the next message starts fresh."
}
