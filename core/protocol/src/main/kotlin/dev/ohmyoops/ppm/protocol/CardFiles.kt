package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement
import java.util.Locale

/*
 * Files a manager chat attaches to a report card (`report_to_assistant { files }`, src/shared/card-files.ts):
 * a clip, an original picture, a PDF, a zip. PPM keeps its own copy of each, named by an id it made, and
 * the card and its viewer read only that copy (`/api/card-files/<id>`). Read field by field: a card from
 * an older server has no `files`, and one that does not have this shape is left off the card.
 */

/** How a card shows a file (`CardFileKind`): a picture, a video, a player for audio, a PDF, or a download. */
enum class CardFileKind(val wire: String) {
    IMAGE("image"), VIDEO("video"), AUDIO("audio"), PDF("pdf"), OTHER("other");

    companion object {
        /** A kind this app does not know is a download, as `other` is. */
        fun of(wire: String?): CardFileKind = entries.firstOrNull { it.wire == wire } ?: OTHER
    }
}

/** One file on a card (`CardFile`): PPM's copy, by id, and what it was. */
data class CardFile(
    /** 32 hex characters; names the copy on the server. */
    val id: String,
    /** The file's own name (no folder). */
    val name: String,
    /** Bytes. */
    val size: Long,
    val kind: CardFileKind,
    /** The type the server sends it as. */
    val mime: String,
    val sha256: String,
) {
    companion object {
        /** Null for anything without an id of [CARD_FILE_ID_RE]'s shape: it is put in an address. */
        fun from(json: JsonElement?): CardFile? {
            val id = json["id"].string?.takeIf { CARD_FILE_ID_RE.matches(it) } ?: return null
            return CardFile(
                id = id,
                name = json["name"].string?.takeIf { it.isNotEmpty() } ?: "file",
                size = json["size"].long?.coerceAtLeast(0) ?: 0,
                kind = CardFileKind.of(json["kind"].string),
                mime = json["mime"].string ?: "application/octet-stream",
                sha256 = json["sha256"].string.orEmpty(),
            )
        }

        /** A card's `payload.files`: empty when absent or not a list, and without any entry that is not a file. */
        fun listFrom(json: JsonElement?): List<CardFile> = json.array.orEmpty().mapNotNull(::from)
    }
}

/** `CARD_FILE_ID_RE`. */
val CARD_FILE_ID_RE = Regex("^[0-9a-f]{32}$")

/** Pictures this small show a thumbnail on the card (`THUMBNAIL_BYTES`); larger ones wait for Open. */
const val CARD_FILE_THUMBNAIL_BYTES = 8L * 1024 * 1024

/**
 * A card video's smooth copy (~4 Mbit/s, same resolution, `CardFileSmoothState`): `READY` to play,
 * `PENDING` while it is made, `NONE` when there is none (not a video, already light, it failed, or a
 * server from before the copy existed).
 */
enum class CardFileSmoothState(val wire: String) {
    READY("ready"), PENDING("pending"), NONE("none");

    companion object {
        fun of(wire: String?): CardFileSmoothState = entries.firstOrNull { it.wire == wire } ?: NONE
    }
}

/** `GET /api/card-files/<id>/info`: the file's card view and the state of its smooth copy. */
data class CardFileInfo(val file: CardFile, val createdAt: Long?, val smooth: CardFileSmoothState) {
    companion object {
        fun from(json: JsonElement?): CardFileInfo? {
            val file = CardFile.from(json["file"]) ?: return null
            return CardFileInfo(file, json["createdAt"].long, CardFileSmoothState.of(json["smooth"].string))
        }
    }
}

/** `formatFileSize`: `27.4 MB`, `812 KB`, `90 B`, as a card shows sizes. */
fun formatCardFileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${Math.round(bytes / 1024.0)} KB"
    bytes < 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(Locale.ROOT, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}
