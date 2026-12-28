package dev.ohmyoops.ppm.state.assistant

import dev.ohmyoops.ppm.client.KeyValueStore
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.protocol.CardFile
import dev.ohmyoops.ppm.protocol.CardFileInfo
import dev.ohmyoops.ppm.protocol.CardFileKind
import dev.ohmyoops.ppm.protocol.CardFileSmoothState
import dev.ohmyoops.ppm.state.media.QualityToggleState
import dev.ohmyoops.ppm.state.media.VIDEO_QUALITY_KEY
import dev.ohmyoops.ppm.state.media.VideoQuality
import dev.ohmyoops.ppm.state.media.readVideoQuality
import dev.ohmyoops.ppm.state.media.writeVideoQuality
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A report card's files row and viewer (web 29b736adb, 5f345b46d): what each shows and which copy plays. */
class CardFileViewTest {
    private fun file(kind: CardFileKind, size: Long = 10) = CardFile("0123456789abcdef0123456789abcdef", "f", size, kind, "x", "s")

    @Test
    fun `each kind's Open, and a thumbnail only for a small picture`() {
        assertEquals("Play", cardFileOpenLabel(CardFileKind.VIDEO))
        assertEquals("View", cardFileOpenLabel(CardFileKind.PDF))
        assertEquals("Open", cardFileOpenLabel(CardFileKind.IMAGE))
        assertEquals("Open", cardFileOpenLabel(CardFileKind.AUDIO))
        assertNull(cardFileOpenLabel(CardFileKind.OTHER))
        assertTrue(cardFileShowsThumbnail(file(CardFileKind.IMAGE, 8L * 1024 * 1024)))
        assertFalse(cardFileShowsThumbnail(file(CardFileKind.IMAGE, 8L * 1024 * 1024 + 1)))
        assertFalse(cardFileShowsThumbnail(file(CardFileKind.VIDEO)))
        assertFalse(cardFileShowsThumbnail(file(CardFileKind.AUDIO)))
        assertTrue(cardFileShowsAudioPlayer(file(CardFileKind.AUDIO)))
        assertFalse(cardFileShowsAudioPlayer(file(CardFileKind.VIDEO)))
        assertFalse(cardFileShowsAudioPlayer(file(CardFileKind.IMAGE)))
        assertFalse(cardFileShowsAudioPlayer(file(CardFileKind.OTHER)))
    }

    @Test
    fun `Smooth plays only once the copy is ready, and the toggle shows only where there is or will be one`() {
        assertEquals(VideoQuality.SMOOTH, cardFilePlaying(VideoQuality.SMOOTH, CardFileSmoothState.READY))
        assertEquals(VideoQuality.ORIGINAL, cardFilePlaying(VideoQuality.SMOOTH, CardFileSmoothState.PENDING))
        assertEquals(VideoQuality.ORIGINAL, cardFilePlaying(VideoQuality.SMOOTH, CardFileSmoothState.NONE))
        assertEquals(VideoQuality.ORIGINAL, cardFilePlaying(VideoQuality.ORIGINAL, CardFileSmoothState.READY))
        val video = file(CardFileKind.VIDEO)
        assertEquals(QualityToggleState(VideoQuality.SMOOTH, smoothPending = true), cardFileQualityToggle(video, CardFileSmoothState.PENDING, VideoQuality.SMOOTH))
        assertEquals(QualityToggleState(VideoQuality.ORIGINAL, smoothPending = false), cardFileQualityToggle(video, CardFileSmoothState.READY, VideoQuality.ORIGINAL))
        assertNull(cardFileQualityToggle(video, CardFileSmoothState.NONE, VideoQuality.SMOOTH))
        assertNull(cardFileQualityToggle(file(CardFileKind.IMAGE), CardFileSmoothState.READY, VideoQuality.SMOOTH))
        assertEquals("Smooth copy, about 4 Mbit/s", cardFileSubtitle(video, VideoQuality.SMOOTH))
        assertEquals("10 B · original, as the manager attached it", cardFileSubtitle(video, VideoQuality.ORIGINAL))
    }

