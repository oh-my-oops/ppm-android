package dev.ohmyoops.ppm.app.ui

import android.content.ClipDescription
import android.net.Uri
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.PlatformTextInputSession
import androidx.test.core.app.ApplicationProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a message box does with a picture its keyboard sends (Gboard's clipboard strip, a sticker or GIF). */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeyboardImageCommitTest {
    private val picture = Uri.parse("content://keyboard.test/clip/1")
    private val copy = Uri.parse("file:///cache/keyboard-images/1.png")

    private fun info(type: String) = InputContentInfoCompat(picture, ClipDescription("clip", arrayOf(type)), null)

    private fun commit(
        received: MutableList<Uri>,
        grant: (InputContentInfoCompat, Int) -> Boolean = { _, _ -> true },
        prepare: (Uri) -> Uri? = { copy },
    ) = KeyboardImageCommit(grant = grant, prepare = prepare) { received += it }

    @Test
    fun `a picture is copied, attached and accepted`() {
        val received = mutableListOf<Uri>()
        val read = mutableListOf<Uri>()

        val accepted = commit(received, prepare = { read += it; copy }).commit(info("image/png"), 0)

        assertTrue(accepted)
        assertEquals(listOf(picture), read)
        assertEquals(listOf(copy), received)
    }

    @Test
    fun `content that is not a picture is refused and attaches nothing`() {
        val received = mutableListOf<Uri>()

        assertFalse(commit(received).commit(info("text/plain"), 0))
        assertTrue(received.isEmpty())
    }

    @Test
    fun `a picture that cannot be read is refused so the keyboard can fall back`() {
        val received = mutableListOf<Uri>()

        assertFalse(commit(received, prepare = { null }).commit(info("image/png"), 0))
        assertTrue(received.isEmpty())
    }

    @Test
    fun `a permission the keyboard will not give attaches nothing`() {
        val received = mutableListOf<Uri>()

        assertFalse(commit(received, grant = { _, _ -> false }).commit(info("image/gif"), 0))
        assertTrue(received.isEmpty())
    }

    /** The field's own request, run through the interceptor: what the keyboard would be handed. */
    private fun connectionThrough(interceptor: KeyboardImageInterceptor, editor: EditorInfo): InputConnection {
        val view = View(ApplicationProvider.getApplicationContext())
        val field = object : PlatformTextInputMethodRequest {
            override fun createInputConnection(outAttributes: EditorInfo): InputConnection = BaseInputConnection(view, false)
        }
        class Started(val request: PlatformTextInputMethodRequest) : Exception()
        val session = object : PlatformTextInputSession {
            override val view: View = view
            override suspend fun startInputMethod(request: PlatformTextInputMethodRequest): Nothing = throw Started(request)
        }
        val started = runBlocking { runCatching { interceptor.interceptStartInputMethod(field, session) }.exceptionOrNull() as Started }
        return started.request.createInputConnection(editor)
    }

    @Test
    fun `the keyboard is told the box takes pictures, and a picture it sends is attached`() {
        val received = mutableListOf<Uri>()
        val editor = EditorInfo()

        val connection = connectionThrough(KeyboardImageInterceptor(commit(received)), editor)

        assertTrue("image/*" in EditorInfoCompat.getContentMimeTypes(editor))
        val sent = InputContentInfo(picture, ClipDescription("clip", arrayOf("image/png")))
        assertTrue(connection.commitContent(sent, 0, null))
        assertEquals(listOf(copy), received)
    }

    @Test
    fun `with nowhere to attach to the keyboard is told nothing`() {
        val editor = EditorInfo()

        connectionThrough(KeyboardImageInterceptor(commit(mutableListOf()), enabled = { false }), editor)

        assertEquals(0, EditorInfoCompat.getContentMimeTypes(editor).size)
        assertNull(editor.contentMimeTypes)
    }
}
