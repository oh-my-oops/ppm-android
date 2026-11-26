package dev.ohmyoops.ppm.state

import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.AgentRunningEntry
import dev.ohmyoops.ppm.protocol.AgentTranscriptFrame
import dev.ohmyoops.ppm.protocol.SessionFileChange
import dev.ohmyoops.ppm.protocol.SessionFileChangesPush
import dev.ohmyoops.ppm.protocol.SessionInfo
import dev.ohmyoops.ppm.protocol.SessionTag
import dev.ohmyoops.ppm.protocol.SessionUnread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

/**
 * `/ws/global` frames into running and unread sessions, without a server
 * (`PPMSelfTest/GlobalEventsTests.swift`). No project is set, so nothing here reaches the network.
 */
class GlobalEventsTest {
    private fun events() = GlobalEvents(ApiClient("http://ppm.test".toHttpUrl(), "t"), CoroutineScope(Job()))

    @Test
    fun `an unread grows by one per -1 and keeps what a later frame leaves out`() {
        val e = events()
        e.handle(json("""{"type":"session:unread_changed","sessionId":"s","unreadCount":-1,"unreadType":"question","projectName":"app","sessionTitle":"Fix it"}"""))
        e.handle(json("""{"type":"session:unread_changed","sessionId":"s","unreadCount":-1,"unreadType":"done","projectName":"","sessionTitle":null}"""))
        assertEquals(SessionUnread("done", 2, "app", "Fix it"), e.unread.value["s"])
        e.handle(json("""{"type":"session:unread_changed","sessionId":"s","unreadCount":5,"unreadType":"","projectName":"app"}"""))
        assertEquals(5, e.unread.value["s"]?.count)
        assertEquals("done", e.unread.value["s"]?.type)
        e.handle(json("""{"type":"session:unread_changed","sessionId":"s","unreadCount":0,"unreadType":null,"projectName":""}"""))
        assertNull("a read session is still unread", e.unread.value["s"])
    }

    @Test
    fun `a hand-made unread stays sticky through later broadcasts`() {
        val e = events()
        e.handle(json("""{"type":"session:unread_changed","sessionId":"s","unreadCount":1,"unreadType":"done","projectName":"app","manual":true}"""))
        e.handle(json("""{"type":"session:unread_changed","sessionId":"s","unreadCount":-1,"unreadType":"done","projectName":"app"}"""))
        assertEquals(true, e.unread.value["s"]?.manual)
    }

    @Test
    fun `the chat in front loses its unread at once, unless it was marked by hand`() {
        val e = events()
        e.isShown = { it == "front" }
        e.handle(json("""{"type":"session:unread_changed","sessionId":"front","unreadCount":-1,"unreadType":"done","projectName":"app"}"""))
        e.handle(json("""{"type":"session:unread_changed","sessionId":"back","unreadCount":-1,"unreadType":"done","projectName":"app"}"""))
        assertNull("the chat in front is unread", e.unread.value["front"])
        assertNotNull("a chat in the back was cleared", e.unread.value["back"])
        e.handle(json("""{"type":"session:unread_changed","sessionId":"front","unreadCount":1,"unreadType":"done","projectName":"app","manual":true}"""))
        assertNotNull("a hand-made unread was cleared while in front", e.unread.value["front"])
        e.seen("front")
        assertNotNull("being seen cleared a hand-made unread", e.unread.value["front"])
        e.markRead("front")
        assertNull("picking the chat did not clear it", e.unread.value["front"])
    }

    @Test
    fun `phases mark sessions running, and a migrated id is let go`() {
        val e = events()
        e.handle(json("""{"type":"session:phase_changed","sessionId":"a","phase":"thinking","projectName":"app"}"""))
        e.handle(json("""{"type":"session:phase_changed","sessionId":"b","phase":"streaming","projectName":"app"}"""))
        assertEquals(setOf("a", "b"), e.running.value)
        e.handle(json("""{"type":"session:phase_changed","sessionId":"a","phase":"idle","projectName":"app"}"""))
        e.handle(json("""{"type":"session:migrated","oldSessionId":"b","newSessionId":"c"}"""))
        assertEquals(emptySet<String>(), e.running.value)
        e.handle(json("""{"type":"file:changed","projectName":"app","path":"a.ts"}"""))
        assertEquals(emptySet<String>(), e.running.value)
    }

