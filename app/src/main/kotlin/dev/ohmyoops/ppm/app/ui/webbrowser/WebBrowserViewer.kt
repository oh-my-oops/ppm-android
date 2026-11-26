package dev.ohmyoops.ppm.app.ui.webbrowser

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserClientMessage
import dev.ohmyoops.ppm.state.webbrowser.LatestFrameDecoder
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One view of PPM's browser (`use-web-browser-connection.ts`): the [session], JPEG pictures decoded
 * newest first on a background thread into [picture], page sound to the speaker, and what the page
 * copied onto this device's clipboard. The UI only collects [picture] and the session's state.
 */
internal class WebBrowserViewer(api: ApiClient, context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val clipboard = context.applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    private val audio = WebBrowserAudio()
    private val pictures = MutableStateFlow<ImageBitmap?>(null)

    /** The newest picture shown, null before the first. */
    val picture: StateFlow<ImageBitmap?> = pictures.asStateFlow()

    @Volatile
    var muted = false

    val session: WebBrowserSession = WebBrowserSession(
        api,
        scope,
        onPicture = { decoder.push(it) },
        onSound = { if (!muted) audio.push(it) },
        onClipboard = { text ->
            scope.launch(Dispatchers.Main) {
                runCatching { clipboard?.setPrimaryClip(ClipData.newPlainText("Browser", text)) }
            }
        },
    )

    private val decoder: LatestFrameDecoder<ImageBitmap> = LatestFrameDecoder(
        scope,
        decode = { f -> BitmapFactory.decodeByteArray(f.payload, f.offset, f.length)?.asImageBitmap() },
        show = { image, _ -> pictures.value = image },
        ack = { seq -> session.send(WebBrowserClientMessage.FrameAck(seq)) },
    )

    /** What this device's clipboard holds as text, for Ctrl+V; null when it holds none. */
    fun clipboardText(context: Context): String? =
        clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()

    fun dispose() {
        session.close()
        audio.close()
        scope.cancel()
    }
}
