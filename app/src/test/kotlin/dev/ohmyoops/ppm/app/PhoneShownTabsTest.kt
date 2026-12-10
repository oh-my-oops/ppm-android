package dev.ohmyoops.ppm.app

import dev.ohmyoops.ppm.state.workspace.WorkspacePanel
import dev.ohmyoops.ppm.state.workspace.WorkspaceState
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which tabs a phone starts, and which chat its Chat area shows (12-10: Send there did nothing). */
class PhoneShownTabsTest {
    private val olderChat = WorkspaceTab(id = "chat-1", type = "chat", title = "Older chat")
    private val newChat = WorkspaceTab(id = "chat-2", type = "chat", title = "New Chat")
    private val terminal = WorkspaceTab(id = "term-1", type = "terminal", title = "Terminal")

    private fun state(vararg tabs: WorkspaceTab, active: WorkspaceTab) = WorkspaceState(
        panels = mapOf("main" to WorkspacePanel(id = "main", tabs = tabs.toList(), activeTabId = active.id)),
        grid = listOf(listOf("main")),
        focusedPanelId = "main",
    )

    @Test
    fun `the Chat area opened on no chat shows the last chat open`() {
        val open = listOf(olderChat, terminal, newChat)
        assertEquals(newChat, phoneChatAreaTab(null, open))
        assertEquals(newChat, phoneChatAreaTab(terminal, open))
        assertEquals(olderChat, phoneChatAreaTab(olderChat, open))
        assertEquals(null, phoneChatAreaTab(null, listOf(terminal)))
    }

    @Test
    fun `the chat the Chat area falls back to is started beside another chat in front`() {
        // Chat history from the older chat: the area shows the new one, which must have its socket.
        assertEquals(listOf(olderChat, newChat), phoneShownTabs(state(olderChat, newChat, active = olderChat)))
    }

    @Test
    fun `the chat the Chat area falls back to is started beside a terminal in front`() {
        assertEquals(listOf(terminal, newChat), phoneShownTabs(state(olderChat, newChat, terminal, active = terminal)))
    }

    @Test
    fun `the chat in front that is also the last one is started once`() {
        assertEquals(listOf(newChat), phoneShownTabs(state(olderChat, newChat, active = newChat)))
    }

    @Test
    fun `with no chat open only the tab in front is started`() {
        assertEquals(listOf(terminal), phoneShownTabs(state(terminal, active = terminal)))
    }
}
