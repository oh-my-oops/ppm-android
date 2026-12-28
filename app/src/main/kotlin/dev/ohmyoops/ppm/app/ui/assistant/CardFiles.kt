package dev.ohmyoops.ppm.app.ui.assistant

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.cardFiles
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.cardFileBytes
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.media.CardAudioPlayer
import dev.ohmyoops.ppm.protocol.CardFile
import dev.ohmyoops.ppm.protocol.CardFileKind
import dev.ohmyoops.ppm.protocol.formatCardFileSize
import dev.ohmyoops.ppm.state.assistant.CardFileViewMode
import dev.ohmyoops.ppm.state.assistant.cardFileOpenLabel
import dev.ohmyoops.ppm.state.assistant.cardFileView
import dev.ohmyoops.ppm.state.assistant.cardFileShowsAudioPlayer
import dev.ohmyoops.ppm.state.assistant.cardFileShowsThumbnail
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * The files a manager put on a report card (`card-files.tsx`, `payload.files`): one row each with its
 * name, size, Open and Download. Open shows the file full screen ([CardFileViewerHost]); Download saves
 * the original. A small picture also shows a thumbnail, in a box of fixed height so a card list never
 * moves when it arrives. Nothing is drawn for a card without files (every card from an older server).
 */
@Composable
fun CardFiles(model: AppModel, files: List<CardFile>) {
    if (files.isEmpty()) return
    val download = rememberCardFileDownload(model)
    // The card's button standard (`TEXT_BUTTON`: 28 dp, 26 on a phone), wherever the row is drawn.
    CompositionLocalProvider(LocalCardButtonStandard provides true) {
        Column(Modifier.fillMaxWidth().testTag("card-files"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (file in files) CardFileRow(model, file, onOpen = { model.cardFiles.open(file.id) }, onDownload = { download(file) })
        }
    }
}

@Composable
private fun CardFileRow(model: AppModel, file: CardFile, onOpen: () -> Unit, onDownload: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(6.dp)
    val view = cardFileView(file)
    // A text file or office document is filed as OTHER and still opens, under the web's "Open".
    val openLabel = cardFileOpenLabel(file.kind) ?: "Open".takeIf { view.mode != CardFileViewMode.NONE }
    Column(
        Modifier.fillMaxWidth().clip(shape).background(tokens.panel2.color, shape).cssBorder(tokens.border.color, shape)
            .testTag("card-file-${file.kind.wire}"),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PpmIcon(if (file.kind == CardFileKind.OTHER) documentIcon(view.mode) else kindIcon(file.kind), 16.dp, tokens.text2.color)
            Column(Modifier.weight(1f)) {
                BasicText(file.name, style = ppmText(14f).copy(color = tokens.text.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicText(formatCardFileSize(file.size) + if (view.tooLarge) " · too large to read here" else "", style = ppmText(12f).copy(color = tokens.text3.color), maxLines = 1)
            }
            if (openLabel != null) {
                CardButton(openLabel, onOpen, Modifier.testTag("card-file-open"), icon = if (file.kind == CardFileKind.VIDEO) ProductIcon.Play else null)
            }
            // On a phone Download is its icon alone (`max-md:sr-only`), named for a screen reader.
            CardButton(
                if (mobile) "" else "Download", onDownload,
                Modifier.semantics { contentDescription = "Download ${file.name}" }.testTag("card-file-download"),
                icon = ProductIcon.Download,
            )
        }
        if (model.api != null && cardFileShowsThumbnail(file)) CardFileThumbnail(model.api!!, file, onOpen)
        if (model.api != null && cardFileShowsAudioPlayer(file)) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.borderSoft.color))
            CardAudioPlayer(model.api!!, file.id, file.name)
        }
    }
}

private fun kindIcon(kind: CardFileKind) = when (kind) {
    CardFileKind.IMAGE -> ProductIcon.Image
    CardFileKind.VIDEO -> ProductIcon.Play
    CardFileKind.AUDIO -> ProductIcon.Music
    CardFileKind.PDF -> ProductIcon.FileText
    CardFileKind.OTHER -> ProductIcon.File
}

private fun documentIcon(mode: CardFileViewMode) = when (mode) {
    CardFileViewMode.SHEET -> ProductIcon.Table
    CardFileViewMode.MARKDOWN, CardFileViewMode.CODE, CardFileViewMode.DOCUMENT -> ProductIcon.FileText
    else -> ProductIcon.File
}

/** `max-h-56`: the thumbnail's box, fixed so the card keeps its height while the picture loads. */
private val THUMBNAIL_HEIGHT = 224.dp

/** Decoded thumbnails, by file id, held to a budget: a long card list scrolled back and forth decodes each once. */
private val thumbnails = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** The longest side a thumbnail is decoded at: enough for a card's width on a tablet, a fraction of a large shot. */
private const val THUMBNAIL_SIDE = 960

@Composable
private fun CardFileThumbnail(api: ApiClient, file: CardFile, onOpen: () -> Unit) {
    val tokens = LocalPpmTokens.current
    var bitmap by remember(file.id) { mutableStateOf(thumbnails.get(file.id)) }
    var failed by remember(file.id) { mutableStateOf(false) }
    LaunchedEffect(api, file.id) {
        if (bitmap != null) return@LaunchedEffect
        try {
            val bytes = api.cardFileBytes(file.id)
            val decoded = withContext(Dispatchers.Default) { decodeThumbnail(bytes) }
            if (decoded == null) failed = true else { thumbnails.put(file.id, decoded); bitmap = decoded }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.borderSoft.color))
    Box(
        Modifier.fillMaxWidth().height(THUMBNAIL_HEIGHT).background(tokens.bgSolid.color)
            .ppmClickable(onClickLabel = "Open ${file.name}", onClick = onOpen)
            .semantics { contentDescription = "Open ${file.name}" }
            .testTag("card-file-thumbnail"),
        contentAlignment = Alignment.Center,
    ) {
        val shown = bitmap
        when {
            shown != null -> Image(shown, file.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            // No picture to show (gone, or not one after all): Open still shows what there is.
            failed -> PpmIcon(ProductIcon.Image, 20.dp, tokens.text3.color)
            else -> PpmIcon(ProductIcon.Loader2, 16.dp, tokens.text3.color, spinning = true)
        }
    }
}

/** A thumbnail-sized decode, off the main thread: only a power of two of the picture's pixels is ever allocated. */
private fun decodeThumbnail(bytes: ByteArray): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= THUMBNAIL_SIDE) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}