    @Test
    fun `agent frames reach whoever listens, and nothing is sent before the socket is ready`() {
        val e = events()
        val frames = mutableListOf<AgentTranscriptFrame>()
        var readies = 0
        val stopFrames = e.onAgentFrame { frames += it }
        e.onGlobalReady { readies++ }
        assertEquals(false, e.sendIfOpen("""{"type":"agent-activity:subscribe"}"""))
        e.handle(json("""{"type":"agent-activity","subId":"aa-1","running":[{"memberName":"tester","lastWriteAt":5}]}"""))
        e.handle(json("""{"type":"agent-transcript:error","subId":"ats-1","code":"limit"}"""))
        assertEquals(
            listOf(
                AgentTranscriptFrame.Activity("aa-1", listOf(AgentRunningEntry(null, "tester", 5, null))),
                AgentTranscriptFrame.Error("ats-1", "limit"),
            ),
            frames,
        )
        stopFrames()
        e.handle(json("""{"type":"agent-transcript:error","subId":"ats-1","code":"limit"}"""))
        assertEquals(2, frames.size)
        e.handle(json("""{"type":"global_ready"}"""))
        assertEquals(1, readies)
    }

    @Test
    fun `a session's pushed rows reach whoever listens, read like a list's`() {
        val e = events()
        val pushes = mutableListOf<SessionFileChangesPush>()
        e.onSessionFileChanges = { pushes += it }
        e.handle(json("""{"type":"session:file-changes","projectName":"app","sessionId":"s1","files":[{"path":"/p/a.ts","status":"added","additions":2,"version":"v3"},{"status":"modified"}],"gone":["/p/b.ts",3]}"""))
        // A frame naming no session is nobody's.
        e.handle(json("""{"type":"session:file-changes","projectName":"app","files":[],"gone":[]}"""))
        assertEquals(
            listOf(SessionFileChangesPush("app", "s1", listOf(SessionFileChange("/p/a.ts", SessionFileChange.Status.ADDED, 2, version = "v3")), listOf("/p/b.ts"))),
            pushes,
        )
    }

    @Test
    fun `a write to a repository names its project`() {
        val e = events()
        val changed = mutableListOf<String>()
        e.onGitChanged = { changed += it }
        e.handle(json("""{"type":"git:changed","projectName":"app","repo":"/w/app"}"""))
        e.handle(json("""{"type":"git:commit-draft","projectName":"app","repo":"/w/app","message":"x","updatedAt":null}"""))
        assertEquals(listOf("app"), changed)
    }

    @Test
    fun `a file changed and a file list rebuilt are told apart, with their project`() {
        val e = events()
        val heard = mutableListOf<String>()
        e.onFileChanged = { project, path -> heard += "changed $project $path" }
        e.onIndexChanged = { heard += "rebuilt $it" }
        e.handle(json("""{"type":"file:changed","projectName":"app","path":"src/a.ts"}"""))
        e.handle(json("""{"type":"files:index-changed","projectName":"app"}"""))
        e.handle(json("""{"type":"file:changed","path":"no-project.ts"}"""))
        e.handle(json("""{"type":"file:changed","projectName":"app"}"""))
        assertEquals(listOf("changed app src/a.ts", "rebuilt app", "changed app null"), heard)
    }
}

class SessionSearchTest {
    @Test
    fun `with nothing typed, the shared page, pinned first, under its tag chip`() {
        val list = HistoryList(ApiClient("http://127.0.0.1:9".toHttpUrl(), ""), "p", CoroutineScope(Job()))
        val old = SessionInfo("old", "claude", "Old", updatedAt = Instant.ofEpochSecond(1))
        val new = SessionInfo("new", "claude", "New", updatedAt = Instant.ofEpochSecond(2))
        val pinned = SessionInfo(
            "pinned", "claude", "Pinned",
            pinned = true, tag = SessionTag.from(json("""{"id":1,"name":"Todo","color":"#ff0000"}""")),
        )
        val all = list.sessions(listOf(old, pinned, new))
        assertEquals(listOf("pinned", "new", "old"), all.map { it.id })
        assertEquals(true, list.hasMore(shared = true))
        list.tag = 1
        assertEquals(listOf("pinned"), list.shown(all).map { it.id })
    }
}
