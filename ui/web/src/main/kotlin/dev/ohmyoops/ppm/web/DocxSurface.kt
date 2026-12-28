package dev.ohmyoops.ppm.web

import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import dev.ohmyoops.ppm.design.LocalPpmTheme
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmLog
import java.io.ByteArrayInputStream

/** Sanitized Word HTML only. No script, app origin, bridge, file/content access or navigation. */
@Composable
fun DocxSurface(
    safeHtml: String,
    onLink: (String) -> Unit,
    onCrash: () -> Unit,
    modifier: Modifier = Modifier,
    /** false refuses the document's own http(s) pictures and styles (a report card's file). */
    remoteSubresources: Boolean = true,
) {
    val tokens = LocalPpmTokens.current
    val dark = LocalPpmTheme.current.isDark
    val html = remember(safeHtml, tokens, dark) { docxPage(safeHtml, tokens, dark) }
    LockedDocumentView(html, remoteSubresources, blockNetwork = false, onLink, onCrash, modifier)
}

/**
 * An HTML file nobody has checked (a report card's): no script, no storage, no bridge, nothing
 * fetched from anywhere, and a link leaves the app only on a tap.
 */
@Composable
fun UntrustedHtmlSurface(html: String, onLink: (String) -> Unit, onCrash: () -> Unit, modifier: Modifier = Modifier) {
    val page = remember(html) { untrustedPage(html) }
    LockedDocumentView(page, remoteSubresources = false, blockNetwork = true, onLink, onCrash, modifier)
}

private const val UNTRUSTED_POLICY = "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; " +
    "img-src data:; style-src 'unsafe-inline' data:; font-src data:; media-src data:; form-action 'none'\">"

/**
 * The file with a content policy in front, and some of its markup renamed. `<link>`: nothing it names
 * may load, and a preconnect or DNS hint would reach out without asking the client below. `<form>`: a
 * GET form reaches the client's link handler before the policy's `form-action` does, so a tap on its
 * button would open the address. `srcdoc`: an entity-written form inside it would escape that rename.
 */
internal fun untrustedPage(html: String): String {
    val inert = html.replace(Regex("<(link|form)(?=[\\s/>])", RegexOption.IGNORE_CASE), "<ppm-$1")
        .replace(Regex("(?<=[\\s/\"'])srcdoc(?=\\s*=)", RegexOption.IGNORE_CASE), "ppm-srcdoc")
    val doctype = Regex("^\\s*<!doctype[^>]*>", RegexOption.IGNORE_CASE).find(inert)?.value.orEmpty()
    return doctype + UNTRUSTED_POLICY + inert.substring(doctype.length)
}

internal enum class DocumentLoad { LOAD, FONT, BLOCK }

/** What the locked view does with one request of the page it shows. */
internal fun documentLoad(scheme: String?, host: String?, mainFrame: Boolean, remoteSubresources: Boolean): DocumentLoad = when {
    scheme == "data" -> DocumentLoad.LOAD
    host == DOCX_HOST -> DocumentLoad.FONT
    remoteSubresources && !mainFrame && scheme in setOf("http", "https") -> DocumentLoad.LOAD
    else -> DocumentLoad.BLOCK
}

/** Whether a navigation is handed to the app: a tap, on an address that leads out of the page. */
internal fun documentLinkOpens(scheme: String?, host: String?, mainFrame: Boolean, gesture: Boolean): Boolean =
    mainFrame && gesture && host != DOCX_HOST && scheme in setOf("http", "https", "mailto")

@Composable
private fun LockedDocumentView(
    html: String,
    remoteSubresources: Boolean,
    blockNetwork: Boolean,
    onLink: (String) -> Unit,
    onCrash: () -> Unit,
    modifier: Modifier,
) {
    val link by rememberUpdatedState(onLink)
    val crash by rememberUpdatedState(onCrash)
    AndroidView(factory = { context ->
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.blockNetworkLoads = blockNetwork
            settings.textZoom = 100
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val url = request.url
                    if (url.host == DOCX_HOST && url.path == "/" && url.fragment != null) return false
                    if (documentLinkOpens(url.scheme, url.host, request.isForMainFrame, request.hasGesture())) link(url.toString())
                    return true
                }

                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                    val uri = request.url
                    return when (documentLoad(uri.scheme, uri.host, request.isForMainFrame, remoteSubresources)) {
                        DocumentLoad.LOAD -> null
                        DocumentLoad.FONT -> docxFontResources[uri.path]
                            ?.let { WebResourceResponse("font/ttf", null, context.resources.openRawResource(it)) }
                            ?: blockedDocumentResource()
                        DocumentLoad.BLOCK -> blockedDocumentResource()
                    }
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    PpmLog.renderError("DocxSurface", rendererGone(detail))
                    crash()
                    return true
                }
            }
        }
    }, update = { view ->
        if (view.tag != html) {
            view.tag = html
            view.loadDataWithBaseURL("https://$DOCX_HOST/", html, "text/html", "utf-8", null)
        }
    }, onRelease = { it.stopLoading(); it.destroy() }, modifier = modifier)
}

internal const val DOCX_HOST = "ppm-document.invalid"
private fun blockedDocumentResource() = WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(byteArrayOf()))
