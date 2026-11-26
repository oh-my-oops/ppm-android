package dev.ohmyoops.ppm.state.osexplorer

import dev.ohmyoops.ppm.client.FsStat
import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.protocol.HostDirectory
import dev.ohmyoops.ppm.protocol.HostFileEntry
import dev.ohmyoops.ppm.protocol.LocatedPath
import dev.ohmyoops.ppm.protocol.TabOpenAnswer
import dev.ohmyoops.ppm.protocol.TabOpenRequest
import dev.ohmyoops.ppm.protocol.WireJson
import dev.ohmyoops.ppm.state.LocateVerdicts
import dev.ohmyoops.ppm.state.preview.PreviewLoads
import dev.ohmyoops.ppm.state.preview.answerTabOpen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Opening the OS file browser at a folder or a file (79884a1e8, ab6b1a012, ba6407790): the server's
 * locate answers, the batched verdicts, the typed path, the selection once listed, `open_file` on a folder.
 */
class FileBrowserTargetTest {
    @Test
    fun `a locate answer is a folder, a file's folder and the file, or a refusal`() {
        assertEquals(LocatedPath.Found("~/a", true, "/home/u/a", null), LocatedPath.from(WireJson.parse("""{"input":"~/a","ok":true,"kind":"folder","dir":"/home/u/a","select":null}""")))
        assertEquals(LocatedPath.Found("b.mp4", false, "/home/u", "/home/u/b.mp4"), LocatedPath.from(WireJson.parse("""{"input":"b.mp4","ok":true,"kind":"file","dir":"/home/u","select":"/home/u/b.mp4"}""")))
        assertEquals(LocatedPath.Refused("~/.ssh", "PPM does not open ~/.ssh."), LocatedPath.from(WireJson.parse("""{"input":"~/.ssh","ok":false,"error":"PPM does not open ~/.ssh."}""")))
        assertNull(LocatedPath.from(WireJson.parse("""{"input":"x","ok":true,"kind":"socket","dir":"/"}""")))
    }

    @Test
    fun `asks wait to go out together, one request per project, and an answer is kept five minutes`() = runTest {
        var clock = 0L
        val sent = mutableListOf<Pair<List<String>, String?>>()
        val verdicts = LocateVerdicts(this, now = { clock }) { paths, project ->
            sent += paths to project
            paths.map { LocatedPath.Found(it, true, "/x/$it", null) }
        }
        verdicts.request("a/", "p")
        verdicts.request("b/", "p")
        verdicts.request("a/", "p")
        verdicts.request("~/c", null)
        runCurrent()
        assertEquals("nothing goes before the batch closes", 0, sent.size)
        advanceTimeBy(LocateVerdicts.BATCH_DELAY_MS + 1)
        assertEquals(listOf(listOf("a/", "b/") to "p", listOf("~/c") to null), sent)
        assertEquals(LocatedPath.Found("a/", true, "/x/a/", null), verdicts.verdict("a/", "p"))
        assertNull("another project's answer is not this one's", verdicts.verdict("a/", null))
        verdicts.request("a/", "p")
        advanceTimeBy(LocateVerdicts.BATCH_DELAY_MS + 1)
        assertEquals(2, sent.size)
        clock = LocateVerdicts.TTL_MS
        verdicts.request("a/", "p")
        advanceTimeBy(LocateVerdicts.BATCH_DELAY_MS + 1)
        assertEquals(listOf("a/") to "p", sent.last())
    }

    @Test
    fun `a failed ask leaves the path as text`() = runTest {
        val verdicts = LocateVerdicts(this) { _, _ -> throw PpmError.Server(404, "Not found") }
        verdicts.request("a/b/", null)
        advanceTimeBy(LocateVerdicts.BATCH_DELAY_MS + 1)
        assertNull(verdicts.verdict("a/b/", null))
    }

    @Test
    fun `host paths split and compare as the host spells them`() {
        assertEquals("/home/u", HostPaths.parentOf("/home/u/a.txt"))
        assertEquals("/", HostPaths.parentOf("/home"))
        assertNull(HostPaths.parentOf("/"))
        assertEquals("C:\\", HostPaths.parentOf("C:\\Users"))
        assertNull(HostPaths.parentOf("C:\\"))
        assertEquals(true, HostPaths.same("C:\\A\\clip.mp4", "c:\\a\\Clip.MP4"))
        assertEquals(false, HostPaths.same("/a/clip.mp4", "/a/Clip.mp4"))
    }

