package dev.ohmyoops.ppm.app

import dev.ohmyoops.ppm.state.workspace.DOCK_PANEL_ID
import dev.ohmyoops.ppm.state.workspace.windowPanelId
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the Assistant's head carries minimize, maximize and close: only for a tab docked in a tablet's grid. */
class AssistantDockedControlsTest {
    @Test
    fun `a tab in a grid panel of a tablet gets the controls`() = assertTrue(showsDockedControls("panel-a", wide = true, hasWindows = true))

    @Test
    fun `a tab in a floating window does not, its titlebar has them`() =
        assertFalse(showsDockedControls(windowPanelId("w1"), wide = true, hasWindows = true))

    @Test
    fun `a tab in the bottom dock does not`() = assertFalse(showsDockedControls(DOCK_PANEL_ID, wide = true, hasWindows = true))

    @Test
    fun `a phone does not, wherever the tab is`() {
        assertFalse(showsDockedControls("panel-a", wide = false, hasWindows = true))
        assertFalse(showsDockedControls("panel-a", wide = false, hasWindows = false))
    }

    @Test
    fun `a tablet without a window layer does not`() = assertFalse(showsDockedControls("panel-a", wide = true, hasWindows = false))

    @Test
    fun `a tab no panel holds does not`() = assertFalse(showsDockedControls(null, wide = true, hasWindows = true))
}