    @Test
    fun `a phone starts on Smooth and a tablet on Original until this device chooses`() {
        val values = mutableMapOf<String, String>()
        val store = object : KeyValueStore {
            override fun get(key: String) = values[key]
            override fun put(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
        }
        assertEquals(VideoQuality.SMOOTH, readVideoQuality(store, mobile = true))
        assertEquals(VideoQuality.ORIGINAL, readVideoQuality(store, mobile = false))
        assertEquals(VideoQuality.SMOOTH, readVideoQuality(null, mobile = true))
        writeVideoQuality(store, VideoQuality.ORIGINAL)
        assertEquals("original", values[VIDEO_QUALITY_KEY])
        assertEquals(VideoQuality.ORIGINAL, readVideoQuality(store, mobile = true))
        values[VIDEO_QUALITY_KEY] = "best"
        assertEquals(VideoQuality.ORIGINAL, readVideoQuality(store, mobile = false))
    }

    @Test
    fun `a card-file link names the viewer's file and nothing else`() {
        val id = "0123456789abcdef0123456789abcdef"
        assertEquals(id, dev.ohmyoops.ppm.state.workspace.parsePpmLink("ppm://host:8080/card-file/$id")!!.state.cardFileId)
        assertEquals(id, dev.ohmyoops.ppm.state.workspace.cardFileIdFromLocation("/card-file/$id/"))
        assertNull(dev.ohmyoops.ppm.state.workspace.cardFileIdFromLocation("/card-file/" + id.uppercase()))
        assertNull(dev.ohmyoops.ppm.state.workspace.cardFileIdFromLocation("/card-file/$id/x"))
        val link = dev.ohmyoops.ppm.state.workspace.parsePpmLink("ppm://host/card-file/../etc")!!
        assertNull(link.state.cardFileId)
        assertNull(link.state.projectName)
    }

    @Test
    fun `the viewer asks again every five seconds while the smooth copy is made, then stops`() = runTest {
        val video = file(CardFileKind.VIDEO)
        val answers = ArrayDeque(listOf(CardFileSmoothState.PENDING, CardFileSmoothState.PENDING, CardFileSmoothState.READY))
        val asked = mutableListOf<Long>()
        val states = cardFileViewStates({ asked += currentTime; CardFileInfo(video, null, answers.removeFirst()) }).toList()
        assertEquals(listOf(0L, 5_000L, 10_000L), asked)
        assertEquals(
            listOf(
                CardFileViewState.Loading,
                CardFileViewState.Ready(video, CardFileSmoothState.PENDING),
                CardFileViewState.Ready(video, CardFileSmoothState.PENDING),
                CardFileViewState.Ready(video, CardFileSmoothState.READY),
            ),
            states,
        )
    }

    @Test
    fun `a first read that fails is the viewer's error, a later one only stops the asking`() = runTest {
        val gone = cardFileViewStates({ throw PpmError.Server(404, "This file is no longer kept (files stay 30 days)") }).toList()
        assertEquals(listOf(CardFileViewState.Loading, CardFileViewState.Failed("This file is no longer kept (files stay 30 days)")), gone)
        val video = file(CardFileKind.VIDEO)
        var n = 0
        val later = cardFileViewStates({ if (n++ == 0) CardFileInfo(video, null, CardFileSmoothState.PENDING) else throw PpmError.Unreachable("x") }).toList()
        assertEquals(listOf(CardFileViewState.Loading, CardFileViewState.Ready(video, CardFileSmoothState.PENDING)), later)
        // A picture or a light video has no copy to wait for: one read.
        n = 0
        assertEquals(2, cardFileViewStates({ n++; CardFileInfo(file(CardFileKind.IMAGE), null, CardFileSmoothState.NONE) }).toList().size)
        assertEquals(1, n)
    }

    private fun view(name: String, size: Long = 10, kind: CardFileKind = CardFileKind.OTHER) =
        cardFileView(file(kind, size).copy(name = name))

    @Test
    fun `a file the server calls other is classified by its name`() {
        assertEquals(CardFileView(CardFileViewMode.MARKDOWN), view("Report.MD"))
        assertEquals(CardFileView(CardFileViewMode.CODE, "kotlin"), view("src/A.kt"))
        assertEquals(CardFileView(CardFileViewMode.CODE, ""), view("notes.txt"))
        assertEquals(CardFileView(CardFileViewMode.CODE, "html"), view("page.html"))
        assertEquals(CardFileView(CardFileViewMode.CODE, "xml"), view("logo.svg"))
        assertEquals(CardFileView(CardFileViewMode.CODE, "docker"), view("C:\\x\\Dockerfile"))
        assertEquals(CardFileView(CardFileViewMode.CODE, "dotenv"), view(".env.local"))
        assertEquals(CardFileView(CardFileViewMode.SHEET), view("b.xlsm"))
        assertEquals(CardFileView(CardFileViewMode.DOCUMENT), view("c.docx"))
        for (name in listOf("a.bin", "a.doc", "noext", ".hidden", "a.constructor", "x.toString")) {
            assertEquals(CardFileView(CardFileViewMode.NONE), view(name))
        }
    }

    @Test
    fun `the server's kind wins over the name`() {
        assertEquals(CardFileViewMode.PDF, view("a.md", kind = CardFileKind.PDF).mode)
        assertEquals(CardFileViewMode.IMAGE, view("a.svg", kind = CardFileKind.IMAGE).mode)
        assertEquals(CardFileViewMode.NONE, view("a.txt", kind = CardFileKind.AUDIO).mode)
    }

    @Test
    fun `over the cap is download only`() {
        val tooLarge = CardFileView(CardFileViewMode.NONE, tooLarge = true)
        assertEquals(CardFileViewMode.CODE, view("a.log", CARD_TEXT_PREVIEW_MAX_BYTES).mode)
        assertEquals(tooLarge, view("a.log", CARD_TEXT_PREVIEW_MAX_BYTES + 1))
        assertEquals(CardFileViewMode.DOCUMENT, view("a.docx", CARD_OFFICE_PREVIEW_MAX_BYTES).mode)
        assertEquals(tooLarge, view("a.docx", CARD_OFFICE_PREVIEW_MAX_BYTES + 1))
    }
}
