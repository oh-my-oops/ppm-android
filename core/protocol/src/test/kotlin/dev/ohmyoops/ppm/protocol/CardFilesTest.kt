package dev.ohmyoops.ppm.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Files on report cards (web 29b736adb, 5f345b46d): the card's `payload.files` and `/api/card-files/<id>/info`. */
class CardFilesTest {
    private val id = "0123456789abcdef0123456789abcdef"

    private fun card(payload: String) = AssistantCard.from(
        WireJson.parse("""{"id":"c","kind":"done","title":"t","body":"","status":"open","createdAt":1,"updatedAt":1,"payload":$payload}"""),
    )!!

    @Test
    fun `a report card's files are read in order with their kind, and an older server's card has none`() {
        val files = card(
            """{"files":[
              |{"id":"$id","name":"clip.mp4","size":87031808,"kind":"video","mime":"video/mp4","sha256":"ab","future":1},
              |{"id":"${id.reversed()}","name":"shot.png","size":120,"kind":"image","mime":"image/png","sha256":"cd"},
              |{"id":"ffffffffffffffffffffffffffffffff","name":"a.zip","size":5,"kind":"archive","mime":"application/zip"}]}""".trimMargin(),
        ).payload.files
        assertEquals(listOf("clip.mp4", "shot.png", "a.zip"), files.map { it.name })
        assertEquals(CardFile(id, "clip.mp4", 87031808, CardFileKind.VIDEO, "video/mp4", "ab"), files[0])
        assertEquals(CardFileKind.IMAGE, files[1].kind)
        // A kind this app does not know is offered as a download only.
        assertEquals(CardFileKind.OTHER, files[2].kind)
        assertTrue(card("{}").payload.files.isEmpty())
        assertTrue(card("""{"files":"not a list"}""").payload.files.isEmpty())
    }

    @Test
    fun `an entry without an id of PPM's shape is left off, since the id goes into an address`() {
        val files = card(
            """{"files":[{"name":"x"},{"id":"../../etc/passwd","name":"p"},{"id":"${id.uppercase()}","name":"u"},{"id":"$id","name":"","size":-3}]}""",
        ).payload.files
        assertEquals(1, files.size)
        assertEquals("file", files[0].name)
        assertEquals(0L, files[0].size)
        assertEquals("application/octet-stream", files[0].mime)
    }

    @Test
    fun `the viewer's info carries the smooth copy's state, none when an older server says nothing`() {
        val info = CardFileInfo.from(WireJson.parse("""{"file":{"id":"$id","name":"c.mov","size":1,"kind":"video","mime":"video/quicktime"},"createdAt":7,"smooth":"pending"}"""))!!
        assertEquals("c.mov", info.file.name)
        assertEquals(7L, info.createdAt)
        assertEquals(CardFileSmoothState.PENDING, info.smooth)
        assertEquals(CardFileSmoothState.READY, CardFileInfo.from(WireJson.parse("""{"file":{"id":"$id"},"smooth":"ready"}"""))!!.smooth)
        assertEquals(CardFileSmoothState.NONE, CardFileInfo.from(WireJson.parse("""{"file":{"id":"$id"}}"""))!!.smooth)
        assertEquals(CardFileSmoothState.NONE, CardFileInfo.from(WireJson.parse("""{"file":{"id":"$id"},"smooth":"later"}"""))!!.smooth)
        assertNull(CardFileInfo.from(WireJson.parse("""{"smooth":"ready"}""")))
    }

    @Test
    fun `an audio card file is read as AUDIO with its MIME type`() {
        val files = card(
            """{"files":[
              |{"id":"$id","name":"take-3.wav","size":1200000,"kind":"audio","mime":"audio/wav","sha256":"a1"},
              |{"id":"${id.reversed()}","name":"voice.ogg","size":48000,"kind":"audio","mime":"audio/ogg","sha256":"a2"}]}""".trimMargin(),
        ).payload.files
        assertEquals(2, files.size)
        assertEquals(CardFile(id, "take-3.wav", 1200000, CardFileKind.AUDIO, "audio/wav", "a1"), files[0])
        assertEquals(CardFileKind.AUDIO, files[1].kind)
        assertEquals("audio/ogg", files[1].mime)
    }

    @Test
    fun `sizes read as a card shows them`() {
        assertEquals("90 B", formatCardFileSize(90))
        assertEquals("812 KB", formatCardFileSize(812 * 1024 + 100))
        assertEquals("27.4 MB", formatCardFileSize((27.4 * 1024 * 1024).toLong()))
        assertEquals("1.50 GB", formatCardFileSize(3L * 512 * 1024 * 1024))
    }
}
