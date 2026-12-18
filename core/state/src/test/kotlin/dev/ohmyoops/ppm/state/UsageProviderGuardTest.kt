package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.protocol.UsageInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ppm/219: a chip reads only a reading made for its own provider. */
class UsageProviderGuardTest {
    private fun snapshot(providerId: String, label: String) = UsageSnapshot(
        UsageScope("p", providerId, "s", null),
        UsageInfo(activeAccountId = "default", activeAccountLabel = label),
        null,
    )

    @Test
    fun `a Claude chip never reads an Antigravity reading`() {
        val agy = snapshot("antigravity", "shopee 1 · Google AI Ultra")
        assertNull(agy.readingFor("claude"))
    }

    @Test
    fun `a chip reads the reading made for its own provider`() {
        val claude = snapshot("claude", "Alpha")
        assertEquals("Alpha", claude.readingFor("claude")?.activeAccountLabel)
    }

    @Test
    fun `no reading yet is no reading`() {
        assertNull((null as UsageSnapshot?).readingFor("claude"))
    }

    @Test
    fun `an Antigravity chip with an Antigravity reading keeps it`() {
        val agy = snapshot("antigravity", "shopee 1 · Google AI Ultra")
        assertEquals("shopee 1 · Google AI Ultra", agy.readingFor("antigravity")?.activeAccountLabel)
    }
}
