package dev.ohmyoops.ppm.app.ui.settings.vault

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.ohmyoops.ppm.chat.VaultCheckRow
import dev.ohmyoops.ppm.chat.VaultPasswordField
import dev.ohmyoops.ppm.chat.VaultTextField
import dev.ohmyoops.ppm.chat.rememberNow
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.VaultFailure
import dev.ohmyoops.ppm.client.vaultCountdown
import dev.ohmyoops.ppm.client.vaultUploadFile
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.VAULT_FILES_PER_ITEM
import dev.ohmyoops.ppm.protocol.VAULT_FILE_MAX_BYTES
import dev.ohmyoops.ppm.protocol.VAULT_MAX_LABEL_LENGTH
import dev.ohmyoops.ppm.protocol.VAULT_PHOTO_MAX_SIDE
import dev.ohmyoops.ppm.protocol.VaultAttachmentMeta
import dev.ohmyoops.ppm.protocol.VaultFileTypes
import dev.ohmyoops.ppm.protocol.VaultItemMeta
import dev.ohmyoops.ppm.protocol.VaultTiers
import dev.ohmyoops.ppm.protocol.formatVaultFileSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale

/*
 * Files on a Secure or Sealed vault item in Settings → Vault (`vault-file-list.tsx`,
 * `vault-file-upload-dialog.tsx`, `vault-file-viewer.tsx`, `vault-rename-file-dialog.tsx`). Nothing
 * here keeps a file's bytes past the screen that shows or saves them.
 */

/** What a file row can do (`VaultFileActions`). */
class VaultFileActions(
    val onPreview: (VaultAttachmentMeta) -> Unit,
    val onDownload: (VaultAttachmentMeta) -> Unit,
    val onRename: (VaultAttachmentMeta) -> Unit,
    val onDelete: (VaultAttachmentMeta) -> Unit,
)

/** `VaultFileList`: label, type and size, then Preview, Download, Rename and Delete, always visible. */
@Composable
internal fun VaultFileList(files: List<VaultAttachmentMeta>, actions: VaultFileActions) {
    if (files.isEmpty()) return
    val tokens = LocalPpmTokens.current
    Column(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("vault-files"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (f in files) {
            val shape = RoundedCornerShape(8.dp)
            Row(
                Modifier.fillMaxWidth().background(tokens.panel2.opacity(0.6).color, shape).cssBorder(tokens.border.color, shape)
                    .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp).testTag("vault-file-${f.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.size(36.dp).background(tokens.panel2.color, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                    PpmIcon(if (f.type == "application/pdf") ProductIcon.FileText else ProductIcon.Image, 16.dp, tokens.text2.color)
                }
                Column(Modifier.weight(1f)) {
                    BasicText(f.label, style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text.color), maxLines = 1)
                    BasicText("${VaultFileTypes.label(f.type)} · ${formatVaultFileSize(f.size)}", style = vaultSmall.copy(color = tokens.text3.color))
                }
                Row {
                    VaultRowIcon(ProductIcon.Eye, "Preview ${f.label}") { actions.onPreview(f) }
                    VaultRowIcon(ProductIcon.Download, "Download ${f.label}") { actions.onDownload(f) }
                    VaultRowIcon(ProductIcon.Pencil, "Rename ${f.label}") { actions.onRename(f) }
                    VaultRowIcon(ProductIcon.Trash2, "Delete ${f.label}", danger = true) { actions.onDelete(f) }
                }
            }
        }
    }
}