    private fun stats(vararg entries: FsStat): suspend (String) -> FsStat = { path ->
        entries.firstOrNull { it.path == path } ?: throw PpmError.Server(404, "ENOENT: $path", code = "ENOENT")
    }

    @Test
    fun `a typed path opens a folder, a file's folder with the file, follows links and says why not`() = runTest {
        val stat = stats(
            FsStat("/home/u/docs", "docs", "directory"),
            FsStat("/home/u/docs/a.pdf", "a.pdf", "file"),
            FsStat("/home/u/link", "link", "symlink", target = "docs"),
            FsStat("/home/u/fifo", "fifo", "other"),
        )
        assertEquals(TypedPathResult.Go("/home/u/docs"), resolveTypedPath("/home/u/docs", "/x", stat))
        assertEquals(TypedPathResult.Go("/home/u/docs", "/home/u/docs/a.pdf"), resolveTypedPath(" a.pdf ", "/home/u/docs", stat))
        assertEquals("a link is followed, and kept as typed", TypedPathResult.Go("/home/u/link"), resolveTypedPath("link", "/home/u", stat))
        assertEquals(TypedPathResult.Refused("No folder or file at nope."), resolveTypedPath("nope", "/home/u", stat))
        assertEquals(TypedPathResult.Refused("/home/u/fifo is not a folder or a file PPM can open."), resolveTypedPath("/home/u/fifo", "", stat))
        assertEquals(TypedPathResult.Refused("Type a folder or file path."), resolveTypedPath("  ", "/", stat))
        val denied: suspend (String) -> FsStat = { throw PpmError.Server(403, "no", code = "EDENIED") }
        assertEquals(TypedPathResult.Refused("PPM does not open ~/.ppm."), resolveTypedPath("~/.ppm", "/", denied))
        assertEquals("C:\\Users\\u\\a.txt", typedPathTarget("./a.txt", "C:\\Users\\u\\"))
    }

    private class Memory : KeyValueStore {
        val values = mutableMapOf<String, String>()
        override fun get(key: String) = values[key]
        override fun put(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
    }

    @Test
    fun `a file asked for is selected once listed, in the row's own spelling`() = runTest {
        val answer = CompletableDeferred<HostDirectory>()
        val reader = HostDirectoryReader { _, _ -> answer.await() }
        ExplorerSession(reader, ExplorerPreferences(Memory(), "s."), this, "C:\\a").use { session ->
            runCurrent(); session.show(); runCurrent()
            session.selectWhenListed("C:\\a\\clip.mp4")
            assertEquals(setOf("C:\\a\\clip.mp4"), session.state.value.selection)
            answer.complete(HostDirectory(listOf(HostFileEntry("Clip.MP4", "C:\\a\\Clip.MP4", "file", "file")), "C:\\a", "C:\\", emptyList(), "\\", false))
            runCurrent()
            assertEquals(setOf("C:\\a\\Clip.MP4"), session.state.value.selection)
            assertEquals("C:\\a\\Clip.MP4", session.state.value.anchor)
        }
    }

    @Test
    fun `open_file on a folder opens the file browser and no tab`() = runTest {
        val request = TabOpenRequest.from(WireJson.parse("""{"type":"tab_open","requestId":"q","tool":"open_file","filePath":"/home/u/src","projectName":"p","folder":true}""")) as TabOpenRequest.File
        assertEquals(true, request.folder)
        val opened = mutableListOf<String>()
        val answer = answerTabOpen(request, PreviewLoads(), openFile = { error("no tab") }, openUrl = {}, frame = { "Phone" }, openFolder = { opened += it })
        assertEquals(TabOpenAnswer(opened = true), answer)
        assertEquals(listOf("/home/u/src"), opened)
        val refused = answerTabOpen(request, PreviewLoads(), openFile = { error("no tab") }, openUrl = {}, frame = { "Phone" }, openFolder = { error("the file browser could not open") })
        assertEquals(TabOpenAnswer(opened = false, error = "the file browser could not open"), refused)
    }
}
