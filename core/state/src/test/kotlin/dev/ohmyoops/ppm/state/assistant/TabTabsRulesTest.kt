package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The device's half of `list_tabs` / `close_tabs` (`answer-tab-tabs.ts`). */
class TabTabsRulesTest {
    private fun tab(id: String, type: String, sessionId: String? = null, closable: Boolean = true) = WorkspaceTab(
        id, type, id, metadata = if (sessionId != null) JsonObject(mapOf("sessionId" to JsonPrimitive(sessionId))) else JsonObject(emptyMap()), closable = closable,
    )

    private fun blocker(
        tab: WorkspaceTab,
        busy: Set<String> = emptySet(),
        drafts: Set<String> = emptySet(),
        localDraft: Boolean = false,
        terminalSession: String? = null,
        terminalLive: Boolean = false,
        unsaved: String? = null,
    ) = TabTabsRules.closeBlocker(tab, "me", busy, drafts, localDraft, terminalSession, terminalLive, unsaved)

    @Test fun `what keeps a tab open, and what does not`() {
        assertEquals("This tab cannot be closed.", blocker(tab("x", "editor", closable = false)))
        assertEquals("It is the PPM Assistant's tab; only the user closes it.", blocker(tab("x", "assistant")))
        assertEquals("It is the chat that asked; only the user closes it.", blocker(tab("x", "chat", "me")))
        assertNull(blocker(tab("x", "chat", "other")))
        // A draft stored on the server, or one only this device holds, or a new chat's draft by its tab id.
        assertEquals("It has a draft message that was not sent.", blocker(tab("x", "chat", "other"), drafts = setOf("other")))
        assertEquals("It has a draft message that was not sent.", blocker(tab("x", "chat", "other"), localDraft = true))
        assertEquals("It has a draft message that was not sent.", blocker(tab("x", "chat"), drafts = setOf(TabTabsRules.newChatDraftId("x"))))
        assertEquals("__new__:x", TabTabsRules.newChatDraftId("x"))
        // This app keeps a new chat's draft as `__new__` (DraftSync.NEW_CHAT); a chat with a session ignores it.
        assertEquals("It has a draft message that was not sent.", blocker(tab("x", "chat"), drafts = setOf("__new__")))
        assertNull(blocker(tab("x", "chat", "other"), drafts = setOf("__new__")))
        // A terminal: busy by the server's list; one whose id is unknown here only if it has a shell.
        assertEquals("A command is running in this terminal.", blocker(tab("t", "terminal"), busy = setOf("pty-1"), terminalSession = "pty-1"))
        assertNull(blocker(tab("t", "terminal"), busy = setOf("pty-2"), terminalSession = "pty-1"))
        assertEquals("PPM could not tell whether a command runs in this terminal.", blocker(tab("t", "terminal"), terminalLive = true))
        assertNull(blocker(tab("t", "terminal")))
        // Anything else stays open only for unsaved work.
        assertEquals("It has unsaved changes.", blocker(tab("e", "editor"), unsaved = "It has unsaved changes."))
        assertNull(blocker(tab("e", "editor")))
    }

    @Test fun `the listed tabs are flat, with where each sits and which is this chat`() {
        val snapshot = WireJson.parse(
            """{"panels":[
              {"focused":true,"area":"grid","tabs":[
                {"id":"a","type":"chat","title":"Me","project":"app","active":true,"details":{"sessionId":"me"}},
                {"id":"b","type":"editor","title":"x.ts","project":"app","active":false,"details":{"filePath":"src/x.ts"}}]},
              {"focused":false,"tabs":[
                {"id":"c","type":"browser","title":"Docs","project":null,"active":true,"details":{"url":"https://x.test"}}]}
            ]}""",
        ) as JsonObject
        assertEquals(
            WireJson.parse(
                """[
                {"id":"a","type":"chat","title":"Me","project":"app","active":true,"focused":true,"area":"grid","sessionId":"me","thisChat":true},
                {"id":"b","type":"editor","title":"x.ts","project":"app","active":false,"focused":false,"area":"grid","path":"src/x.ts"},
                {"id":"c","type":"browser","title":"Docs","project":null,"active":true,"focused":false,"area":"grid","url":"https://x.test"}
                ]""",
            ),
            TabTabsRules.listedTabs(snapshot, "me"),
        )
    }
}
