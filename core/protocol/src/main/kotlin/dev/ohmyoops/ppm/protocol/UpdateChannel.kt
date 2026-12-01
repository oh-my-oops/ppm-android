package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/**
 * Which published versions a server machine is offered (`src/shared/update-channel.ts`), its
 * `update_channel` config key: Settings → General → Update channel, or
 * `ppm config set update_channel beta`.
 *
 * - [STABLE] (the default): npm's `latest`, and never a prerelease.
 * - [BETA]: npm's `next` while it is newer than `latest`, else `latest`.
 */
enum class UpdateChannel(val wire: String, val label: String) {
    STABLE("stable", "Stable"),
    BETA("beta", "Beta"),
    ;

    /** Whether [version] may ever be offered to a machine on this channel (`channelAllows`). */
    fun allows(version: String): Boolean = this == BETA || !isPrerelease(version)

    companion object {
        /** `isUpdateChannel`: the channel [value] names, or null for anything else. */
        fun of(value: String?): UpdateChannel? = entries.firstOrNull { it.wire == value }

        /** `parseUpdateChannel`: a stored value read back as a channel; anything unknown or missing is stable. */
        fun parse(value: String?): UpdateChannel = of(value) ?: STABLE
    }
}

/** `notesForChannel`: the sections a machine on [channel] is shown; a stable machine never sees a beta's. */
fun notesForChannel(sections: List<ChangelogSection>, channel: UpdateChannel): List<ChangelogSection> =
    if (channel == UpdateChannel.BETA) sections else sections.filterNot { isPrerelease(it.version) }

/** `isBetaSection`: a beta's section, which is shown as one line. */
fun ChangelogSection.isBeta(): Boolean = isPrerelease(version)

/**
 * `betaNoticeLine`: the one line a beta is announced with, the first line of its section without a
 * bullet or a category heading; naming the build when the section says nothing.
 */
fun ChangelogSection.betaNoticeLine(): String {
    for (raw in body.split("\n")) {
        val t = raw.trim()
        if (t.isEmpty() || t.startsWith("#")) continue
        return t.replace(BULLET, "")
    }
    return "Beta $version is out."
}

private val BULLET = Regex("""^[-*]\s+""")

/** `PUT /api/upgrade/channel`: the channel now stored and what it offers this machine. */
data class UpdateChannelChange(val channel: UpdateChannel, val availableVersion: String?) {
    companion object {
        fun from(value: JsonElement?): UpdateChannelChange? {
            val channel = value["channel"].string ?: return null
            return UpdateChannelChange(UpdateChannel.parse(channel), value["availableVersion"].string)
        }
    }
}
