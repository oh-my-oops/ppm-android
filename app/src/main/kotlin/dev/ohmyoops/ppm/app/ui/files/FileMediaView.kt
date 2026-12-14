package dev.ohmyoops.ppm.app.ui.files

import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.PrefsStore
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.media.QualityToggle
import dev.ohmyoops.ppm.state.media.QualityToggleState
import dev.ohmyoops.ppm.state.media.VideoQuality
import dev.ohmyoops.ppm.state.media.explorerQualityToggle
import dev.ohmyoops.ppm.state.media.readVideoQuality
import dev.ohmyoops.ppm.state.media.writeVideoQuality
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.LocalWindowContentVisible
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.media.MediaFilePlayer
import dev.ohmyoops.ppm.media.downloadMedia
import dev.ohmyoops.ppm.state.files.FileDocumentClassifier
import dev.ohmyoops.ppm.state.files.FileDocumentViewer
import dev.ohmyoops.ppm.state.media.MediaKind
import dev.ohmyoops.ppm.state.media.MediaSource
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/** FileBody routes AUDIO/VIDEO here directly; do not open a FileDocument/raw byte buffer first. */
@Composable
fun FileMediaView(model: AppModel, tab: WorkspaceTab) {
    val api = model.api
    val path = tab.metaString("filePath")
    if (api == null || path.isNullOrEmpty()) { FileMessage("Media unavailable", "Connect to the server to open this file."); return }
    val source = MediaSource(tab.projectId ?: tab.metaString("projectName"), path,
        if (FileDocumentClassifier.classify(path) == FileDocumentViewer.AUDIO) MediaKind.AUDIO else MediaKind.VIDEO)
    val context = LocalContext.current.applicationContext
    var pending by remember { mutableStateOf<Pair<ApiClient, MediaSource>?>(null) }
    var downloading by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val target = pending
        pending = null
        if (uri != null) model.scope.launch {
            downloading = true
            try {
                if (target == null) throw IOException("The download was interrupted. Choose Download again.")
                withContext(Dispatchers.IO) {
                    val output = context.contentResolver.openOutputStream(uri, "w") ?: throw IOException("Cannot open the chosen destination.")
                    output.use { downloadMedia(target.first, target.second, it) }
                }
                model.toast(ErrorToastMessage("Download saved", target.second.path.substringAfterLast('/'), kind = ErrorToastMessage.Kind.SUCCESS))
            } catch (error: Exception) {
                val removed = withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }.getOrDefault(false)
                }
                if (error is CancellationException) throw error
                model.toast(ErrorToastMessage("Download failed", "Try again." + if (removed) "" else " Remove the partial file from the chosen destination."))
            } finally { downloading = false }
        }
    }
    val download: (() -> Unit)? = if (downloading || pending != null) null else ({
        pending = api to source
        val filename = path.substringAfterLast('/').substringAfterLast('\\').replace(Regex("[\\x00-\\x1f]"), "_")
        try { picker.launch(filename.ifBlank { "media" }) }
        catch (_: Exception) { pending = null; model.toast(ErrorToastMessage("The system file picker is unavailable.")) }
    })
    // Original / Smooth (video-preview.tsx), remembered on this device: a phone starts on Smooth, a tablet on Original.
    val mobile = LocalPpmMobile.current
    val prefs = remember(context) { PrefsStore(context) }
    var quality by remember(prefs, mobile) { mutableStateOf(readVideoQuality(prefs, mobile)) }
    MediaFilePlayer(api, source, Modifier.fillMaxSize(), visible = LocalWindowContentVisible.current,
        smooth = source.kind == MediaKind.VIDEO && quality == VideoQuality.SMOOTH,
        toolbar = if (source.kind == MediaKind.VIDEO) { state ->
            explorerQualityToggle(state)?.let { toggle ->
                MediaQualityBar(toggle) { picked -> writeVideoQuality(prefs, picked); quality = picked }
            }
        } else null,
        onDownload = download,
    ) { failure, retry ->
        MediaFailureView(failure, download, retry)
    }
}

/** The bar over a video the device plays itself, holding Original / Smooth at its end (`video-preview.tsx`). */
@Composable
internal fun MediaQualityBar(toggle: QualityToggleState, onPick: (VideoQuality) -> Unit) {
    val tokens = LocalPpmTokens.current
    Column(Modifier.fillMaxWidth().testTag("video-quality-bar")) {
        Row(
            Modifier.fillMaxWidth().background(tokens.panel.color).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) { QualityToggle(toggle, onPick) }
        Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
    }
}
