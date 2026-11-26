package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.JsonElement
import java.util.Locale

/*
 * Files attached to a Secure or Sealed vault item (`src/shared/vault.ts`): a passport scan, an NI
 * card, a bill. Encrypted under that tier's data key on the server; what anyone may list is the
 * label, the type and the size. Only the user opens a file, in PPM; no AI reads one.
 */

object VaultFileTypes {
    val ALL = listOf("image/jpeg", "image/png", "image/webp", "application/pdf")

    fun isType(value: String?) = value in ALL

    /** `VAULT_FILE_TYPE_LABELS`. */
    fun label(type: String): String = when (type) {
        "image/jpeg" -> "JPEG"
        "image/png" -> "PNG"
        "image/webp" -> "WebP"
        "application/pdf" -> "PDF"
        else -> type
    }
}

const val VAULT_FILE_MAX_BYTES = 10L * 1024 * 1024
const val VAULT_FILES_PER_ITEM = 10
const val VAULT_MAX_LABEL_LENGTH = 120

/** How long a file opened for preview stays on screen before it closes itself. */
const val VAULT_FILE_PREVIEW_MS = 60_000L

/** The longest side a photo is shrunk to before upload, unless the user keeps the original. */
const val VAULT_PHOTO_MAX_SIDE = 2_000

/** What Settings → Vault says before a tier is deleted: its files stay in older backups. */
const val VAULT_DELETE_TIER_BACKUP_NOTE =
    "Older backups of PPM's database keep this tier's encrypted items and files until they age out (about four weeks). They still open only with this tier's password."

/** `VaultAttachmentMeta`. */
data class VaultAttachmentMeta(val id: String, val itemId: String, val label: String, val type: String, val size: Long, val createdAt: Long, val updatedAt: Long) {
    companion object {
        fun from(json: JsonElement?): VaultAttachmentMeta? {
            val id = json["id"].string ?: return null
            val type = json["type"].string?.takeIf(VaultFileTypes::isType) ?: return null
            return VaultAttachmentMeta(
                id = id,
                itemId = json["itemId"].string.orEmpty(),
                label = json["label"].string.orEmpty(),
                type = type,
                size = json["size"].long ?: 0,
                createdAt = json["createdAt"].long ?: 0,
                updatedAt = json["updatedAt"].long ?: 0,
            )
        }
    }
}

/** `formatVaultFileSize`: "412 KB", "2.9 MB". */
fun formatVaultFileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${Math.round(bytes / 1024.0)} KB"
    else -> String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
}

/** "4 lines · 52 / 8,000" (`valueSizeLabel`): the size of a value without its content. */
fun vaultValueSizeLabel(value: String): String {
    val lines = if (value.isEmpty()) 0 else value.split("\n").size
    return "$lines line${if (lines == 1) "" else "s"} · ${String.format(Locale.US, "%,d", value.length)} / ${String.format(Locale.US, "%,d", VAULT_MAX_VALUE_LENGTH)}"
}

/** `VAULT_LINK_PARAM`: `/?openVault=<item id>` (or `all`) opens Settings → Vault, on that item. */
const val VAULT_LINK_PARAM = "openVault"
const val VAULT_LINK_ALL = "all"

private val VAULT_ITEM_ID = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$", RegexOption.IGNORE_CASE)

fun isVaultItemId(value: String?): Boolean = value != null && VAULT_ITEM_ID.matches(value)
