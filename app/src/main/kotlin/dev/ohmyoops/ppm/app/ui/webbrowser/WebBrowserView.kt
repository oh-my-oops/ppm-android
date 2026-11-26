package dev.ohmyoops.ppm.app.ui.webbrowser

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.ui.ConfirmDialog
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.client.clearWebBrowserData
import dev.ohmyoops.ppm.client.downloadWebBrowserFile
import dev.ohmyoops.ppm.client.startWebBrowser
import dev.ohmyoops.ppm.client.stopWebBrowser
import dev.ohmyoops.ppm.client.uploadWebBrowserFile
import dev.ohmyoops.ppm.client.webBrowserDownloadTicket
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.protocol.webbrowser.PointerButton
import dev.ohmyoops.ppm.protocol.webbrowser.TouchPhase
import dev.ohmyoops.ppm.protocol.webbrowser.TouchPoint
import dev.ohmyoops.ppm.protocol.webbrowser.WEB_BROWSER_MAX_TOUCH_POINTS
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserClientMessage
import dev.ohmyoops.ppm.protocol.webbrowser.WebBrowserServerMessage
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserConn
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserError
import dev.ohmyoops.ppm.state.webbrowser.WebBrowserViewState
import dev.ohmyoops.ppm.state.webbrowser.webBrowserScreen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** The tablet's floating window body (`WebBrowserWindowContent`): always the desktop layout. */
@Composable
fun WebBrowserWindow(model: AppModel, windowId: String) {
    WebBrowserHost(model, phone = false)
}

/** The browser as a tab (`WebBrowserTab`): what a phone gets, where there are no floating windows. */
@Composable
fun WebBrowserTab(model: AppModel, tabId: String) {
    WebBrowserHost(model, phone = LocalPpmMobile.current)
}

/** What the browser's controls do; [WebBrowserContent] only draws and calls these. */
internal class WebBrowserCallbacks(
    val send: (WebBrowserClientMessage) -> Unit = {},
    val patch: ((WebBrowserViewState) -> WebBrowserViewState) -> Unit = {},
    val reconnect: () -> Unit = {},
    val start: () -> Unit = {},
    val openSettings: () -> Unit = {},
    val toggleMute: () -> Unit = {},
    val clearData: () -> Unit = {},
    val closeBrowser: () -> Unit = {},
    val saveDownload: (WebBrowserServerMessage.Download) -> Unit = {},
    val pickFiles: (WebBrowserServerMessage.FileChooser) -> Unit = {},
    val openOutside: (String) -> Unit = {},
    val keyboard: () -> Unit = {},
    val pagePressed: () -> Unit = {},
)

/**
 * `WebBrowserView` over a live viewer: connects while the app is in front (the web connects while
 * the view is on screen), reports the picture area's size, and runs the REST calls behind the
 * buttons. Pictures are decoded off the main thread by [WebBrowserViewer]; this only collects them.
 */
