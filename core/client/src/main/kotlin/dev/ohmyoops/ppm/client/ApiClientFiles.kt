package dev.ohmyoops.ppm.client

import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.bool
import dev.ohmyoops.ppm.protocol.double
import dev.ohmyoops.ppm.protocol.int
import dev.ohmyoops.ppm.protocol.obj
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.protocol.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Request
import java.io.IOException

/** A file as the server serves it raw: its bytes and the type it was served as. */
class RawFile(val bytes: ByteArray, val contentType: String?)

/** A path that names a file from the root: `/…`, or a Windows drive. */
private val ABSOLUTE_PATH = Regex("""^(/|[A-Za-z]:[/\\])""")

/**
 * A file's bytes, read as `useBlobUrl` reads them: an absolute path from wherever the server lets
 * it be read (`GET /api/fs/raw`, which serves an image from any path), anything else from inside
 * [project] (`GET /api/project/:name/files/raw`). A refusal keeps its HTTP status, which the web
 * shows ("preview unavailable · 403").
 */
suspend fun ApiClient.rawFile(project: String, path: String): RawFile {
    val request = if (ABSOLUTE_PATH.containsMatchIn(path)) {
        request("GET", "/api/fs/raw", listOf("path" to path))
    } else {
        request("GET", "/api/project/${ApiClient.escape(project)}/files/raw", listOf("path" to path))
    }
    val response = try {
        PpmHttp.getClient.newCall(request).await()
    } catch (error: IOException) {
        throw PpmError.Unreachable(describe(error))
    }
    return withContext(Dispatchers.IO) {
        response.use {
            try {
                if (!it.isSuccessful) {
                    // An answer that is not PPM's JSON (a proxy's page) still keeps its status.
                    try {
                        ApiClient.unwrap(it.code, it.header("Content-Type"), it.body.string())
                    } catch (_: PpmError.BadResponse) {
                    }
                    throw PpmError.Server(it.code, "The server answered HTTP ${it.code}.")
                }
                RawFile(it.body.bytes(), it.header("Content-Type"))
            } catch (error: IOException) {
                throw PpmError.Unreachable(describe(error))
            }
        }
    }
}

/**
 * A picture a message shows from the web (`<img src="https://…">`): fetched as the browser
 * fetches one, from wherever it is, with nothing of the server's sent along.
 */
suspend fun webFile(url: String): RawFile {
    val request = try {
        Request.Builder().url(url).header("Accept", "image/*,*/*;q=0.8").get().build()
    } catch (_: IllegalArgumentException) {
        throw PpmError.InvalidUrl()
    }
    val response = try {
        PpmHttp.getClient.newCall(request).await()
    } catch (error: IOException) {
        throw PpmError.Unreachable(describe(error))
    }
    return withContext(Dispatchers.IO) {
        response.use {
            try {
                if (!it.isSuccessful) throw PpmError.Server(it.code, "The server answered HTTP ${it.code}.")
                RawFile(it.body.bytes(), it.header("Content-Type"))
            } catch (error: IOException) {
                throw PpmError.Unreachable(describe(error))
            }
        }
    }
}

/**
 * What `GET /api/fs/stat` says of a path: the path it resolved to on the host, and whether it is a
 * folder. A link is described as itself, a `symlink`, with what it points at in [target].
 */
data class FsStat(val path: String, val name: String, val kind: String, val target: String? = null) {
    val isDirectory: Boolean get() = kind == "directory"
}

/** `fsApi.stat`: [path] as the host reads it, `~` and all. */
suspend fun ApiClient.fsStat(path: String): FsStat {
    val data = call("GET", "/api/fs/stat", listOf("path" to path))
    val resolved = data["path"].string ?: throw PpmError.BadResponse(ApiClient.NOT_PPM)
    return FsStat(resolved, data["name"].string ?: "", data["kind"].string ?: "", data["target"].string)
}

/**
 * `GET /api/fs/list?dir=`: the files below [dir] on the host as absolute paths, breadth first, at
 * most 200 and four levels down (the command palette's filesystem mode). [dir] is read as the
 * host reads it, `~` and all.
 */
suspend fun ApiClient.fsList(dir: String): List<String> =
    call("GET", "/api/fs/list", listOf("dir" to dir)).array.orEmpty().mapNotNull { it.string }

/** `GET /api/fs/read`: a text file anywhere on the host, as the background output panel reads a command's `.output`. */
suspend fun ApiClient.fsRead(path: String): String = call("GET", "/api/fs/read", listOf("path" to path))["content"].string.orEmpty()

/** `GET /api/project/:name/files/read`: a text file inside [project], as the web reads `package.json` for its icons. */
suspend fun ApiClient.readProjectFile(project: String, path: String): String =
    call("GET", "/api/project/${ApiClient.escape(project)}/files/read", listOf("path" to path))["content"].string.orEmpty()

/**
 * One sheet of a workbook as `GET …/files/xlsx-sheet` answers it (`XlsxSheet` in `xlsx-reader.ts`):
 * every sheet's name, the index of the one in [rows], the rows from row 1 (`null` an empty cell, a
 * row may be shorter than [columns]), and whether rows or columns were cut to the server's limits.
 */
