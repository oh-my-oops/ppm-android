package dev.ohmyoops.ppm.protocol

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A vault item's files (`src/shared/vault.ts`), the value size line and the `?openVault=` id. */
class VaultAttachmentsTest {
    @Test
    fun `an item lists its files and drops one of an unknown type`() {
        val item = VaultItemMeta.from(
            Json.parseToJsonElement(
                """{"id":"i1","tier":"secure","name":"Passport","kind":"passport","createdAt":1,"updatedAt":2,
                   "attachments":[{"id":"f1","itemId":"i1","label":"Front","type":"image/jpeg","size":419000,"createdAt":3,"updatedAt":4},
                                  {"id":"f2","itemId":"i1","label":"Odd","type":"text/html","size":1}]}""",
            ),
        )!!
        assertEquals(listOf("f1"), item.attachments.map { it.id })
        assertEquals(VaultAttachmentMeta("f1", "i1", "Front", "image/jpeg", 419000, 3, 4), item.attachments[0])
        // An older server sends none.
        assertEquals(emptyList<VaultAttachmentMeta>(), VaultItemMeta.from(Json.parseToJsonElement("""{"id":"i","tier":"public","name":"x","kind":"other"}"""))!!.attachments)
    }

    @Test
    fun `file sizes read like the web's`() {
        assertEquals("512 B", formatVaultFileSize(512))
        assertEquals("409 KB", formatVaultFileSize(419_000))
        assertEquals("2.9 MB", formatVaultFileSize(3_040_000))
        assertEquals("PDF", VaultFileTypes.label("application/pdf"))
        assertEquals("WebP", VaultFileTypes.label("image/webp"))
    }

    @Test
    fun `a value's size is its lines and its length, never its content`() {
        assertEquals("0 lines · 0 / 8,000", vaultValueSizeLabel(""))
        assertEquals("1 line · 6 / 8,000", vaultValueSizeLabel("secret"))
        assertEquals("3 lines · 5 / 8,000", vaultValueSizeLabel("a\nb\nc"))
        assertEquals("1 line · 1,234 / 8,000", vaultValueSizeLabel("x".repeat(1234)))
    }

    @Test
    fun `only an item id's shape is an item id`() {
        assertTrue(isVaultItemId("0f8fad5b-d9cb-469f-a165-70867728950e"))
        assertTrue(isVaultItemId("0F8FAD5B-D9CB-469F-A165-70867728950E"))
        for (bad in listOf(null, "", "all", "0f8fad5b-d9cb-469f-a165", "../0f8fad5b-d9cb-469f-a165-70867728950e")) assertFalse(bad, isVaultItemId(bad))
        assertNull(VaultAttachmentMeta.from(Json.parseToJsonElement("""{"type":"image/png"}""")))
    }
}
