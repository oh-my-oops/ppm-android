package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.windows.Bounds
import dev.ohmyoops.ppm.state.windows.MAX_WINDOWS
import dev.ohmyoops.ppm.state.windows.WindowKind
import dev.ohmyoops.ppm.state.windows.WindowStore
import dev.ohmyoops.ppm.state.windows.WindowVisualState
import dev.ohmyoops.ppm.state.workspace.LayoutStorage
import dev.ohmyoops.ppm.state.workspace.MemoryValues
import dev.ohmyoops.ppm.state.workspace.PanelLayout
import dev.ohmyoops.ppm.state.workspace.WorkspaceStore
import dev.ohmyoops.ppm.state.workspace.isWindowPanelId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Assistant docked in a tablet's grid: the head's minimize and maximize move it into a window of its own. */
class AssistantDockedWindowTest {
    private class Storage(var layout: PanelLayout?) : LayoutStorage {
        override fun load(project: String) = layout
        override fun save(project: String, layout: PanelLayout) {
            this.layout = layout
        }
        override fun loadWindowPanels(): String? = null
        override fun saveWindowPanels(text: String?) {}
    }

    private var ids = 0
    private val windows = WindowStore(MemoryValues(), "windows", now = { 1_000L }, randomSuffix = { "w" + (++ids) })
    private val docked = PanelLayout.fromJson(
        WireJson.parse(
            """{"panels":{"p1":{"id":"p1","tabs":[
              {"id":"settings","type":"settings","title":"Settings","projectId":null,"metadata":{},"closable":true},
              {"id":"assistant","type":"assistant","title":"PPM Assistant","projectId":null,"metadata":{},"closable":true}],
              "activeTabId":"assistant","tabHistory":["settings","assistant"]}},
              "grid":[["p1"]],"focusedPanelId":"p1","dockPanel":{"id":"__dock__","tabs":[],"activeTabId":null,"tabHistory":[]}}""",
        ),
    )!!

    private fun store(): WorkspaceStore {
        windows.setBounds(Bounds(1000.0, 1600.0))
        return WorkspaceStore(Storage(docked), isMobile = { false }, now = { 1_000L }, randomId = { "r" }, windows = windows).also { it.switchProject("app") }
    }

    private fun check(visual: WindowVisualState) {
        val store = store()
        assertTrue(detachDockedAssistant(store, windows, "assistant", visual))
        val win = windows.state.value.windows.values.single()
        assertEquals(WindowKind.TabHost, win.kind)
        assertEquals(visual, win.state)
        // It is the tab's home: the tab left the grid, and the window closes it rather than handing it back.
        val panel = store.state.value.panelOf("assistant")!!
        assertTrue(isWindowPanelId(panel.id))
        assertEquals(listOf("settings"), store.state.value.panels.getValue("p1").tabs.map { it.id })
    }

    @Test
    fun `minimize puts the docked Assistant away in a window`() = check(WindowVisualState.Minimized)

    @Test
    fun `maximize turns the docked Assistant into a maximized window`() = check(WindowVisualState.Maximized)

    @Test
    fun `a tab already in a window is left alone`() {
        val store = store()
        assertTrue(detachDockedAssistant(store, windows, "assistant", WindowVisualState.Maximized))
        assertFalse(detachDockedAssistant(store, windows, "assistant", WindowVisualState.Minimized))
        assertEquals(WindowVisualState.Maximized, windows.state.value.windows.values.single().state)
    }

    @Test
    fun `nothing changes when every window slot is taken`() {
        val store = store()
        repeat(MAX_WINDOWS) { windows.open(WindowKind.Explorer) }
        assertFalse(detachDockedAssistant(store, windows, "assistant", WindowVisualState.Minimized))
        assertEquals("p1", store.state.value.panelOf("assistant")!!.id)
    }

    @Test
    fun `an unknown tab is refused`() {
        assertFalse(detachDockedAssistant(store(), windows, "nope", WindowVisualState.Minimized))
        assertNull(windows.state.value.windows.values.firstOrNull())
    }
}
