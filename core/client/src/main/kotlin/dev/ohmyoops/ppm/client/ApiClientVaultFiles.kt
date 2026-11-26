package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.VaultAttachmentMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/*
 * Files attached to a Secure or Sealed vault item (`vault-client.ts`): upload, open, rename,
 * delete. A file's bytes are only ever held by the caller that asked for them; nothing here keeps
 * one, and a password sent is handed to [TraceRedactor.Global] like every other vault password.
 */

private fun filePath(id: String) = "/api/vault/files/${ApiClient.escape(id)}"

/** A decrypted file, for this screen only. */
class VaultFileContent(val bytes: ByteArray, val fileName: String, val type: String)

/** `fileNameOf`: the original name from `Content-Disposition: …; filename*=UTF-8''…`, else "file". */
fun vaultFileNameOf(header: String?): String {
    val m = header?.let { Regex("""filename\*=UTF-8''([^;]+)""", RegexOption.IGNORE_CASE).find(it) } ?: return "file"
    // `decodeURIComponent`: a bad escape or bytes that are not UTF-8 throw, and the name is "file".
    val raw = m.groupValues[1]
    val out = java.io.ByteArrayOutputStream()
    var i = 0
    while (i < raw.length) {
        val c = raw[i]
        if (c == '%') {
            val byte = raw.substring(i + 1, minOf(i + 3, raw.length)).takeIf { it.length == 2 }?.toIntOrNull(16) ?: return "file"
            out.write(byte)
            i += 3
        } else {
            out.write(c.toString().toByteArray(Charsets.UTF_8))
            i++
        }
    }
    val decoder = Charsets.UTF_8.newDecoder()
        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
    return try {
        decoder.decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString().ifEmpty { "file" }
    } catch (_: java.nio.charset.CharacterCodingException) {
        "file"
    }
}

/**
 * `POST /api/vault/items/:id/files`, multipart: `file`, `handle`, `label?`, `password?`. The server
 * decides the type from the bytes; [mimeType] is only what the picker said.
 */
suspend fun ApiClient.vaultUploadFile(itemId: String, bytes: ByteArray, fileName: String, mimeType: String, label: String?, password: String?): VaultAttachmentMeta? {
    val form = MultipartBody.Builder().setType(MultipartBody.FORM)
        .addFormDataPart("file", fileName.replace("\r", "").replace("\n", ""), bytes.toRequestBody(mimeType.toMediaType()))
        .addFormDataPart("handle", VAULT_SETTINGS_HANDLE)
    if (!label.isNullOrBlank()) form.addFormDataPart("label", label)
    if (!password.isNullOrEmpty()) {
        TraceRedactor.Global.remember(password)
        form.addFormDataPart("password", password)
    }
    val request = request("POST", "/api/vault/items/${ApiClient.escape(itemId)}/files", body = form.build())
    return VaultAttachmentMeta.from(send(PpmHttp.client, request))
}

/** `POST /api/vault/files/:id/content`: the decrypted file. A POST, so a password is never part of a URL. */
suspend fun ApiClient.vaultOpenFile(fileId: String, password: String?, download: Boolean = false): VaultFileContent {
    val body = buildJsonObject {
        put("handle", VAULT_SETTINGS_HANDLE)
        if (!password.isNullOrEmpty()) {
            TraceRedactor.Global.remember(password)
            put("password", password)
        }
        if (download) put("download", true)
    }
    val request = request("POST", "${filePath(fileId)}/content", body = body.toString().toRequestBody("application/json".toMediaType()))
    val response = try {
        PpmHttp.client.newCall(request).await()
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
                VaultFileContent(it.body.bytes(), vaultFileNameOf(it.header("Content-Disposition")), it.header("Content-Type").orEmpty().substringBefore(';').trim())
            } catch (error: IOException) {
                throw PpmError.Unreachable(describe(error))
            }
        }
    }
}

/** `PATCH /api/vault/files/:id` `{ label, password?, handle }`. */
suspend fun ApiClient.vaultRenameFile(fileId: String, label: String, password: String?) {
    call(
        "PATCH",
        filePath(fileId),
        body = buildJsonObject {
            put("label", label)
            put("handle", VAULT_SETTINGS_HANDLE)
            if (!password.isNullOrEmpty()) {
                TraceRedactor.Global.remember(password)
                put("password", password)
            }
        },
    )
}

/** `POST /api/vault/files/:id/delete` `{ password?, handle }`. */
suspend fun ApiClient.vaultDeleteFile(fileId: String, password: String?) {
    call(
        "POST",
        "${filePath(fileId)}/delete",
        body = buildJsonObject {
            put("handle", VAULT_SETTINGS_HANDLE)
            if (!password.isNullOrEmpty()) {
                TraceRedactor.Global.remember(password)
                put("password", password)
            }
        },
    )
}
