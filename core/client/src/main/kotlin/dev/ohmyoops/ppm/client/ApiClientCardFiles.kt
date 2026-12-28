package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.CardFileInfo
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.coroutineContext

/*
 * A report card's files (`/api/card-files/<id>`, src/server/routes/card-files.ts): PPM's own copy of
 * each, named by an id the server made, never by a path. A server from before card files answers 404,
 * which a caller shows where the file would be.
 */

private fun cardFilePath(id: String) = "/api/card-files/${ApiClient.escape(id)}"

/** `GET /api/card-files/<id>/info`: what the viewer needs, and whether the video's smooth copy is ready. */
suspend fun ApiClient.cardFileInfo(id: String): CardFileInfo =
    CardFileInfo.from(call("GET", "${cardFilePath(id)}/info")) ?: throw PpmError.BadResponse("The file's details could not be read.")

/**
 * The bytes' address (`cardFileUrl`), for the player and downloads. Like the media routes it may
 * carry the token (`?token=`, which this one route takes); the app's media transport moves it into a
 * header before anything is sent, so it is never logged. [download] asks for an attachment, [smooth]
 * for a video's smooth copy.
 */
fun ApiClient.cardFileUrl(id: String, download: Boolean = false, smooth: Boolean = false): HttpUrl {
    val query = buildList {
        if (download) add("download" to "1")
        if (smooth) add("variant" to "smooth")
        if (token.isNotEmpty()) add("token" to token)
    }
    return url(cardFilePath(id), query)
}

/** The whole file, for a card's thumbnail or a picture's viewer: only for a file whose size the caller has checked. */
suspend fun ApiClient.cardFileBytes(id: String): ByteArray = bytes(request("GET", cardFilePath(id)))

/** The bytes as they arrive, given to [consume]; a refusal is read as the server's own message. */
private suspend fun <T> ApiClient.cardFileStream(id: String, consume: suspend (InputStream) -> T): T {
    val response = try {
        PpmHttp.getClient.newCall(request("GET", cardFilePath(id))).await()
    } catch (error: IOException) {
        throw PpmError.Unreachable(describe(error))
    }
    return withContext(Dispatchers.IO) {
        response.use {
            try {
                if (!it.isSuccessful) {
                    ApiClient.unwrap(it.code, it.header("Content-Type"), it.body.string())
                    throw PpmError.BadResponse("The server answered HTTP ${it.code}.")
                }
                it.body.byteStream().use { input -> consume(input) }
            } catch (error: IOException) {
                throw PpmError.Unreachable(describe(error))
            }
        }
    }
}

/**
 * The file written to [target], streamed (a PDF the viewer draws from a file, never held whole in
 * memory). A failure leaves no partial file behind.
 */
suspend fun ApiClient.cardFileToFile(id: String, target: File) {
    try {
        cardFileStream(id) { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    coroutineContext.ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
            }
        }
    } catch (error: Throwable) {
        target.delete()
        throw error
    }
}

/**
 * The file as UTF-8 text, or null once more than [max] bytes have arrived: what is really read is
 * counted, not the size the card names.
 */
suspend fun ApiClient.cardFileText(id: String, max: Long): String? = cardFileStream(id) { input ->
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (output.size() <= max) {
        coroutineContext.ensureActive()
        val read = input.read(buffer)
        if (read < 0) break
        output.write(buffer, 0, read)
    }
    if (output.size() > max) null else output.toString("UTF-8")
}

/** Where the server's viewers can read a card's workbook or document: [projectName] is null for an absolute path. */
data class CardFileTarget(val projectName: String?, val filePath: String) {
    /** PPM's own stored copy, which the viewers refuse (`isPpmCopy`, open-card-file.ts). */
    val isPpmCopy: Boolean get() = projectName == null && PPM_COPY.containsMatchIn(filePath)
}

private val PPM_COPY = Regex("""[\\/]uploads[\\/]card-files[\\/][^\\/]+[\\/]""")

/** `POST /api/card-files/<id>/open`. */
suspend fun ApiClient.cardFileOpen(id: String): CardFileTarget {
    val data = call("POST", "${cardFilePath(id)}/open", body = JsonObject(emptyMap()))
    val path = data["filePath"].string ?: throw PpmError.BadResponse("This file could not be opened")
    return CardFileTarget(data["projectName"].string, path)
}