@Composable
private fun WebBrowserHost(model: AppModel, phone: Boolean) {
    val api = model.api ?: return
    val context = LocalContext.current
    val viewer = remember(api) { WebBrowserViewer(api, context) }
    val session = viewer.session
    DisposableEffect(viewer) { onDispose { viewer.dispose() } }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(viewer, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> session.connect()
                Lifecycle.Event.ON_STOP -> session.close()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            session.close()
        }
    }

    val s by session.state.collectAsState()
    val picture by viewer.picture.collectAsState()
    var latency by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(viewer) {
        while (true) {
            latency = session.latencyMs
            delay(1000)
        }
    }
    var muted by remember { mutableStateOf(false) }
    SideEffect { viewer.muted = muted }

    val inputView = remember(context) { WebBrowserInputView(context) }
    SideEffect {
        inputView.acceptsInput = s.running
        inputView.send = { session.send(it) }
        inputView.onCopy = { session.send(WebBrowserClientMessage.COPY_REQUEST) }
        inputView.clipboardText = { viewer.clipboardText(context) }
    }

    // The picture area's size, sent as the page's viewport once open and 150 ms after each change.
    var surface by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current.density
    val open = s.conn == WebBrowserConn.OPEN
    LaunchedEffect(viewer, open, phone, density) {
        if (!open) return@LaunchedEffect
        var first = true
        snapshotFlow { surface }.collectLatest { px ->
            if (!first) delay(150)
            val w = (px.width / density).roundToInt()
            val h = (px.height / density).roundToInt()
            if (w >= 100 && h >= 100) session.send(WebBrowserClientMessage.Viewport(w, h, min(density.toDouble(), 3.0), phone))
            if (first) session.send(WebBrowserClientMessage.Visibility(true))
            first = false
        }
    }

    val scope = rememberCoroutineScope()
    val resolver = context.contentResolver
    val uriHandler = LocalUriHandler.current
    var saving by remember { mutableStateOf(emptySet<String>()) }
    var uploading by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }

    fun failed(title: String, e: Exception) {
        if (e is CancellationException) throw e
        model.toast(ErrorToastMessage(title, e.message))
    }

    var pendingSave by remember { mutableStateOf<WebBrowserServerMessage.Download?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri: Uri? ->
        val d = pendingSave
        pendingSave = null
        if (uri == null || d == null) return@rememberLauncherForActivityResult
        saving = saving + d.id
        scope.launch {
            try {
                // A one-use ticket: the file streams to the chosen document, never through memory whole.
                val ticket = api.webBrowserDownloadTicket(d.id)
                withContext(Dispatchers.IO) {
                    resolver.openOutputStream(uri)?.use { out -> api.downloadWebBrowserFile(ticket, out) } ?: error("Could not open the file to save into")
                }
                model.toast(ErrorToastMessage("Saved ${d.name}", kind = ErrorToastMessage.Kind.SUCCESS))
            } catch (e: Exception) {
                failed("Could not save ${d.name}", e)
            } finally {
                saving = saving - d.id
            }
        }
    }

    var pendingChooser by remember { mutableStateOf<WebBrowserServerMessage.FileChooser?>(null) }
    val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        val chooser = pendingChooser ?: return@rememberLauncherForActivityResult
        pendingChooser = null
        fun cancel() {
            session.send(WebBrowserClientMessage.FileCancel(chooser.chooserId))
            session.patch { it.copy(chooser = null) }
        }
        if (uris.isEmpty()) return@rememberLauncherForActivityResult cancel()
        uploading = true
        scope.launch {
            try {
                val ids = (if (chooser.multiple) uris else uris.take(1)).map { uri -> uploadDocument(api, resolver, uri) }
                session.send(WebBrowserClientMessage.FileChoose(chooser.chooserId, ids))
                session.patch { it.copy(chooser = null) }
            } catch (e: Exception) {
                cancel()
                failed("Could not upload the file", e)
            } finally {
                uploading = false
            }
        }
    }

    val callbacks = remember(viewer) {
        WebBrowserCallbacks(
            send = { session.send(it) },
            patch = { session.patch(it) },
            reconnect = { session.connect() },
            start = {
                session.patch { it.copy(error = null) }
                scope.launch {
                    try {
                        api.startWebBrowser()
                        session.connect()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val code = (e as? PpmError.Server)?.code ?: "start-failed"
                        session.patch { it.copy(error = WebBrowserError(code, e.message.orEmpty())) }
                    }
                }
            },
            openSettings = { model.openSettings("web-browser") },
            toggleMute = { muted = !muted },
            clearData = { confirmClear = true },
            closeBrowser = {
                scope.launch {
                    try {
                        api.stopWebBrowser()
                    } catch (e: Exception) {
                        failed("Could not close the browser", e)
                    }
                }
            },
            saveDownload = { d ->
                pendingSave = d
                saveLauncher.launch(d.name)
            },
            pickFiles = { chooser ->
                pendingChooser = chooser
                pickLauncher.launch(acceptMimeTypes(chooser.accept))
            },
            openOutside = { url -> runCatching { uriHandler.openUri(url) } },
            keyboard = { inputView.showKeyboard() },
            pagePressed = { if (!inputView.hasFocus()) inputView.requestFocus() },
        )
    }

    WebBrowserContent(
        s = s,
        picture = picture,
        phone = phone,
        latencyMs = latency,
        muted = muted,
        saving = saving,
        uploading = uploading,
        cb = callbacks,
        onSurfaceSize = { surface = it },
        inputHost = {
            // The page's keyboard: a 1 px, invisible editor the soft keyboard and IMEs type into.
            AndroidView(factory = { inputView }, modifier = Modifier.size(1.dp).alpha(0f))
        },
    )

    if (confirmClear) {
        ConfirmDialog(
            title = "Clear browsing data",
            message = "Clear the browser's logins, history and downloads on the host?",
            confirm = "Clear",
            confirmTestTag = "web-browser-clear-confirm",
            onConfirm = {
                confirmClear = false
                scope.launch {
                    try {
                        api.clearWebBrowserData()
                        model.toast(ErrorToastMessage("Browsing data cleared", kind = ErrorToastMessage.Kind.SUCCESS))
                    } catch (e: Exception) {
                        failed("Could not clear browsing data", e)
                    }
                }
            },
            onDismiss = { confirmClear = false },
        )
    }
}

