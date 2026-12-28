package dev.ohmyoops.ppm.app.ui.assistant

import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.app.cardFiles
import dev.ohmyoops.ppm.app.ui.files.FileImageView
import dev.ohmyoops.ppm.app.ui.files.PdfPageByPageCanvas
import dev.ohmyoops.ppm.app.ui.files.PdfPages
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.RawFile
import dev.ohmyoops.ppm.client.cardFileBytes
import dev.ohmyoops.ppm.client.cardFileInfo
import dev.ohmyoops.ppm.client.cardFileToFile
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.media.MediaFilePlayer
import dev.ohmyoops.ppm.media.QualityToggle
import dev.ohmyoops.ppm.media.downloadCardFile
import dev.ohmyoops.ppm.protocol.CardFile
import dev.ohmyoops.ppm.protocol.CardFileKind
import dev.ohmyoops.ppm.state.assistant.CARD_FILE_IMAGE_VIEW_MAX_BYTES
import dev.ohmyoops.ppm.state.assistant.CardFileViewMode
import dev.ohmyoops.ppm.state.assistant.CardFileViewState
import dev.ohmyoops.ppm.state.assistant.cardFileView
import dev.ohmyoops.ppm.state.assistant.cardFilePlaying
import dev.ohmyoops.ppm.state.assistant.cardFileQualityToggle
import dev.ohmyoops.ppm.state.assistant.cardFileSubtitle
import dev.ohmyoops.ppm.state.assistant.cardFileViewStates
import dev.ohmyoops.ppm.state.media.CARD_AUDIO_FAILURE_LINE
import dev.ohmyoops.ppm.state.media.CARD_VIDEO_FAILURE_LINE
import dev.ohmyoops.ppm.state.media.MediaKind
import dev.ohmyoops.ppm.state.media.MediaSource
import dev.ohmyoops.ppm.state.media.VideoQuality
import dev.ohmyoops.ppm.state.media.readVideoQuality
import dev.ohmyoops.ppm.state.media.writeVideoQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * One report-card file full screen over the app (`card-file-viewer.tsx`): what a card's Open shows and a
 * `ppm://<server>/card-file/<id>` link opens. A video plays in the app's own player from the server with
 * Range (it starts at once and a seek is one small request), with Original / Smooth when the card's
 * video has a smooth copy, remembered on this device. A picture opens in the file viewer's zoomable
 * view, a PDF as pages drawn from a file it was streamed to. Every byte is fetched and decoded off the
 * main thread; Download saves the original wherever the user picks.
 */
@Composable
fun CardFileViewerHost(model: AppModel) {
    val id = model.cardFiles.openId ?: return
    val api = model.api ?: return
    key(api, id) { CardFileViewer(model, api, id, onClose = { model.cardFiles.close() }) }
}