/** `IconButton` of the settings rows: 44 dp on a phone, 32 dp on a tablet, named for a screen reader. */
@Composable
internal fun VaultRowIcon(icon: ProductIcon, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val size = if (LocalPpmMobile.current) 44.dp else 32.dp
    Box(
        Modifier
            .size(size)
            .ppmClickable(shape = RoundedCornerShape(6.dp), onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { PpmIcon(icon, 16.dp, (if (danger) tokens.error else tokens.text2).color) }
}

// Upload

/** A file chosen to attach: what the picker said about it, read in full only on Attach. */
data class VaultChosenFile(val uri: Uri, val name: String, val type: String, val size: Long)

/** `isPhoto`: a JPEG, PNG or WebP is shrunk before it leaves the device. */
internal fun isVaultPhoto(type: String) = type == "image/jpeg" || type == "image/png" || type == "image/webp"

/** `shrinkScale`: the longest-side scale for a picture of [w] × [h], never above 1. */
internal fun vaultShrinkScale(w: Int, h: Int, maxSide: Int = VAULT_PHOTO_MAX_SIDE): Double {
    val longest = maxOf(w, h)
    return if (longest > maxSide) maxSide.toDouble() / longest else 1.0
}

/** The name a shrunk photo goes up as: PNG stays PNG, JPEG and WebP become JPEG. */
internal fun vaultShrunkName(fileName: String, type: String): String {
    val stem = fileName.substringBeforeLast('.', fileName).ifEmpty { "photo" }
    return "$stem.${if (type == "image/png") "png" else "jpg"}"
}

/**
 * `shrinkPhoto`: the photo drawn again with its longest side at most [VAULT_PHOTO_MAX_SIDE], which
 * also drops its EXIF (GPS position, phone model). The camera's rotation is applied first, since
 * the EXIF that held it is gone. Null when the picture cannot be read.
 */
internal fun shrinkVaultPhoto(bytes: ByteArray, type: String): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= VAULT_PHOTO_MAX_SIDE) sample *= 2
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val rotation = runCatching {
        when (ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> 0f
        }
    }.getOrDefault(0f)
    val scale = vaultShrinkScale(decoded.width, decoded.height).toFloat()
    val matrix = Matrix().apply {
        postScale(scale, scale)
        postRotate(rotation)
    }
    val drawn = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
    val out = ByteArrayOutputStream()
    drawn.compress(if (type == "image/png") Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 88, out)
    if (drawn !== decoded) drawn.recycle()
    decoded.recycle()
    return out.toByteArray()
}

private fun describeUri(context: Context, uri: Uri): VaultChosenFile {
    var name = "file"
    var size = -1L
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            c.getString(0)?.let { name = it }
            if (!c.isNull(1)) size = c.getLong(1)
        }
    }
    return VaultChosenFile(uri, name, context.contentResolver.getType(uri).orEmpty(), size)
}

/** Attaching a photo or PDF to a Secure or Sealed item (`VaultFileUploadDialog`). */
data class VaultFileUpload(val item: VaultItemMeta, val askPassword: Boolean)

