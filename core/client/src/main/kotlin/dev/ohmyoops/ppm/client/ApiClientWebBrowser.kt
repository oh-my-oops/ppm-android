package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserCapabilities
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.BufferedSink
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext

/*
 * `/api/web-browser` (`src/server/routes/web-browser.ts`) and the `/ws/web-browser` socket: PPM's
 * own Chrome on the host, streamed to this app as pictures.
 */

/** What the host can offer: a Chrome or Edge, whether it is turned on, and the settings. */
suspend fun ApiClient.webBrowserCapabilities(): WebBrowserCapabilities =
    WebBrowserCapabilities.parse(call("GET", "/api/web-browser/capabilities"))

/** Saves Settings → Web Browser; answers the settings as the server stored them. */
suspend fun ApiClient.saveWebBrowserSettings(settings: WebBrowserSettings): WebBrowserSettings =
    WebBrowserSettings.parse(call("PUT", "/api/web-browser/settings", body = settings.json()))

/** A one-use nonce the socket presents first (`POST /api/web-browser/session`). */
suspend fun ApiClient.webBrowserSessionNonce(): String =
    call("POST", "/api/web-browser/session")["nonce"].string
        ?: throw PpmError.BadResponse("The server sent no browser session.")

/** Starts the browser on the host (`POST /api/web-browser/start`); fails with the server's `code` when it cannot. */
suspend fun ApiClient.startWebBrowser() {
    call("POST", "/api/web-browser/start")
}

/** Closes the browser on the host. */
suspend fun ApiClient.stopWebBrowser() {
    call("POST", "/api/web-browser/stop")
}

/** Wipes its logins, storage, cache, history and downloads. */
suspend fun ApiClient.clearWebBrowserData() {
    call("POST", "/api/web-browser/clear-data")
}

/** A one-use link (a path) for a finished download: a link cannot carry the Authorization header. */
suspend fun ApiClient.webBrowserDownloadTicket(id: String): String =
    call("POST", "/api/web-browser/downloads/${ApiClient.escape(id)}/ticket")["url"].string
        ?: throw PpmError.BadResponse("The server sent no download link.")

/**
 * Fetches the file a ticket names ([ticketPath], as [webBrowserDownloadTicket] answered it) into
 * [out]. The ticket is spent by this request; a spent or expired one answers 410.
 */
suspend fun ApiClient.downloadWebBrowserFile(ticketPath: String, out: OutputStream, onProgress: (Long) -> Unit = {}) = withContext(Dispatchers.IO) {
    val path = ticketPath.substringBefore('?')
    val req = request("GET", path).newBuilder().header("Accept", "application/octet-stream").build()
    val response = try {
        PpmHttp.streamClient.newCall(req).await()
    } catch (error: IOException) {
        throw PpmError.Unreachable(error.message ?: "The download stopped.")
    }
    response.use { res ->
        if (res.code != 200) {
            val text = runCatching { res.body.string() }.getOrDefault("")
            ApiClient.unwrap(res.code, res.header("Content-Type"), text)
            throw PpmError.Server(res.code, "The server answered HTTP ${res.code}.")
        }
        val source = res.body.byteStream()
        val buf = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            coroutineContext.ensureActive()
            val n = source.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            total += n
            onProgress(total)
        }
        out.flush()
    }
}

/**
 * Uploads a file a page's file chooser asked for (`POST /api/web-browser/uploads`): the body is the
 * file itself, its name in `X-File-Name`. Answers the upload's id for `file.choose`.
 */
suspend fun ApiClient.uploadWebBrowserFile(name: String, contentLength: Long, openStream: () -> InputStream): String = withContext(Dispatchers.IO) {
    val callerContext = coroutineContext
    val body = object : RequestBody() {
        override fun contentType() = "application/octet-stream".toMediaType()
        override fun contentLength(): Long = if (contentLength >= 0L) contentLength else -1L
        override fun isOneShot(): Boolean = true
        override fun writeTo(sink: BufferedSink) {
            openStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    callerContext.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    sink.write(buf, 0, n)
                }
            }
        }
    }
    val req = request("POST", "/api/web-browser/uploads", body = body).newBuilder()
        .header("X-File-Name", ApiClient.escape(name))
        .build()
    val response = try {
        PpmHttp.streamClient.newCall(req).await()
    } catch (error: IOException) {
        throw PpmError.Unreachable(error.message ?: "The upload stopped.")
    }
    response.use { res ->
        val text = res.body.string()
        ApiClient.unwrap(res.code, res.header("Content-Type"), text)["id"].string
            ?: throw PpmError.BadResponse("The server sent no upload id.")
    }
}

/** The authenticated `/ws/web-browser?token=…` URL. */
fun ApiClient.webBrowserSocketUrl(): String = socketUrl("/ws/web-browser", emptyList())

/** Opens `/ws/web-browser` without an `Origin` header; the first message must be the nonce. */
fun ApiClient.openWebBrowserSocket(listener: WebSocketListener): WebSocket {
    val req = Request.Builder()
        .url(webBrowserSocketUrl())
        .header("x-ppm-client", PpmHttp.CLIENT_NAME)
        .build()
    return PpmHttp.socketClient.newWebSocket(req, listener)
}