data class XlsxSheet(
    val sheets: List<String>,
    val sheet: Int,
    val rows: List<List<String?>>,
    val columns: Int,
    val truncatedRows: Boolean,
    val truncatedColumns: Boolean,
    /** The text a cell's number format shows, where it differs from [rows] (row or cell null where it does not). */
    val display: List<List<String?>?>? = null,
    /** The sheet's cell styles; index 0 is the empty style. */
    val styles: List<XlsxCellStyle>? = null,
    /** Each cell's index into [styles] (a row may be null). */
    val cellStyles: List<List<Int>?>? = null,
    /** The workbook's own font size in points. */
    val baseFontSize: Double? = null,
    /** Pixels at 100%; null where the file sets no width, 0 a hidden column. Null when the file sets none at all. */
    val colWidths: List<Double?>? = null,
    val defaultColWidth: Double? = null,
    /** Row index -> pixels at 100% for rows not at the default height; 0 a hidden row. */
    val rowHeights: Map<Int, Double>? = null,
    val defaultRowHeight: Double? = null,
    /** `[firstRow, firstCol, lastRow, lastCol]`, inclusive. */
    val merges: List<List<Int>>? = null,
    val gridlines: Boolean? = null,
)

/** One cell style as the server sends it (`XlsxCellStyle`): colours `#RRGGBB`, borders as CSS (`1px solid #BFBFBF`). */
data class XlsxCellStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val color: String? = null,
    val fill: String? = null,
    /** Points; null when it is the workbook's own size. */
    val fontSize: Double? = null,
    /** `left`, `center`, `right`, `justify`, or null. */
    val align: String? = null,
    /** `top`, `center`, or null for the bottom. */
    val valign: String? = null,
    val wrap: Boolean = false,
    val indent: Int = 0,
    val borderTop: String? = null,
    val borderRight: String? = null,
    val borderBottom: String? = null,
    val borderLeft: String? = null,
) {
    companion object {
        val EMPTY = XlsxCellStyle()

        fun from(json: kotlinx.serialization.json.JsonElement?): XlsxCellStyle = XlsxCellStyle(
            bold = json["bold"].bool == true,
            italic = json["italic"].bool == true,
            underline = json["underline"].bool == true,
            strike = json["strike"].bool == true,
            color = json["color"].string,
            fill = json["fill"].string,
            fontSize = json["fontSize"].double,
            align = json["align"].string,
            valign = json["valign"].string,
            wrap = json["wrap"].bool == true,
            indent = json["indent"].int ?: 0,
            borderTop = json["borderTop"].string,
            borderRight = json["borderRight"].string,
            borderBottom = json["borderBottom"].string,
            borderLeft = json["borderLeft"].string,
        )
    }
}

/**
 * The read-only preview's sheet [sheet] of [path] (`xlsx-preview.tsx` `sheetUrl`): an absolute path
 * through `GET /api/fs/xlsx-sheet`, anything else from inside [project]. A workbook the server
 * cannot show (legacy `.xls`, password-protected, too large, a sheet that is gone) is a
 * [PpmError.Server] carrying the server's reason and status.
 */
suspend fun ApiClient.xlsxSheet(project: String?, path: String, sheet: Int): XlsxSheet {
    val query = listOf("path" to path, "sheet" to sheet.toString())
    val data = if (ABSOLUTE_PATH.containsMatchIn(path) || project == null) {
        call("GET", "/api/fs/xlsx-sheet", query)
    } else {
        call("GET", "/api/project/${ApiClient.escape(project)}/files/xlsx-sheet", query)
    }
    val rows = data["rows"].array?.map { row ->
        row.array?.map { cell -> (cell as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content } ?: emptyList()
    } ?: throw PpmError.BadResponse("The workbook could not be read.")
    return XlsxSheet(
        sheets = data["sheets"].array?.map { it.string.orEmpty() } ?: emptyList(),
        sheet = data["sheet"].int ?: 0,
        rows = rows,
        columns = data["columns"].int ?: rows.maxOfOrNull { it.size } ?: 0,
        truncatedRows = data["truncatedRows"].bool == true,
        truncatedColumns = data["truncatedColumns"].bool == true,
        display = data["display"].array?.map { row -> row.array?.map { it.string } },
        styles = data["styles"].array?.map { XlsxCellStyle.from(it) },
        cellStyles = data["cellStyles"].array?.map { row -> row.array?.map { it.int ?: 0 } },
        baseFontSize = data["baseFontSize"].double,
        colWidths = data["colWidths"].array?.map { it.double },
        defaultColWidth = data["defaultColWidth"].double,
        rowHeights = data["rowHeights"].obj?.mapNotNull { (k, v) -> k.toIntOrNull()?.let { r -> v.double?.let { r to it } } }?.toMap(),
        defaultRowHeight = data["defaultRowHeight"].double,
        merges = data["merges"].array?.mapNotNull { m -> m.array?.mapNotNull { it.int }?.takeIf { it.size == 4 } },
        gridlines = data["gridlines"].bool,
    )
}

/**
 * `POST /api/fs/locate`: where the OS file browser opens for each of [paths] (a folder, or a
 * file's folder with the file selected), relative ones read from [project]'s folder; at most
 * [dev.ohmyoops.ppm.protocol.LocatedPath.MAX_PATHS] a request, so a longer list is sent in parts.
 * One answer per path, in order; a malformed one is left out.
 */
suspend fun ApiClient.fsLocate(paths: List<String>, project: String? = null): List<dev.ohmyoops.ppm.protocol.LocatedPath> =
    paths.chunked(dev.ohmyoops.ppm.protocol.LocatedPath.MAX_PATHS).flatMap { chunk ->
        val body = kotlinx.serialization.json.buildJsonObject {
            put("paths", kotlinx.serialization.json.JsonArray(chunk.map(::JsonPrimitive)))
            if (project != null) put("project", JsonPrimitive(project))
        }
        call("POST", "/api/fs/locate", body = body)["results"].array.orEmpty().mapNotNull(dev.ohmyoops.ppm.protocol.LocatedPath::from)
    }
