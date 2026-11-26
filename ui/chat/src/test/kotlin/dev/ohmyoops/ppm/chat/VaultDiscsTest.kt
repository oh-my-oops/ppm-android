package dev.ohmyoops.ppm.chat

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test

/** A hidden value of many lines keeps its shape (`-webkit-text-security: disc`), never its content. */
class VaultDiscsTest {
    @Test
    fun `every character is a disc except a line break`() {
        val shown = VaultDiscs.filter(AnnotatedString("12 Road\nLondon\n\nE1"))
        assertEquals("•••••••\n••••••\n\n••", shown.text.text)
        assertEquals(5, shown.offsetMapping.originalToTransformed(5))
        assertEquals(9, shown.offsetMapping.transformedToOriginal(9))
    }
}