@Composable
internal fun VaultFileUploadDialog(api: ApiClient, upload: VaultFileUpload, onClose: () -> Unit, onDone: () -> Unit, initialFile: VaultChosenFile? = null, readBytes: (suspend (VaultChosenFile) -> ByteArray)? = null) {
    val tokens = LocalPpmTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var file by remember(upload) { mutableStateOf(initialFile) }
    var label by remember(upload) { mutableStateOf("") }
    var keepOriginal by remember(upload) { mutableStateOf(false) }
    var password by remember(upload) { mutableStateOf("") }
    var askPassword by remember(upload) { mutableStateOf(upload.askPassword) }
    var busy by remember(upload) { mutableStateOf(false) }
    var failure by remember(upload) { mutableStateOf<VaultFailure?>(null) }
    val now = rememberNow((failure?.lockedUntil ?: 0) > System.currentTimeMillis())
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            file = describeUri(context, uri)
            failure = null
        }
    }
    val item = upload.item
    val tierLabel = VaultTiers.label(item.tier)
    val full = item.attachments.size >= VAULT_FILES_PER_ITEM
    val chosen = file
    val tooBig = chosen != null && (keepOriginal || !isVaultPhoto(chosen.type)) && chosen.size > VAULT_FILE_MAX_BYTES
    val ready = !busy && failure?.lockedOut(now) != true && !full && chosen != null && !tooBig && (!askPassword || password.isNotEmpty())
    val read = readBytes ?: { f: VaultChosenFile ->
        withContext(Dispatchers.IO) { context.contentResolver.openInputStream(f.uri)?.use { it.readBytes() } ?: error("Could not read the file.") }
    }
    val submit = {
        val f = file
        if (ready && f != null) {
            busy = true
            failure = null
            scope.launch {
                try {
                    val original = read(f)
                    val photo = !keepOriginal && isVaultPhoto(f.type)
                    val bytes = if (photo) {
                        withContext(Dispatchers.Default) { shrinkVaultPhoto(original, f.type) }
                            ?: error("This photo could not be prepared. Tick “Keep the original” to upload it as it is.")
                    } else {
                        original
                    }
                    val name = if (photo) vaultShrunkName(f.name, f.type) else f.name
                    val type = if (photo) (if (f.type == "image/png") "image/png" else "image/jpeg") else f.type.ifEmpty { "application/octet-stream" }
                    api.vaultUploadFile(item.id, bytes, name, type, label.trim().ifEmpty { null }, if (askPassword) password else null)
                    onDone()
                    onClose()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val v = VaultFailure.of(e)
                    if (v.needsPassword) askPassword = true
                    failure = v
                } finally {
                    busy = false
                }
            }
        }
    }
    VaultDialog(
        "Attach a file to “${item.name}”",
        "Encrypted under the $tierLabel tier's key. Only you can open it, in PPM; no AI reads it.",
        if (busy) "Uploading…" else "Attach",
        ready,
        busy,
        onClose = onClose,
        onConfirm = submit,
    ) {
        val shape = RoundedCornerShape(8.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 80.dp)
                .cssBorder(tokens.border.color, shape)
                .ppmClickable(enabled = !busy && !full, shape = shape, onClickLabel = "Choose a photo or PDF") { picker.launch(VaultFileTypes.ALL.toTypedArray()) }
                .padding(12.dp)
                .testTag("vault-upload-choose"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            PpmIcon(ProductIcon.Upload, 20.dp, tokens.text2.color)
            if (chosen != null) {
                BasicText("${chosen.name} · ${formatVaultFileSize(maxOf(chosen.size, 0))}", Modifier.testTag("vault-upload-chosen"), style = vaultXs.copy(color = tokens.text.color), maxLines = 1)
            } else {
                BasicText("Choose a photo or PDF", style = vaultXs.copy(color = tokens.text2.color))
            }
            BasicText(
                "JPEG, PNG, WebP or PDF · up to ${VAULT_FILE_MAX_BYTES / (1024 * 1024)} MB · $VAULT_FILES_PER_ITEM per item",
                style = vaultSmall.copy(color = tokens.text3.color),
            )
        }
        if (full) BasicText("This item already holds $VAULT_FILES_PER_ITEM files.", style = vaultXs.copy(color = tokens.error.color))
        VaultTextField(label, { label = it }, "Label, e.g. Passport photo page (optional)", !busy, Modifier.fillMaxWidth(), maxLength = VAULT_MAX_LABEL_LENGTH)
        BasicText("The label is what lists and the AI see. The file's own name stays encrypted with the file.", style = vaultSmall.copy(color = tokens.text3.color))
        if (chosen != null && isVaultPhoto(chosen.type)) {
            VaultCheckRow(keepOriginal, { keepOriginal = it }, enabled = !busy, tag = "vault-keep-original") {
                BasicText(
                    "Keep the original. Otherwise the photo is shrunk to ${String.format(Locale.US, "%,d", VAULT_PHOTO_MAX_SIDE)} px and its EXIF " +
                        "(location, phone model) is removed before upload.",
                    style = vaultXs.copy(color = tokens.text.color),
                )
            }
        }
        if (tooBig) BasicText("This file is larger than ${VAULT_FILE_MAX_BYTES / (1024 * 1024)} MB.", style = vaultXs.copy(color = tokens.error.color))
        if (askPassword) VaultPasswordField("$tierLabel tier password", password, { password = it }, !busy, failure != null, Modifier.fillMaxWidth(), submit)
        VaultFailureText(failure)
    }
}

// Rename

@Composable
internal fun VaultRenameFileDialog(file: VaultAttachmentMeta, onClose: () -> Unit, onRename: (String) -> Unit) {
    var label by remember(file) { mutableStateOf(file.label) }
    val clean = label.trim()
    val ready = clean.isNotEmpty() && clean != file.label
    val submit = {
        if (ready) {
            onClose()
            onRename(clean)
        }
    }
    VaultDialog("Rename file", "The label is what lists and the AI see. Do not put a secret in it.", "Rename", ready, busy = false, onClose = onClose, onConfirm = submit) {
        VaultTextField(label, { label = it }, "Label", true, Modifier.fillMaxWidth().testTag("vault-rename-label"), maxLength = VAULT_MAX_LABEL_LENGTH, onDone = submit)
    }
}

// Viewer

/** A file opened on this device (`VaultFileView`), closing itself at [until]. */
class VaultFileView(val file: VaultAttachmentMeta, val bytes: ByteArray, val fileName: String, val until: Long)

