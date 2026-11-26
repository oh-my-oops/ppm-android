package dev.ohmyoops.ppm.chat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The older-history sentinel's `rootMargin: 300%`: the next page is asked for three screens early. */
class OlderPagePrefetchTest {
    @Test
    fun `the sentinel on screen asks`() {
        assertTrue(olderPageDue(firstIndex = 0, firstOffset = 0, averageItem = 100f, viewport = 800))
    }

    @Test
    fun `three screens above the top still asks, more does not`() {
        // Item 1 starts 2,000 px above the top of an 800 px list: within 2,400.
        assertTrue(olderPageDue(firstIndex = 1, firstOffset = -2_000, averageItem = 100f, viewport = 800))
        // Ten rows of 180 px above, plus 500 px of the first: 2,300 px.
        assertTrue(olderPageDue(firstIndex = 11, firstOffset = -500, averageItem = 180f, viewport = 800))
        // Twenty rows of 200 px: 4,500 px.
        assertFalse(olderPageDue(firstIndex = 21, firstOffset = -500, averageItem = 200f, viewport = 800))
    }

    @Test
    fun `a hidden tab never asks`() {
        assertFalse(olderPageDue(firstIndex = 0, firstOffset = 0, averageItem = 0f, viewport = 0))
    }
}
