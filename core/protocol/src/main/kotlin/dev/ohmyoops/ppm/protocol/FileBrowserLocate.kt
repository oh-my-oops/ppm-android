package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement

/**
 * One answer of `POST /api/fs/locate` (`FileBrowserLocateEntry`): where the OS file browser opens
 * for a path a link, a tool or an address named. The server resolved it and held it to its rules
 * (PPM's folder, `~/.cloudflared` and the private key stores are refused before the disk is asked).
 */
sealed interface LocatedPath {
    /** The path as it was asked. */
    val input: String

    /** [dir] is the folder to open; [select] a file in it to select, or null for the folder itself. */
    data class Found(override val input: String, val folder: Boolean, val dir: String, val select: String?) : LocatedPath

    /** Missing, private or unreadable: [error] says so in words. */
    data class Refused(override val input: String, val error: String) : LocatedPath

    companion object {
        /** At most this many paths are checked in one request (`MAX_LOCATE_PATHS`). */
        const val MAX_PATHS = 100

        fun from(value: JsonElement?): LocatedPath? {
            val input = value["input"].string ?: return null
            if (value["ok"].bool != true) return Refused(input, value["error"].string ?: "PPM could not open $input.")
            val kind = value["kind"].string?.takeIf { it == "folder" || it == "file" } ?: return null
            val dir = value["dir"].string?.takeIf { it.isNotEmpty() } ?: return null
            return Found(input, kind == "folder", dir, value["select"].string?.takeIf { it.isNotEmpty() })
        }
    }
}