/**
 * `VaultFileViewer`: a photo, or a PDF's pages, full screen, closing itself after
 * [dev.ohmyoops.ppm.protocol.VAULT_FILE_PREVIEW_MS]. A PDF is read through a file that is unlinked
 * the moment it is opened, so nothing stays on disk.
 */
@Composable
internal fun VaultFileViewer(view: VaultFileView, onClose: () -> Unit, onDownload: () -> Unit) {
    val now = rememberNow(true)
    LaunchedEffect(view, now) { if (now >= view.until) onClose() }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.95f)).testTag("vault-viewer")) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    BasicText(view.file.label, style = ppmText(14f, FontWeight.Medium).copy(color = Color.White), maxLines = 1)
                    BasicText("${VaultFileTypes.label(view.file.type)} · ${formatVaultFileSize(view.file.size)}", style = vaultSmall.copy(color = Color.White.copy(alpha = 0.6f)))
                }
                BasicText(vaultCountdown(view.until - now), Modifier.testTag("vault-viewer-countdown"), style = ppmText(12f, kind = FontKind.MONO).copy(color = Color.White.copy(alpha = 0.7f)))
                Box(
                    Modifier.size(44.dp).ppmClickable(shape = RoundedCornerShape(8.dp), onClickLabel = "Close", onClick = onClose).semantics { contentDescription = "Close" },
                    contentAlignment = Alignment.Center,
                ) { PpmIcon(ProductIcon.X, 20.dp, Color.White) }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                if (view.file.type == "application/pdf") VaultPdfPages(view) else VaultImage(view)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val shape = RoundedCornerShape(8.dp)
                Row(
                    Modifier.heightIn(min = 44.dp).cssBorder(Color.White.copy(alpha = 0.2f), shape).ppmClickable(shape = shape, onClick = onDownload).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PpmIcon(ProductIcon.Download, 16.dp, Color.White)
                    BasicText("Download", style = ppmText(14f).copy(color = Color.White))
                }
                BasicText(
                    "Shown on this device only. No AI sees it; nothing is kept on the device.",
                    Modifier.weight(1f),
                    style = vaultSmall.copy(color = Color.White.copy(alpha = 0.6f)),
                )
            }
        }
    }
}

@Composable
private fun VaultImage(view: VaultFileView) {
    val bitmap = remember(view) { BitmapFactory.decodeByteArray(view.bytes, 0, view.bytes.size) }
    DisposableEffect(bitmap) { onDispose { bitmap?.recycle() } }
    if (bitmap == null) {
        BasicText("This picture cannot be shown here. Download it to open it.", style = vaultXs.copy(color = Color.White.copy(alpha = 0.7f)))
        return
    }
    Image(bitmap.asImageBitmap(), view.file.label, Modifier.fillMaxSize().testTag("vault-viewer-image"), contentScale = ContentScale.Fit)
}

@Composable
private fun VaultPdfPages(view: VaultFileView) {
    val context = LocalContext.current
    val renderer = remember(view) {
        runCatching {
            val tmp = File.createTempFile("vault-", ".pdf", context.cacheDir)
            try {
                tmp.writeBytes(view.bytes)
                val fd = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
                PdfRenderer(fd)
            } finally {
                // The open descriptor keeps the pages readable; the name is gone from the disk at once.
                tmp.delete()
            }
        }.getOrNull()
    }
    DisposableEffect(renderer) { onDispose { runCatching { renderer?.close() } } }
    if (renderer == null) {
        BasicText("This PDF cannot be shown here. Download it to open it.", style = vaultXs.copy(color = Color.White.copy(alpha = 0.7f)))
        return
    }
    val width = (context.resources.displayMetrics.widthPixels).coerceAtMost(2_000)
    LazyColumn(Modifier.fillMaxSize().testTag("vault-viewer-pdf"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(renderer.pageCount) { index ->
            val page = remember(renderer, index) {
                runCatching {
                    synchronized(renderer) {
                        renderer.openPage(index).use { p ->
                            val bmp = Bitmap.createBitmap(width, (width.toFloat() * p.height / p.width).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(android.graphics.Color.WHITE)
                            p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bmp
                        }
                    }
                }.getOrNull()
            }
            DisposableEffect(page) { onDispose { page?.recycle() } }
            if (page != null) Image(page.asImageBitmap(), "Page ${index + 1}", Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
        }
    }
}
