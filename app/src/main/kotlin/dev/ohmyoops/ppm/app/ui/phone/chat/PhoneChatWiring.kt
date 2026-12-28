package dev.ohmyoops.ppm.app.ui.phone.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.app.ChatVoiceMessage
import dev.ohmyoops.ppm.app.ComposerAttachment
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.app.PREWARM_SETTLE_MILLIS
import dev.ohmyoops.ppm.app.PrewarmAsk
import dev.ohmyoops.ppm.app.ReviewTab
import dev.ohmyoops.ppm.app.TextInputFocus
import dev.ohmyoops.ppm.app.ui.rememberShellCodeActions
import dev.ohmyoops.ppm.app.ui.AccountUsageSheet
import dev.ohmyoops.ppm.app.ui.AntigravityUsagePanel
import dev.ohmyoops.ppm.app.ui.previewable
import dev.ohmyoops.ppm.app.ui.BottomSheet
import dev.ohmyoops.ppm.app.ui.LocalResetClock
import dev.ohmyoops.ppm.app.ui.designShotReader
import dev.ohmyoops.ppm.app.ui.LocalSheetContentTop
import dev.ohmyoops.ppm.app.ui.SwitchAccountView
import dev.ohmyoops.ppm.app.ui.SwitchAccountsState
import dev.ohmyoops.ppm.app.ui.rememberTurnChangesHost
import dev.ohmyoops.ppm.chat.AgentSessionOpener
import dev.ohmyoops.ppm.chat.AsyncQuestions
import dev.ohmyoops.ppm.chat.ChatImages
import dev.ohmyoops.ppm.chat.ChatTabs
import dev.ohmyoops.ppm.chat.LocalAgentSessionOpener
import dev.ohmyoops.ppm.chat.LocalAsyncQuestions
import dev.ohmyoops.ppm.chat.LocalChatImages
import dev.ohmyoops.ppm.chat.LocalChatTabs
import dev.ohmyoops.ppm.chat.LocalCodeBlockHost
import dev.ohmyoops.ppm.chat.LocalMarkdownImages
import dev.ohmyoops.ppm.chat.LocalShellCodeActions
import dev.ohmyoops.ppm.chat.LocalDesignShots
import dev.ohmyoops.ppm.chat.LocalToolImages
import dev.ohmyoops.ppm.chat.LocalTurnChanges
import dev.ohmyoops.ppm.chat.MarkdownImages
import dev.ohmyoops.ppm.chat.ReviewPhone
import dev.ohmyoops.ppm.chat.ReviewSheet
import dev.ohmyoops.ppm.chat.ReviewTabContext
import dev.ohmyoops.ppm.chat.ToolImages
import dev.ohmyoops.ppm.client.chatUsage
import dev.ohmyoops.ppm.client.usageContributing
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.ChatReply
import dev.ohmyoops.ppm.protocol.ParsedUserMessage
import dev.ohmyoops.ppm.protocol.QueuedMessage
import dev.ohmyoops.ppm.protocol.SessionFileChange
import dev.ohmyoops.ppm.protocol.UsageInfo
import dev.ohmyoops.ppm.protocol.TurnOptions
import dev.ohmyoops.ppm.protocol.agentTranscriptProvider
import dev.ohmyoops.ppm.state.QueuedEditDraft
import dev.ohmyoops.ppm.state.AgentSessionIdentity
import dev.ohmyoops.ppm.state.ChatController
import dev.ohmyoops.ppm.state.ChatState
import dev.ohmyoops.ppm.state.FooterUsageSummary
import dev.ohmyoops.ppm.state.RejectedSend
import dev.ohmyoops.ppm.state.SessionChangeList
import dev.ohmyoops.ppm.state.UsageCache
import dev.ohmyoops.ppm.state.UsageReader
import dev.ohmyoops.ppm.state.UsageScope
import dev.ohmyoops.ppm.state.UsageSnapshot
import dev.ohmyoops.ppm.state.accountUsageDisplayName
import dev.ohmyoops.ppm.state.accountUsagePlanLine
import dev.ohmyoops.ppm.state.limitRows
import dev.ohmyoops.ppm.state.manageUsageLink
import dev.ohmyoops.ppm.state.resolveAccountUsageBuckets
import dev.ohmyoops.ppm.state.workspace.SourceLine
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import java.io.File
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * What the tablet's ChatPane does for a chat tab besides drawing it, for the phone's chat: the
 * same state and calls, so the phone and the tablet behave alike.
 */