/** A page's `accept` list (".png", "image/png") as the document picker's MIME types; anything it cannot name opens every file. */
internal fun acceptMimeTypes(accept: String): Array<String> {
    val types = accept.split(',').map { it.trim() }.filter { it.isNotEmpty() }
    if (types.isEmpty() || types.any { !it.contains('/') }) return arrayOf("*/*")
    return types.toTypedArray()
}

private suspend fun uploadDocument(api: ApiClient, resolver: android.content.ContentResolver, uri: Uri): String {
    var name = "file"
    var size = -1L
    withContext(Dispatchers.IO) {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getColumnIndex(OpenableColumns.DISPLAY_NAME).takeIf { it >= 0 }?.let { i -> c.getString(i)?.let { name = it } }
                c.getColumnIndex(OpenableColumns.SIZE).takeIf { it >= 0 && !c.isNull(it) }?.let { i -> size = c.getLong(i) }
            }
        }
    }
    return api.uploadWebBrowserFile(name, size) { resolver.openInputStream(uri) ?: error("Could not read $name") }
}

/**
 * `WebBrowserView` itself, with no socket: the tab strip and toolbar above the page on a tablet,
 * the page full height with the toolbar below on a phone, the screens over the page, and the panels.
 */
@Composable
internal fun WebBrowserContent(
    s: WebBrowserViewState,
    picture: ImageBitmap?,
    phone: Boolean,
    latencyMs: Long?,
    muted: Boolean,
    cb: WebBrowserCallbacks,
    modifier: Modifier = Modifier,
    saving: Set<String> = emptySet(),
    uploading: Boolean = false,
    onSurfaceSize: (IntSize) -> Unit = {},
    inputHost: @Composable () -> Unit = {},
) {
    val tokens = LocalPpmTokens.current
    var panel by remember { mutableStateOf<WbPanel?>(null) }
    val active = s.activeTab
    val running = s.running
    val send = cb.send
    val toolbar: @Composable () -> Unit = {
        WebBrowserToolbar(
            tab = active,
            latencyMs = latencyMs,
            downloads = s.doneDownloads,
            phone = phone,
            tabCount = s.tabs.size,
            a = WebBrowserToolbarActions(
                navigate = { send(WebBrowserClientMessage.Navigate(it)) },
                back = { send(WebBrowserClientMessage.BACK) },
                forward = { send(WebBrowserClientMessage.FORWARD) },
                reload = { send(WebBrowserClientMessage.RELOAD) },
                stop = { send(WebBrowserClientMessage.STOP) },
                showInfo = { panel = WbPanel.INFO },
                showDownloads = { panel = WbPanel.DOWNLOADS },
                showMenu = { panel = WbPanel.MENU },
                showTabs = { panel = WbPanel.TABS },
                keyboard = cb.keyboard,
            ),
        )
    }
    val stopBar: @Composable () -> Unit = {
        WebBrowserStatusBar(running, s.ramMB, s.tabs.size, s.idleStopAt) {
            panel = null
            cb.closeBrowser()
        }
    }
    Box(modifier.fillMaxSize().background(tokens.bgSolid.color).testTag("web-browser")) {
        Column(Modifier.fillMaxSize()) {
            if (!phone) {
                WebBrowserTabStrip(
                    s.tabs, s.activeTabId, s.maxTabs, vertical = false,
                    activate = { send(WebBrowserClientMessage.TabActivate(it)) },
                    close = { send(WebBrowserClientMessage.TabClose(it)) },
                    new = { send(WebBrowserClientMessage.TabOpen()) },
                )
                toolbar()
            }
            WebBrowserAiBanner(s.ai, takeBack = { send(WebBrowserClientMessage.AI_RELEASE) }, giveBack = { send(WebBrowserClientMessage.AI_RETURN) })
            WebBrowserBlockedBar(s.blocked) { cb.patch { it.copy(blocked = null) } }
            Box(
                Modifier.weight(1f).fillMaxWidth().clipToBounds().background(Color.White)
                    .onSizeChanged(onSurfaceSize)
                    .testTag("web-browser-page"),
            ) {
                Box(
                    Modifier.fillMaxSize()
                        .semantics { contentDescription = active?.let { "Page: ${it.title.ifEmpty { it.url }}" } ?: "Page" }
                        .webBrowserPointer(running, send, cb.pagePressed),
                ) {
                    if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                }
                Box(Modifier.align(Alignment.BottomStart)) { inputHost() }
                WebBrowserStateScreen(
                    webBrowserScreen(s),
                    reconnect = cb.reconnect,
                    start = cb.start,
                    takeover = { send(WebBrowserClientMessage.TAKEOVER) },
                    openSettings = cb.openSettings,
                )
                val dialog = s.dialog
                if (dialog != null && running) {
                    WebBrowserPageDialog(dialog) { accept, text ->
                        send(WebBrowserClientMessage.DialogAnswer(dialog.id, accept, text))
                        cb.patch { it.copy(dialog = null) }
                    }
                }
            }
            if (!phone) stopBar()
            if (phone) toolbar()
        }
        val close = { panel = null }
        when (panel) {
            WbPanel.INFO -> WebBrowserPanelFrame(phone, "Browser on the host", close) { WebBrowserInfoPanel(s, latencyMs) }
            WbPanel.DOWNLOADS -> WebBrowserPanelFrame(phone, "Downloads", close) { WebBrowserDownloadsPanel(s.downloads, saving, cb.saveDownload) }
            WbPanel.MENU -> WebBrowserPanelFrame(phone, null, close) {
                WebBrowserMenuPanel(
                    url = active?.url,
                    audioAvailable = s.audioAvailable,
                    muted = muted,
                    openOutside = cb.openOutside,
                    toggleMute = cb.toggleMute,
                    clear = {
                        panel = null
                        cb.clearData()
                    },
                    closeBrowser = {
                        panel = null
                        cb.closeBrowser()
                    },
                )
                if (phone && running) {
                    WebBrowserPanelDivider()
                    stopBar()
                }
            }
            WbPanel.TABS -> WebBrowserPanelFrame(phone, "Tabs", close) {
                WebBrowserTabStrip(
                    s.tabs, s.activeTabId, s.maxTabs, vertical = true,
                    activate = {
                        send(WebBrowserClientMessage.TabActivate(it))
                        panel = null
                    },
                    close = { send(WebBrowserClientMessage.TabClose(it)) },
                    new = {
                        send(WebBrowserClientMessage.TabOpen())
                        panel = null
                    },
                )
            }
            null -> Unit
        }
        val chooser = s.chooser
        if (chooser != null) {
            val cancel = {
                send(WebBrowserClientMessage.FileCancel(chooser.chooserId))
                cb.patch { it.copy(chooser = null) }
            }
            WebBrowserPanelFrame(phone, "Upload", cancel) {
                WebBrowserFileChooserPanel(chooser, uploading, pick = { cb.pickFiles(chooser) }, cancel = cancel)
            }
        }
    }
}

