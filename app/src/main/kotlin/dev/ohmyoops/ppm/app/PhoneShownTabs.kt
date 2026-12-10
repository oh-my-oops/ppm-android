package dev.ohmyoops.ppm.app

import dev.ohmyoops.ppm.state.workspace.WorkspaceState
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab

/**
 * The chat the phone's Chat area shows: [tab] when it is a chat, otherwise (opened from Chat
 * history or the recents, on no chat of its own) the last chat open. PhoneChatAreaHost draws it
 * and [phoneShownTabs] starts it.
 */
internal fun phoneChatAreaTab(tab: WorkspaceTab?, openTabs: List<WorkspaceTab>): WorkspaceTab? =
    tab?.takeIf { it.type == "chat" } ?: openTabs.lastOrNull { it.type == "chat" }

/**
 * The tabs a phone starts (`syncChats`): the one in front, and the chat its Chat area falls back
 * to, which is often not the one in front (a terminal or another chat is). Left unstarted, that
 * chat had no socket and Send did nothing at all: no session, no error (12-10, on the Oppo).
 */
internal fun phoneShownTabs(state: WorkspaceState): List<WorkspaceTab> =
    listOfNotNull(state.activeGridTab, phoneChatAreaTab(null, state.mergedTabs.map { it.first })).distinctBy { it.id }