/**
 * ChatPane's effects on its tab: the server's title on the tab and in the lists, the opening
 * message taken, the new chat's prewarm, a refused message back in the box, and the files the
 * transcript's tools wrote counted for the session-changes chip.
 */
@Composable
internal fun PhoneChatTabEffects(model: AppModel, tab: ChatTab, chat: ChatController, state: ChatState) {
    QueuedMessageAnswerEffect(model, tab, chat, state)
    LaunchedEffect(state.title) {
        state.title?.takeIf { it.isNotEmpty() }?.let {
            tab.session?.let { session -> model.renameSession(session.id, it) }
            model.retitleTab(tab.tabId, it)
        }
    }
    LaunchedEffect(state.connected, state.sessionId) {
        if (state.connected && state.sessionId != null) model.pendingMessageTaken(tab)
    }
    val prewarm = if (tab.session == null && !tab.providerPending) {
        PrewarmAsk(tab.providerId, tab.permissionMode?.value, tab.claimedAccountId, chat.turnPicks)
    } else {
        null
    }
    DisposableEffect(tab, prewarm) {
        tab.prewarm = prewarm
        onDispose { if (tab.prewarm == prewarm) tab.prewarm = null }
    }
    LaunchedEffect(tab, prewarm) {
        if (prewarm == null) return@LaunchedEffect
        delay(PREWARM_SETTLE_MILLIS)
        model.newChats.prewarm(tab, prewarm)
    }
    LaunchedEffect(state.rejected) {
        val rejected = state.rejected ?: return@LaunchedEffect
        fun restore() {
            tab.restore(rejected)
            model.toast(ErrorToastMessage("Message not sent", "${rejected.message} Your text is back in the input${ChatVoiceMessage.backNote(rejected.content)}."))
        }
        if (tab.draft.text.isBlank() && tab.replyTo == null) {
            restore()
        } else {
            model.toast(ErrorToastMessage("Message not sent", rejected.message, ErrorToastMessage.Action("Restore", ::restore)))
        }
        chat.takeRejected()
    }
    val sessionChanges = tab.sessionChanges
    val itemsWithLive = remember(state.items, state.live, state.liveStartedAt) { state.itemsWithLive() }
    LaunchedEffect(sessionChanges, itemsWithLive, state.isRunning) {
        if (sessionChanges != null) {
            val (paths) = tab.sessionWrites.of(itemsWithLive)
            sessionChanges.update(paths, state.isRunning)
        }
    }
}

/** This chat's usage reading (`useUsage`), as ChatPane reads it: the session's account, cost and windows. */
internal class PhoneChatUsage(val reader: UsageReader, val shown: UsageSnapshot?, val loading: Boolean)

@Composable
internal fun rememberPhoneChatUsage(model: AppModel, tab: ChatTab, state: ChatState): PhoneChatUsage {
    val fallbackCache = remember { UsageCache() }
    val cache = model.usageCache ?: fallbackCache
    val reader = remember(cache, tab) {
        UsageReader(cache) { scope, refresh ->
            model.api?.chatUsage(scope.project, scope.providerId, scope.sessionId, scope.previewAccountId, refresh)
        }
    }
    val scope = if (tab.providerPending) null else UsageScope(tab.project, tab.providerId, tab.session?.id, tab.claimedAccountId)
    LaunchedEffect(reader, scope) {
        if (scope != null) reader.run(scope, model.newChats.preparation(tab.tabId))
    }
    val snapshot by reader.snapshot.collectAsState()
    val loading by reader.loading.collectAsState()
    // The stream's report of who served (`liveAccount`), taken once each, as ChatPane takes it.
    val coroutines = rememberCoroutineScope()
    val live = state.liveAccount
    SideEffect {
        if (live !== tab.liveAccountTaken) {
            val moved = live != null && live.id != tab.liveAccountTaken?.id
            tab.liveAccountTaken = live
            if (live != null) tab.servingAccount = live
            if (moved) coroutines.launch { reader.read(refresh = false) }
        }
    }
    return PhoneChatUsage(reader, reader.shown(scope, snapshot), loading)
}