/**
 * The page's pointer input (`use-web-browser-input.ts`): a finger becomes `touch` — so the page
 * scrolls, pinches and long-presses itself — a mouse or pen becomes `pointer`, and a wheel `wheel`.
 * Positions are fractions of the picture area.
 */
private fun Modifier.webBrowserPointer(enabled: Boolean, send: (WebBrowserClientMessage) -> Unit, pressed: () -> Unit): Modifier {
    if (!enabled) return this
    return pointerInput(send) {
        val touches = LinkedHashMap<Long, TouchPoint>()
        var held = PointerButton.LEFT
        var lastPressAt = 0L
        var lastPressPos = Offset.Zero
        var clicks = 0
        try {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val w = size.width.coerceAtLeast(1).toFloat()
                    val h = size.height.coerceAtLeast(1).toFloat()
                    fun fx(p: Offset) = (p.x / w).coerceIn(0f, 1f).toDouble()
                    fun fy(p: Offset) = (p.y / h).coerceIn(0f, 1f).toDouble()
                    if (event.type == PointerEventType.Scroll) {
                        val c = event.changes.first()
                        // A wheel notch is one line on Android; the web's line mode is 16 px, Chrome scrolls ~100.
                        send(WebBrowserClientMessage.Wheel(fx(c.position), fy(c.position), c.scrollDelta.x * 100.0, c.scrollDelta.y * 100.0))
                        event.changes.forEach { it.consume() }
                        continue
                    }
                    var touchMoved = false
                    for (c in event.changes) {
                        if (c.type == PointerType.Touch) {
                            val id = c.id.value
                            when {
                                c.changedToDownIgnoreConsumed() -> {
                                    pressed()
                                    if (touches.size < WEB_BROWSER_MAX_TOUCH_POINTS) {
                                        touches[id] = TouchPoint((id % 1_000_000).toInt(), fx(c.position), fy(c.position))
                                        send(WebBrowserClientMessage.Touch(if (touches.size == 1) TouchPhase.START else TouchPhase.MOVE, touches.values.toList()))
                                    }
                                }
                                c.changedToUpIgnoreConsumed() -> if (touches.remove(id) != null) {
                                    send(WebBrowserClientMessage.Touch(TouchPhase.END, touches.values.toList()))
                                }
                                c.pressed && c.positionChanged() && id in touches -> {
                                    touches[id] = TouchPoint((id % 1_000_000).toInt(), fx(c.position), fy(c.position))
                                    touchMoved = true
                                }
                            }
                        } else {
                            when (event.type) {
                                PointerEventType.Press -> {
                                    pressed()
                                    held = when {
                                        event.buttons.isSecondaryPressed -> PointerButton.RIGHT
                                        event.buttons.isTertiaryPressed -> PointerButton.MIDDLE
                                        else -> PointerButton.LEFT
                                    }
                                    val near = abs(c.position.x - lastPressPos.x) < 8f && abs(c.position.y - lastPressPos.y) < 8f
                                    clicks = if (c.uptimeMillis - lastPressAt < 500 && near) min(3, clicks + 1) else 1
                                    lastPressAt = c.uptimeMillis
                                    lastPressPos = c.position
                                    send(WebBrowserClientMessage.Pointer(fx(c.position), fy(c.position), held, true, clicks))
                                }
                                PointerEventType.Release ->
                                    send(WebBrowserClientMessage.Pointer(fx(c.position), fy(c.position), held, false, clicks.coerceAtLeast(1)))
                                PointerEventType.Move ->
                                    send(WebBrowserClientMessage.Pointer(fx(c.position), fy(c.position), PointerButton.NONE, null))
                                else -> Unit
                            }
                        }
                        c.consume()
                    }
                    if (touchMoved) send(WebBrowserClientMessage.Touch(TouchPhase.MOVE, touches.values.toList()))
                }
            }
        } finally {
            // The gesture was taken away (the view left, input switched off): the page must not keep a finger down.
            if (touches.isNotEmpty()) send(WebBrowserClientMessage.Touch(TouchPhase.CANCEL, emptyList()))
        }
    }
}
