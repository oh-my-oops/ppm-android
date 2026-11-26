package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The footer chips fading out at an end that hides chips (`use-scroll-edge-fades.ts`, `.footer-chips`). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-mdpi")
class ScrollEdgeFadesTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    @Test
    fun `the ends that hide content are the ones that fade`() {
        assertEquals(ScrollEdges(false, false), scrollEdges(0, 0))
        assertEquals("a pixel is rounding", ScrollEdges(false, false), scrollEdges(0, 1))
        assertEquals(ScrollEdges(false, true), scrollEdges(0, 200))
        assertEquals(ScrollEdges(true, true), scrollEdges(100, 200))
        assertEquals(ScrollEdges(true, false), scrollEdges(200, 200))
    }

    private fun redness(x: Int): Float {
        val pixels = composeRule.onNodeWithTag("row").captureToImage().toPixelMap()
        val c = pixels[x, pixels.height / 2]
        return c.red - c.green
    }

    private fun showRow(mobile: Boolean): ScrollState {
        lateinit var state: ScrollState
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(LocalReducedMotion provides true) {
                    state = rememberScrollState()
                    Box(Modifier.background(Color.White)) {
                        Row(Modifier.size(200.dp, 20.dp).scrollEdgeFades(state).horizontalScroll(state).testTag("row")) {
                            Box(Modifier.size(600.dp, 20.dp).background(Color.Red))
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        return state
    }

    private fun checkFades(state: ScrollState) {
        // At the start only the end fades.
        assertTrue(redness(1) > 0.9f)
        assertTrue(redness(198) < 0.2f)
        assertTrue(redness(100) > 0.9f)
        runBlocking { state.scrollTo(200) }
        composeRule.waitForIdle()
        assertTrue("both ends hide chips now", redness(1) < 0.2f && redness(198) < 0.2f)
        runBlocking { state.scrollTo(state.maxValue) }
        composeRule.waitForIdle()
        assertTrue(redness(1) < 0.2f)
        assertTrue(redness(198) > 0.9f)
    }

    @Test
    fun `tablet - the chip row fades at its hidden ends`() = checkFades(showRow(mobile = false))

    @Test
    fun `phone - the chip row fades at its hidden ends`() = checkFades(showRow(mobile = true))
}