/** "This session $0.0123", as the ··· menu shows the cost; "—" before any is known. */
internal fun phoneCostLabel(costUsd: Double?): String = costUsd?.let { "$" + String.format(Locale.US, "%.4f", it) } ?: "—"

/** A turn's running time as the stop bar shows it: `m:ss`, or `h:mm:ss` past an hour. */
internal fun phoneElapsedLabel(start: Instant, now: Instant): String {
    val seconds = (now.epochSecond - start.epochSecond).coerceAtLeast(0)
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

/**
 * How long the turn on screen has run, ticking each second: from when it started streaming
 * ([ChatState.liveStartedAt]) or, before that, from when this screen saw it start; null while idle.
 */
@Composable
internal fun rememberTurnElapsed(running: Boolean, liveStartedAt: Instant?): String? {
    var seenStart by remember { mutableStateOf<Instant?>(null) }
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(running) {
        if (!running) {
            seenStart = null
            return@LaunchedEffect
        }
        if (seenStart == null) seenStart = Instant.now()
        while (true) {
            now = Instant.now()
            delay(1_000)
        }
    }
    if (!running) return null
    val start = listOfNotNull(liveStartedAt, seenStart).minOrNull() ?: return null
    return phoneElapsedLabel(start, now)
}

/** The composer's files as the phone's tray shows them: a picture or a file, and how its upload goes. */
internal fun phoneDraftAttachments(attachments: List<ComposerAttachment>): List<PhoneDraftAttachment> = attachments.map { a ->
    val status = when (a.status) {
        ComposerAttachment.Status.UPLOADING -> "Uploading…"
        ComposerAttachment.Status.ERROR -> "Upload failed"
        ComposerAttachment.Status.READY -> a.file?.length()?.takeIf { it > 0 }?.let(::phoneFileSize) ?: "Ready"
    }
    PhoneDraftAttachment(a.id, a.name, status, a.isImage, previewable = a.previewable)
}

internal fun phoneFileSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

/** The session-changes chip as `SessionChangesChip` counts it: before the list is read, the files the transcript names. */
internal fun phoneChangesChip(files: List<SessionFileChange>, loaded: Boolean, unloadedCount: Int): PhoneChangesChipState? {
    if (!loaded) return if (unloadedCount > 0) PhoneChangesChipState(unloadedCount) else null
    if (files.isEmpty()) return null
    val (pending, reviewed) = SessionChangeList.splitReviewed(files)
    if (pending.isEmpty()) return PhoneChangesChipState(reviewed.size, allReviewed = true)
    val (added, removed) = SessionChangeList.totals(pending)
    return PhoneChangesChipState(pending.size, added, removed)
}

/** The session's changed files for the sheet, still-to-review first, each path relative to the project. */
internal fun phoneChangedFiles(files: List<SessionFileChange>, projectPath: String?): List<PhoneChangedFileItem> {
    val (pending, reviewed) = SessionChangeList.splitReviewed(files)
    return (pending + reviewed).map { file ->
        PhoneChangedFileItem(
            path = file.path,
            additions = file.additions ?: 0,
            deletions = file.deletions ?: 0,
            reviewed = file.reviewed,
            displayPath = SessionChangeList.displayPath(file.path, projectPath),
        )
    }
}

/**
 * The attach sheet's three ways in (Phone 1 E2), each handing what was picked to `model.attach`
 * as the composer's paperclip does: the photo picker, the camera writing into the cache's
 * `camera/` (which the images provider serves), and the system's file picker.
 */
internal class PhoneAttachPickers(val photos: () -> Unit, val camera: (() -> Unit)?, val files: () -> Unit)

@Composable
internal fun rememberPhoneAttachPickers(onPicked: (List<Uri>) -> Unit): PhoneAttachPickers {
    val context = LocalContext.current
    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) onPicked(uris)
    }
    val files = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) onPicked(uris)
    }
    // Where the camera was told to write: kept across the activity being recreated meanwhile.
    var photoPath by rememberSaveable { mutableStateOf<String?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val photo = photoPath?.let(::File)
        photoPath = null
        if (taken && photo != null && photo.length() > 0) onPicked(listOf(Uri.fromFile(photo)))
    }
    val hasCamera = remember(context) { Intent(MediaStore.ACTION_IMAGE_CAPTURE).resolveActivity(context.packageManager) != null }
    return PhoneAttachPickers(
        photos = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
        camera = if (hasCamera) {
            {
                val photo = cameraFile(context)
                photoPath = photo.path
                camera.launch(FileProvider.getUriForFile(context, "${context.packageName}.images", photo))
            }
        } else {
            null
        },
        files = { files.launch("*/*") },
    )
}

