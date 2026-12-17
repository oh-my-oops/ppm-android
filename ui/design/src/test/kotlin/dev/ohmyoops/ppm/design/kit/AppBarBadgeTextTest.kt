package dev.ohmyoops.ppm.design.kit

import org.junit.Assert.assertEquals
import org.junit.Test

class AppBarBadgeTextTest {
    @Test
    fun theNumberItself_upToNinetyNine() {
        assertEquals("1", appBarBadgeText(1))
        assertEquals("99", appBarBadgeText(99))
    }

    @Test
    fun pastNinetyNine_readsNinetyNinePlus() {
        assertEquals("99+", appBarBadgeText(100))
        assertEquals("99+", appBarBadgeText(120))
    }
}
