package dev.ohmyoops.ppm.app.ui.assistant

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.files.FileCodeView
import dev.ohmyoops.ppm.app.ui.files.FileDocxView
import dev.ohmyoops.ppm.app.ui.phone.files.PhoneXlsxViewerHost
import dev.ohmyoops.ppm.chat.LocalAppLinkHandler
import dev.ohmyoops.ppm.chat.LocalChatSessionOpener
import dev.ohmyoops.ppm.chat.LocalChatTabs
import dev.ohmyoops.ppm.chat.LocalLocalPathLinks
import dev.ohmyoops.ppm.chat.LocalMarkdownImages
import dev.ohmyoops.ppm.chat.MarkdownView
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.CardFileTarget
import dev.ohmyoops.ppm.client.cardFileOpen
import dev.ohmyoops.ppm.client.cardFileText
import dev.ohmyoops.ppm.client.readDocxHtml
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.protocol.CardFile
import dev.ohmyoops.ppm.state.assistant.CARD_TEXT_PREVIEW_MAX_BYTES
import dev.ohmyoops.ppm.state.assistant.CardFileView
import dev.ohmyoops.ppm.state.assistant.CardFileViewMode
import dev.ohmyoops.ppm.web.UntrustedHtmlSurface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TOO_LARGE = "This file is too large to read here."
private const val NOT_OPENED = "This file could not be opened"
private const val USE_DOWNLOAD = "Use Download to save it."

/**
 * A report card's text file or office document (`open-card-file.ts`): the web opens an editor tab on
 * the server's path; here text is read from the card's own bytes and drawn in the app's viewers, and
 * only a workbook or document is opened by path. Nothing in the file loads anything or opens anything
 * of PPM's: the file may come from anywhere.
 */
@Composable
internal fun CardFileDocument(model: AppModel, api: ApiClient, file: CardFile, view: CardFileView, download: (CardFile) -> Unit) {
    when {
        view.tooLarge -> WhiteLines(TOO_LARGE, USE_DOWNLOAD)
        view.mode == CardFileViewMode.MARKDOWN || view.mode == CardFileViewMode.CODE -> CardFileTextView(api, file, view)
        else -> CardFileOffice(model, api, file, view.mode, download)
    }
}

private sealed interface Read<out T> {
    data object Loading : Read<Nothing>
    data class Done<T>(val value: T) : Read<T>
    data class Failed(val message: String) : Read<Nothing>
}

@Composable
private fun <T> rememberRead(vararg keys: Any?, read: suspend () -> T): Read<T> {
    var state by remember(*keys) { mutableStateOf<Read<T>>(Read.Loading) }
    LaunchedEffect(*keys) {
        state = try {
            Read.Done(withContext(Dispatchers.IO) { read() })
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Read.Failed(error.message ?: NOT_OPENED)
        }
    }
    return state
}

@Composable
private fun CardFileTextView(api: ApiClient, file: CardFile, view: CardFileView) {
    val read = rememberRead(api, file.id) { api.cardFileText(file.id, CARD_TEXT_PREVIEW_MAX_BYTES) }
    when (read) {
        Read.Loading -> Spinner()
        is Read.Failed -> WhiteLines(NOT_OPENED, read.message, alert = true)
        is Read.Done -> {
            val text = read.value
            if (text == null) {
                WhiteLines(TOO_LARGE, USE_DOWNLOAD)
                return
            }
            // Markdown and HTML show the page first, as the web's editor tab does.
            val drawn = view.mode == CardFileViewMode.MARKDOWN || view.language == "html"
            var source by rememberSaveable(file.id) { mutableStateOf(!drawn) }
            Column(Modifier.fillMaxSize().background(LocalPpmTokens.current.bgSolid.color)) {
                if (drawn) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.End) {
                        CompositionLocalProvider(LocalCardButtonStandard provides true) {
                            CardButton(if (source) "Preview" else "Code", { source = !source }, Modifier.testTag("card-file-source-toggle"))
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        source -> FileCodeView(
                            text, view.language, wrap = LocalPpmMobile.current, lineNumber = null, endLine = null, revealAt = null,
                            modifier = Modifier.fillMaxSize().testTag("card-file-code"),
                        )
                        view.mode == CardFileViewMode.MARKDOWN -> CardFileMarkdown(text)
                        else -> CardFileHtml(text)
                    }
                }
            }
        }
    }
}

/** Raw HTML is left as text, no picture is fetched, and a link leads out of the app only when it is a web or mail address. */
@Composable
private fun CardFileMarkdown(text: String) {
    val open = rememberWebLinkOpener()
    CompositionLocalProvider(
        LocalMarkdownImages provides null,
        LocalLocalPathLinks provides null,
        LocalChatTabs provides null,
        LocalChatSessionOpener provides null,
        LocalAppLinkHandler provides { href -> open(href); true },
    ) {
        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("card-file-markdown")) {
            MarkdownView(text, Modifier.fillMaxWidth(), rawHtml = false)
        }
    }
}

@Composable
private fun CardFileHtml(text: String) {
    val open = rememberWebLinkOpener()
    var crashed by remember(text) { mutableStateOf(false) }
    if (crashed) WhiteLines("The preview stopped.", USE_DOWNLOAD, alert = true)
    else UntrustedHtmlSurface(text, onLink = open, onCrash = { crashed = true }, modifier = Modifier.fillMaxSize().testTag("card-file-html"))
}

@Composable
private fun rememberWebLinkOpener(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { href ->
            val uri = href.toUri()
            if (uri.scheme?.lowercase() in setOf("http", "https", "mailto")) {
                // No app may take the address; that is no crash.
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
}

@Composable
private fun CardFileOffice(model: AppModel, api: ApiClient, file: CardFile, mode: CardFileViewMode, download: (CardFile) -> Unit) {
    val read = rememberRead(api, file.id) { api.cardFileOpen(file.id) }
    when (read) {
        Read.Loading -> Spinner()
        is Read.Failed -> WhiteLines(NOT_OPENED, read.message, alert = true)
        is Read.Done -> {
            val target = read.value
            if (target.isPpmCopy) {
                var saved by rememberSaveable(file.id) { mutableStateOf(false) }
                LaunchedEffect(file.id) {
                    if (!saved) {
                        saved = true
                        download(file)
                    }
                }
                WhiteLines("PPM's copy of this file cannot be previewed yet.", USE_DOWNLOAD)
            } else if (mode == CardFileViewMode.SHEET) {
                PhoneXlsxViewerHost(model, target.projectName, target.filePath, Modifier.fillMaxSize().testTag("card-file-sheet"))
            } else {
                CardFileDocx(model, api, target)
            }
        }
    }
}

@Composable
private fun CardFileDocx(model: AppModel, api: ApiClient, target: CardFileTarget) {
    val read = rememberRead(api, target) { api.readDocxHtml(target.projectName, target.filePath) }
    when (read) {
        Read.Loading -> Spinner()
        is Read.Failed -> WhiteLines(NOT_OPENED, read.message, alert = true)
        is Read.Done -> Box(Modifier.fillMaxSize().testTag("card-file-docx"), Alignment.Center) {
            FileDocxView(model, read.value, remoteSubresources = false)
        }
    }
}
