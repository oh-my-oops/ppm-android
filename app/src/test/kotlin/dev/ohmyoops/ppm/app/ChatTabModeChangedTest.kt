package dev.ohmyoops.ppm.app

import dev.ohmyoops.ppm.protocol.SessionInfo
import dev.ohmyoops.ppm.state.PermissionMode
import org.junit.Assert.assertEquals
import org.junit.Test

/** `permission_mode_changed` (78b676397): a mode changed outside the tab is taken over, even over a pick made here. */
class ChatTabModeChangedTest {
    private val tab = ChatTab("t", SessionInfo("s", "mock", "Chat"), "p", "mock")

    @Test
    fun `a mode changed elsewhere replaces a pick made in the tab, and goes on the tab as the chat's own`() {
        val picked = mutableListOf<PermissionMode>()
        val adopted = mutableListOf<PermissionMode>()
        tab.modePicked = { picked += it }
        tab.modeAdopted = { adopted += it }
        tab.pickMode(PermissionMode.BYPASS_PERMISSIONS)
        tab.adoptModeChangedElsewhere("default")
        assertEquals(PermissionMode.DEFAULT, tab.permissionMode)
        assertEquals(listOf(PermissionMode.DEFAULT), adopted)
        // A later pick wins again.
        tab.pickMode(PermissionMode.PLAN)
        assertEquals(PermissionMode.PLAN, tab.permissionMode)
        assertEquals(listOf(PermissionMode.BYPASS_PERMISSIONS, PermissionMode.PLAN), picked)
    }

    @Test
    fun `an unknown mode changes nothing`() {
        val adopted = mutableListOf<PermissionMode>()
        tab.modeAdopted = { adopted += it }
        tab.pickMode(PermissionMode.ACCEPT_EDITS)
        tab.adoptModeChangedElsewhere("yolo")
        tab.adoptModeChangedElsewhere("")
        assertEquals(PermissionMode.ACCEPT_EDITS, tab.permissionMode)
        assertEquals(emptyList<PermissionMode>(), adopted)
    }
}