/** A fresh file for the camera, the last one gone (it was copied into the message box), named as Chrome names its own. */
private fun cameraFile(context: Context): File {
    val dir = File(context.cacheDir, "camera").apply {
        deleteRecursively()
        mkdirs()
    }
    return File.createTempFile(System.currentTimeMillis().toString(), ".jpg", dir)
}

/**
 * What ChatPane hands the transcript around it: the chat's pictures, the tabs its cards open, the
 * terminal its code runs in, its agents, the async questions' answer and the turns' change pills.
 */
@Composable
internal fun PhoneTranscriptLocals(model: AppModel, tab: ChatTab, chat: ChatController, state: ChatState, content: @Composable () -> Unit) {
    val images = rememberChatImages(model, tab.project)
    val toolImages = remember(tab.project) { ToolImages { model.toolImage(tab.project, it) } }
    val markdownImages = remember(tab.project) {
        object : MarkdownImages {
            override suspend fun local(path: String) = model.toolImage(tab.project, path)
            override suspend fun web(url: String) = model.webImage(url)
        }
    }
    val tabs = remember(tab.project, tab.session?.id) {
        object : ChatTabs {
            override fun openFile(path: String) = model.openFileTab(tab.project, path)
            override fun openDiff(path: String, original: String, modified: String) = model.openDiffTab(tab.project, path, original, modified)
            override fun openToolFile(tool: String, path: String, line: Int?) {
                tab.session?.let { model.openToolFileTab(tab.project, it.id, tool, path, line) }
            }
            override fun openFileOrSearch(path: String, line: SourceLine?) = model.openFileOrSearch(tab.project, path, line)
            override fun openFilePath(path: String) = model.openFilePath(path, tab.project)
        }
    }
    val sessionId = tab.session?.id ?: state.sessionId
    val identity = AgentSessionIdentity(tab.project, agentTranscriptProvider(tab.providerId), sessionId.orEmpty())
    // A phone opens an agent's session in its sheet, as ChatPane does on a phone.
    val agents = remember(identity) { AgentSessionOpener(identity) { payload, fallback -> if (payload.sessionId.isNotEmpty()) model.openAgentSession(payload, fallback) } }
    val turnChanges = rememberTurnChangesHost(model, tab, state)
    CompositionLocalProvider(
        LocalChatImages provides images,
        LocalToolImages provides toolImages,
        LocalDesignShots provides designShotReader(model.api),
        LocalMarkdownImages provides markdownImages,
        LocalChatTabs provides tabs,
        LocalShellCodeActions provides rememberShellCodeActions(model, tab.project),
        LocalCodeBlockHost provides dev.ohmyoops.ppm.app.ui.rememberCodeBlockHost(tab.tabId, tab.project),
        LocalAgentSessionOpener provides agents,
        *dev.ohmyoops.ppm.app.ui.chatToolLocals(model, tab, chat, state),
        LocalAsyncQuestions provides AsyncQuestions(
            state.items,
            state.queue,
            if (state.connected) { text -> chat.send(text, TurnOptions(permissionMode = tab.permissionMode?.value), sendNow = true) } else null,
        ),
        LocalTurnChanges provides turnChanges,
        content = content,
    )
}