@Composable
internal fun CardFileViewer(model: AppModel, api: ApiClient, id: String, onClose: () -> Unit) {
    val view by remember(api, id) { cardFileViewStates({ api.cardFileInfo(id) }) }.collectAsState(CardFileViewState.Loading)
    val context = LocalContext.current.applicationContext
    val mobile = LocalPpmMobile.current
    val prefs = remember(context) { PrefsStore(context) }
    // What this device chose last (a phone starts on Smooth, a tablet on Original).
    var quality by remember(prefs) { mutableStateOf(readVideoQuality(prefs, mobile)) }
    val download = rememberCardFileDownload(model)
    val tokens = LocalPpmTokens.current
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val ready = view as? CardFileViewState.Ready
        val file = ready?.file
        val playing = if (ready != null) cardFilePlaying(quality, ready.smooth) else VideoQuality.ORIGINAL
        Column(
            Modifier.fillMaxSize().background(tokens.bgSolid.color).windowInsetsPadding(WindowInsets.safeDrawing)
                .semantics { contentDescription = file?.name ?: "File" }.testTag("card-file-viewer"),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    BasicText(file?.name ?: "Loading…", style = ppmText(14f, FontWeight.Medium).copy(color = tokens.text.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (file != null) {
                        BasicText(cardFileSubtitle(file, playing), Modifier.testTag("card-file-viewer-subtitle"),
                            style = ppmText(12f).copy(color = tokens.text3.color), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (file != null && ready != null) {
                    cardFileQualityToggle(file, ready.smooth, quality)?.let { toggle ->
                        QualityToggle(toggle, { picked -> writeVideoQuality(prefs, picked); quality = picked })
                    }
                    // The card's own button standard (28 dp, 26 on a phone); Download is its icon alone on a phone.
                    CompositionLocalProvider(LocalCardButtonStandard provides true) {
                        CardButton(if (mobile) "" else "Download", { download(file) },
                            Modifier.semantics { contentDescription = "Download ${file.name}" }.testTag("card-file-viewer-download"),
                            icon = ProductIcon.Download)
                    }
                }
                Box(
                    Modifier.size(if (mobile) 44.dp else 32.dp)
                        .ppmClickable(shape = RoundedCornerShape(8.dp), onClickLabel = "Close", onClick = onClose)
                        .semantics { contentDescription = "Close" }.testTag("card-file-viewer-close"),
                    contentAlignment = Alignment.Center,
                ) { PpmIcon(ProductIcon.X, 16.dp, tokens.text.color) }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black.copy(alpha = 0.9f)), contentAlignment = Alignment.Center) {
                when (val state = view) {
                    CardFileViewState.Loading -> Spinner()
                    is CardFileViewState.Failed -> WhiteLines(state.message, alert = true)
                    is CardFileViewState.Ready -> when (state.file.kind) {
                        CardFileKind.VIDEO -> MediaFilePlayer(
                            api, remember(state.file.id) { MediaSource.cardFile(state.file.id, state.file.name) },
                            Modifier.fillMaxSize().testTag("card-file-video"), smooth = playing == VideoQuality.SMOOTH,
                        ) { _, _ -> WhiteLines(CARD_VIDEO_FAILURE_LINE, alert = true) }
                        CardFileKind.AUDIO -> MediaFilePlayer(
                            api, remember(state.file.id) { MediaSource.cardFile(state.file.id, state.file.name, MediaKind.AUDIO) },
                            Modifier.fillMaxSize().testTag("card-file-audio-viewer"),
                        ) { _, _ -> WhiteLines(CARD_AUDIO_FAILURE_LINE, alert = true) }
                        CardFileKind.IMAGE -> CardFileImage(api, state.file)
                        CardFileKind.PDF -> CardFilePdf(api, state.file)
                        CardFileKind.OTHER -> {
                            val shown = cardFileView(state.file)
                            if (shown.mode == CardFileViewMode.NONE && !shown.tooLarge) WhiteLines("This file has no preview in the browser.", "Use Download to save it.")
                            else key(state.file.id) { CardFileDocument(model, api, state.file, shown, download) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Spinner() = PpmIcon(ProductIcon.Loader2, 20.dp, Color.White, spinning = true)

@Composable
internal fun WhiteLines(first: String, second: String? = null, alert: Boolean = false) {
    Column(
        Modifier.padding(horizontal = 24.dp).then(if (alert) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText(first, style = ppmText(14f).copy(color = Color.White, textAlign = TextAlign.Center))
        if (second != null) BasicText(second, style = ppmText(14f).copy(color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center))
    }
}

/** A picture in the file viewer's zoomable view, read once it is asked for (`ZoomableImage`). */
@Composable
private fun CardFileImage(api: ApiClient, file: CardFile) {
    if (file.size > CARD_FILE_IMAGE_VIEW_MAX_BYTES) {
        WhiteLines("This picture is too large to show here.", "Use Download to save it.")
        return
    }
    var raw by remember(file.id) { mutableStateOf<RawFile?>(null) }
    var error by remember(file.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(api, file.id) {
        try {
            raw = RawFile(api.cardFileBytes(file.id), file.mime)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "This file could not be opened"
        }
    }
    val shown = raw
    when {
        error != null -> WhiteLines(error!!, alert = true)
        shown == null -> PpmIcon(ProductIcon.Loader2, 20.dp, Color.White, spinning = true)
        else -> Box(Modifier.fillMaxSize().testTag("card-file-image")) { FileImageView(shown, file.name) }
    }
}

/** A PDF streamed to a file and drawn page by page, as the file viewer draws one; the file goes with the view. */
@Composable
private fun CardFilePdf(api: ApiClient, file: CardFile) {
    val context = LocalContext.current
    var pages by remember(file.id) { mutableStateOf<PdfPages?>(null) }
    var error by remember(file.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(api, file.id) {
        var opened: PdfPages? = null
        try {
            opened = withContext(Dispatchers.IO) {
                val target = File.createTempFile("card-", ".pdf", PdfPages.cacheDir(context.cacheDir))
                api.cardFileToFile(file.id, target)
                PdfPages.openFile(target)
            }
            pages = opened
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error = "The PDF could not be loaded"
        } finally {
            pages = null
            withContext(NonCancellable + Dispatchers.IO) { opened?.close() }
        }
    }
    val shown = pages
    when {
        error != null -> WhiteLines(error!!, alert = true)
        shown == null -> PpmIcon(ProductIcon.Loader2, 20.dp, Color.White, spinning = true)
        else -> PdfPageByPageCanvas(shown, zoom = 1f, modifier = Modifier.fillMaxSize().testTag("card-file-pdf"))
    }
}

/**
 * Download (`?download=1`): the original, streamed to where the user picks, as the File Explorer's
 * media Download does; a failure removes the partial file and says so.
 */
@Composable
internal fun rememberCardFileDownload(model: AppModel): (CardFile) -> Unit {
    val context = LocalContext.current.applicationContext
    var pending by remember { mutableStateOf<Pair<ApiClient, CardFile>?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val target = pending
        pending = null
        if (uri != null && target != null) model.scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "w") ?: throw IOException("Cannot open the chosen destination.")
                    output.use { downloadCardFile(target.first, target.second.id, it) }
                }
                model.toast(ErrorToastMessage("Download saved", target.second.name, kind = ErrorToastMessage.Kind.SUCCESS))
            } catch (error: Exception) {
                val removed = withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false)
                }
                if (error is CancellationException) throw error
                model.toast(ErrorToastMessage("Download failed", "Try again." + if (removed) "" else " Remove the partial file from the chosen destination."))
            }
        }
    }
    return { file ->
        val api = model.api
        if (api != null && pending == null) {
            pending = api to file
            val name = file.name.replace(Regex("[\\x00-\\x1f]"), "_").ifBlank { "file" }
            try { picker.launch(name) } catch (_: Exception) { pending = null; model.toast(ErrorToastMessage("The system file picker is unavailable.")) }
        }
    }
}