/**
 * The session's Review, opened from the changes sheet on [path] (`openSessionReview`): the
 * phone's Review layout over the chat. It holds its own review of the same session rather than
 * opening the workspace's session-review tab (which a phone shows in Source Control), so it closes back onto the chat.
 */
internal class PhoneSessionReview(val review: ReviewTab)

internal fun openPhoneSessionReview(model: AppModel, tab: ChatTab, title: String?, paths: List<String>, path: String?): PhoneSessionReview? {
    val session = tab.session ?: return null
    val api = model.api ?: return null
    val review = ReviewTab("phone-session-review:${session.id}", tab.project, session.id)
    review.follow(
        WorkspaceTab(
            id = review.tabId,
            type = "session-review",
            title = if (!title.isNullOrEmpty()) "Changes: $title" else "Session changes",
            projectId = tab.project,
            metadata = buildJsonObject {
                put("projectName", tab.project)
                put("sessionId", session.id)
                put("providerId", tab.providerId)
                if (!title.isNullOrEmpty()) put("chatTitle", title)
                put("paths", JsonArray(paths.map(::JsonPrimitive)))
                if (path != null) {
                    put("select", buildJsonObject { put("path", path); put("at", System.currentTimeMillis()) })
                }
            },
        ),
    )
    // An answer in the Review changes what the chip's list holds, as `reviewAnswered` tells the chat.
    review.start(api, model.scope, model.sessionTurns) { tab.sessionChanges?.takeIf { it.loaded.value }?.refresh() }
    return PhoneSessionReview(review)
}

@Composable
internal fun PhoneSessionReviewOverlay(model: AppModel, opened: PhoneSessionReview, onClose: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val review = opened.review
    DisposableEffect(review) { onDispose { review.stop() } }
    val shown = review.review ?: return
    val entries by model.sessionTurns.entries.collectAsState()
    val statusBar = WindowInsets.statusBars.getTop(LocalDensity.current)
    val listSheet: ReviewSheet = remember(statusBar) {
        val sheetMax = Modifier.layout { measurable, constraints ->
            val max = ((constraints.maxHeight - statusBar) * 0.85f).toInt().coerceIn(constraints.minHeight, constraints.maxHeight)
            val placeable = measurable.measure(constraints.copy(maxHeight = max))
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        }
        val open: ReviewSheet = { dismiss, content -> BottomSheet(dismiss, sheetMax) { content(LocalSheetContentTop.current) } }
        open
    }
    val sheet: ReviewSheet = remember {
        val open: ReviewSheet = { dismiss, content -> BottomSheet(dismiss) { content(LocalSheetContentTop.current) } }
        open
    }
    val ctx = ReviewTabContext(
        projectPath = model.projects.firstOrNull { it.name == review.project }?.path,
        providerId = review.providerId,
        chatTitle = review.chatTitle,
        turns = entries[review.sessionId]?.byCall.orEmpty(),
        openChat = onClose,
        openFile = {
            model.openFileTab(review.project, it)
            onClose()
        },
        // The chat already showing this session takes the jump (`ChatTranscriptView.jumpRequest`).
        showInChat = { turn, call ->
            model.showInChat(review, turn.messageId, call)
            onClose()
        },
        typing = { TextInputFocus.focused },
        ownsKeys = { true },
        sheet = sheet,
        listSheet = listSheet,
    )
    Column(Modifier.fillMaxSize().background(tokens.bgSolid.color).testTag("phone-session-review")) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(tokens.panel.color)
                .cssBorder(tokens.border.color, sides = CssSides.Bottom)
                .padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .ppmClickable(shape = CircleShape, onClickLabel = "Back to chat", onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                PpmIcon(ProductIcon.ArrowLeft, 18.dp, tokens.text.color)
            }
            BasicText(
                review.chatTitle?.let { "Changes: $it" } ?: "Session changes",
                Modifier.weight(1f),
                style = ppmText(14f, FontWeight.SemiBold, lineHeight = 19f).copy(color = tokens.text.color),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            ReviewPhone(shown, ctx)
        }
    }
}

/** "5h 34% · Wk 12% · Fable 25%", the account chip's usage text, from the usage the footer's rings show. */
internal fun phoneAccountUsageText(summary: FooterUsageSummary): String? =
    buildList {
        summary.fiveHourPct?.let { add("5h $it%") }
        summary.weekPct?.let { add("Wk $it%") }
        for (scoped in summary.scoped) {
            add("${scoped.label} ${scoped.pct}%")
        }
    }.joinToString(" · ").ifEmpty { null }

/**
 * The account chip's sheet: the ··· menu's "Switch account" view (`switch-account-view.tsx`), on
 * the same accounts and the same pick (`model.selectAccount`), as a phone's footer popover is a sheet.
 */
@Composable
internal fun PhoneAccountSheet(
    model: AppModel,
    tab: ChatTab,
    usage: PhoneChatUsage,
    summary: FooterUsageSummary,
    switcher: SwitchAccountsState,
    onDismiss: () -> Unit,
    onViewUsage: (() -> Unit)? = null,
) {
    if (tab.providerId == "antigravity") {
        // The tablet footer's Antigravity usage: its accounts, their quota with its age and a stale
        // warning, and the pick for this chat.
        BottomSheet(onDismiss, Modifier.testTag("phone-account-sheet")) {
            val shown = usage.shown?.usage ?: UsageInfo()
            AntigravityUsagePanel(
                model = model,
                usage = shown,
                loading = usage.loading,
                lastFetchedAt = usage.shown?.fetchedAt,
                selectedAccountId = tab.servingAccount?.id ?: tab.claimedAccountId ?: shown.activeAccountId,
                onSelectAccount = if (!tab.providerPending && !tab.firstSendPending) {
                    { id, label -> model.selectAccount(tab, id, label) { usage.reader.read(refresh = false) } }
                } else {
                    null
                },
                onReload = { usage.reader.read(refresh = true) },
                onClose = onDismiss,
            )
        }
        return
    }
    val providerName = if (tab.providerId == "codex") "Codex" else "Claude"
    val select: (suspend (String, String) -> String?)? = if (!tab.providerPending && !tab.firstSendPending) {
        { id, label ->
            model.selectAccount(tab, id, label) { usage.reader.read(refresh = false) }.also { error -> if (error == null) switcher.reload() }
        }
    } else {
        null
    }
    val accounts = {
        onDismiss()
        model.openSettings("accounts")
    }
    BottomSheet(onDismiss, Modifier.testTag("phone-account-sheet")) {
        SwitchAccountView(
            accounts = switcher.accounts,
            loading = switcher.loading,
            currentId = summary.currentId,
            providerName = providerName,
            onBack = onDismiss,
            onPick = select,
            onPicked = onDismiss,
            onReauth = { accounts() },
            onAddAccount = accounts,
            onManage = accounts,
            onViewUsage = onViewUsage,
        )
    }
}

/**
 * The phone's "Account and usage" bottom sheet (ppm/180): every limit for the current chat's
 * account (including per-model scoped limits) and, for Claude, what has been using them up.
 */
@Composable
internal fun PhoneAccountUsageSheet(
    model: AppModel,
    tab: ChatTab,
    usage: PhoneChatUsage,
    summary: FooterUsageSummary,
    switcher: SwitchAccountsState,
    onSwitchAccount: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val now = LocalResetClock.current()
    val isClaude = tab.providerId.isEmpty() || tab.providerId == "claude"
    val currentId = summary.currentId
    val claudeInfo = if (isClaude && currentId != null) switcher.claudeInfoById[currentId] else null
    val claudeEntry = if (isClaude && currentId != null) switcher.claudeUsageById[currentId] else null
    val listed = switcher.accounts.firstOrNull { it.id == currentId }
    val buckets = resolveAccountUsageBuckets(
        usageInfo = usage.shown?.usage,
        usageMatches = summary.usageMatches,
        claudeEntry = claudeEntry,
        listed = listed,
    )
    val rows = remember(buckets, now) { limitRows(buckets, now) }
    val accountName = accountUsageDisplayName(claudeInfo, summary.accountLabel)
    val planLine = accountUsagePlanLine(tab.providerId, claudeInfo, summary.plan)
    val manage = manageUsageLink(tab.providerId)

    AccountUsageSheet(
        account = accountName,
        plan = planLine,
        rows = rows,
        manage = manage,
        showContributing = isClaude,
        contributingAccountId = currentId,
        loadContributing = if (isClaude) {
            { range, accountId ->
                model.api?.usageContributing(range, accountId) ?: throw IllegalStateException("Not connected")
            }
        } else {
            null
        },
        onRefresh = { scope.launch { usage.reader.read(refresh = true) } },
        onSwitchAccount = onSwitchAccount,
        onClose = onDismiss,
    )
}

/**
 * A queued message asked back with Edit joins what is in the composer, its reply with it, the
 * way Claude Code's Up puts queued messages back into the input; one the AI already started on
 * says so. Shared by the phone's chat and the tablet's ChatPane.
 */
@Composable
internal fun QueuedMessageAnswerEffect(model: AppModel, tab: ChatTab, chat: ChatController, state: ChatState) {
    LaunchedEffect(state.queueAnswer) {
        val answer = state.queueAnswer ?: return@LaunchedEffect
        val content = answer.content
        if (content != null) {
            tab.putQueuedText(content)
        } else {
            answer.error?.let { model.toast(ErrorToastMessage(it, kind = ErrorToastMessage.Kind.INFO)) }
        }
        chat.queueAnswerTaken()
    }
    LaunchedEffect(state.queue) { tab.queuedEditSettled(state.queue) }
    LaunchedEffect(state.queueEditReply) {
        val reply = state.queueEditReply ?: return@LaunchedEffect
        val error = reply.error
        if (error != null && tab.queuedEdit.link?.id == reply.id) model.toast(ErrorToastMessage(error, kind = ErrorToastMessage.Kind.INFO))
        tab.queuedEditAnswered(reply.id, error)
        chat.queueEditReplyTaken()
    }
    // A server that does not know `queue_edit_start` says nothing at all.
    val unanswered = tab.queuedEdit.unanswered
    LaunchedEffect(tab.queuedEdit.link, unanswered, state.connected) {
        if (!unanswered || !state.connected) return@LaunchedEffect
        delay(QUEUED_EDIT_ANSWER_MS)
        tab.abandonQueuedEdit()?.let(chat::takeBackQueued)
    }
}

internal const val QUEUED_EDIT_ANSWER_MS = 4_000L

/** Edit on a queued message (`beginQueuedEdit`): in place, or taken back from a server that cannot. */
internal fun editQueuedMessage(model: AppModel, tab: ChatTab, chat: ChatController, id: String) {
    val message = chat.state.value.queue.firstOrNull { it.id == id } ?: return
    if (tab.queuedEditUnsupported) chat.takeBackQueued(id)
    else if (tab.beginQueuedEdit(message)) chat.startQueuedEdit(id)
    else model.toast(ErrorToastMessage(QueuedEditDraft.BLOCKED, kind = ErrorToastMessage.Kind.INFO))
}

/** The images a chat in [project] was sent, read with the server's credentials (`useAuthBlob`). */
@Composable
internal fun rememberChatImages(model: AppModel, project: String): ChatImages = remember(project) {
    object : ChatImages {
        override suspend fun load(path: String) = model.chatImage(project, path)
        override suspend fun read(path: String) = model.chatImageFile(project, path)
    }
}

/**
 * The server's queue as the stack shows it, each message parsed as the sent bubble parses it
 * (`parseUserMessage`): the typed text without the reply or attachment markers it carries, and
 * the attachments apart, for their thumbnails.
 */
internal fun phoneQueuedMessages(queue: List<QueuedMessage>): List<PhoneQueuedMessage> = queue.map {
    val parsed = ParsedUserMessage.parse(it.content)
    PhoneQueuedMessage(it.id, parsed.typedText.trim(), it.imageCount, parsed.files, parsed.terminalBlocks.isNotEmpty(), it.paused, it.canEdit)
}
