package dev.ohmyoops.ppm.app.ui.phone

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.phoneChatAreaTab
import dev.ohmyoops.ppm.app.ChatTab
import dev.ohmyoops.ppm.app.NewChatGate
import dev.ohmyoops.ppm.app.attach
import dev.ohmyoops.ppm.app.pendingSpecStart
import dev.ohmyoops.ppm.app.startSpec
import dev.ohmyoops.ppm.app.removeAttachment
import dev.ohmyoops.ppm.app.ui.ChatFindBar
import dev.ohmyoops.ppm.app.ui.ChatSideQuestion
import dev.ohmyoops.ppm.app.ui.ComposerPickerList
import dev.ohmyoops.ppm.app.ui.VoiceMessageEffects
import dev.ohmyoops.ppm.app.ui.openComposerPreview
import dev.ohmyoops.ppm.design.LocalImageViewer
import dev.ohmyoops.ppm.app.ui.voiceHolds
import dev.ohmyoops.ppm.app.ui.ChatSessionSchedulesChip
import dev.ohmyoops.ppm.app.ui.ConnectionChip
import dev.ohmyoops.ppm.app.ui.PickerVariant
import dev.ohmyoops.ppm.app.ui.phone.chat.QueuedEditLine
import dev.ohmyoops.ppm.app.ui.phone.chat.editQueuedMessage
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneContextMeterChip
import dev.ohmyoops.ppm.app.ui.rememberComposerPickers
import dev.ohmyoops.ppm.app.ui.PromptDialog
import dev.ohmyoops.ppm.app.ui.SessionDebugDialog
import dev.ohmyoops.ppm.app.ui.SessionHistoryPanel
import dev.ohmyoops.ppm.app.ui.SessionListPanel
import dev.ohmyoops.ppm.app.ui.rememberReconnectIndicator
import dev.ohmyoops.ppm.app.ui.rememberSwitchAccounts
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneAccountSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneAccountUsageSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneActivityChip
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneAttachSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneBackgroundCommand
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneChatScreen
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneChatTabEffects
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneModelEffortSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneModelOption
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneModesSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneProviderGateBar
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneProviderOption
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneReplyEditBanner
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneSessionChangesSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneSessionInfoData
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneSessionInfoSheet
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneSessionReview
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneSessionReviewOverlay
import dev.ohmyoops.ppm.app.ui.phone.chat.PhoneTranscriptLocals
import dev.ohmyoops.ppm.app.ui.phone.chat.rememberChatImages
import dev.ohmyoops.ppm.app.ui.phone.chat.openPhoneSessionReview
import dev.ohmyoops.ppm.app.ui.phone.chat.phoneAccountUsageText
import dev.ohmyoops.ppm.app.ui.phone.chat.phoneChangedFiles
import dev.ohmyoops.ppm.app.ui.phone.chat.phoneChangesChip
import dev.ohmyoops.ppm.app.ui.phone.chat.phoneCostLabel
import dev.ohmyoops.ppm.app.ui.phone.chat.phoneDraftAttachments
import dev.ohmyoops.ppm.app.ui.phone.chat.effortNotice
import dev.ohmyoops.ppm.app.ui.phone.chat.phoneElapsedLabel
import dev.ohmyoops.ppm.app.ui.phone.chat.shownEffort
import dev.ohmyoops.ppm.app.ui.phone.chat.phoneQueuedMessages
import dev.ohmyoops.ppm.app.ui.phone.chat.rememberPhoneAttachPickers
import dev.ohmyoops.ppm.app.ui.phone.chat.rememberPhoneChatUsage
import dev.ohmyoops.ppm.app.ui.phone.chat.rememberTurnElapsed
import dev.ohmyoops.ppm.app.ui.shell.OnboardingEntryRow
import dev.ohmyoops.ppm.chat.CONTINUE_AFTER_STOP
import dev.ohmyoops.ppm.chat.ChatEdits
import dev.ohmyoops.ppm.chat.ChatTranscriptView
import dev.ohmyoops.ppm.chat.FirstSendView
import dev.ohmyoops.ppm.chat.McpSignInBar
import dev.ohmyoops.ppm.chat.TurnStopBar
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.kit.Sheet
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.ProviderInfo
import dev.ohmyoops.ppm.protocol.ReplyReference
import dev.ohmyoops.ppm.protocol.TurnOptions
import dev.ohmyoops.ppm.state.NextOffers
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.first
import dev.ohmyoops.ppm.state.ChatController
import dev.ohmyoops.ppm.state.ComposerTurnChips
import dev.ohmyoops.ppm.app.ui.ComposerTurnChipRow
import dev.ohmyoops.ppm.app.ui.RecentPhotoChipHost
import dev.ohmyoops.ppm.app.ui.rememberTurnChips
import dev.ohmyoops.ppm.state.Effort
import dev.ohmyoops.ppm.state.ModelNames
import dev.ohmyoops.ppm.state.PermissionMode
import dev.ohmyoops.ppm.state.ReconnectStage
import dev.ohmyoops.ppm.state.offeredPromptSuggestion
import dev.ohmyoops.ppm.state.resolveFooterUsage
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import java.time.Instant
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@Composable
internal fun PhoneChatAreaHost(
    model: AppModel,
    tab: WorkspaceTab?,
    nav: PhoneNav,
    showHistoryInitially: Boolean = false,
) {
    val openChatTab = remember(tab, model.openTabs) { phoneChatAreaTab(tab, model.openTabs.map { it.first }) }
    // Read on every composition: the tab's chat is made after the tab appears (`syncChats`).
    val chatTab: ChatTab? = openChatTab?.let { model.chat(it.id) }
    PhoneChatContent(model, chatTab, openChatTab?.title, nav::visitTab, showHistoryInitially)
}

/**
 * The phone's chat for [chatTab] (none: the new-chat welcome, whose send opens one), wired as
 * ChatPane wires the tablet's. [visit] shows a workspace tab the chat opened (Logs, a new chat).
 */
@Composable
internal fun PhoneChatContent(
    model: AppModel,
    chatTab: ChatTab?,
    tabTitle: String?,
    visit: (String) -> Unit,
    showHistoryInitially: Boolean = false,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val chatController = chatTab?.controller
    val chatState = chatController?.state?.collectAsState()?.value

    // What ChatPane does for its tab besides drawing it: title, opening message, prewarm, refused sends, written files.
    if (chatTab != null && chatController != null && chatState != null) {
        key(chatTab) { PhoneChatTabEffects(model, chatTab, chatController, chatState) }
    }
    val usage = if (chatTab != null && chatState != null) key(chatTab) { rememberPhoneChatUsage(model, chatTab, chatState) } else null
    // The ··· menu's View, Bookmarks and Export, in Session info; kept here so an export outlives the sheet.
    val moreExtras = if (chatTab != null) key(chatTab) { dev.ohmyoops.ppm.app.ui.rememberChatMoreExtras(model, chatTab) } else null
    val usageInfo = usage?.shown?.usage
    val imageViewer = LocalImageViewer.current

    val fallbackDraft = remember { TextFieldState("") }
    val composerState = chatTab?.draft ?: fallbackDraft
    val turnChips = rememberTurnChips(chatTab)

    var showModelSheet by remember { mutableStateOf(false) }
    var showModesSheet by remember { mutableStateOf(false) }
    var showChangesSheet by remember { mutableStateOf(false) }
    var showSessionInfoSheet by remember { mutableStateOf(false) }
    var showAttachSheet by remember { mutableStateOf(false) }
    var showAccountSheet by remember { mutableStateOf(false) }
    var showUsageSheet by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var debugOpen by remember { mutableStateOf(false) }
    var reviewing by remember { mutableStateOf<PhoneSessionReview?>(null) }
    var showHistorySheet by remember(showHistoryInitially) { mutableStateOf(showHistoryInitially) }
    val providerId = chatTab?.providerId ?: "claude"
    // What the chat runs on, as the tablet composer's chip shows it: the session's model and effort
    // from `session_state`, or, before a session exists, the provider's defaults (ChatController).
    val catalog = model.models
    val catalogEntries = catalog?.entries?.collectAsState()?.value
    LaunchedEffect(catalog, providerId) { catalog?.load(providerId) }
    val stateModel = chatState?.model
    val catalogModels = remember(catalogEntries, providerId) { catalog?.models(providerId).orEmpty() }
    val effectiveModelId = ModelNames.effectiveModel(stateModel, providerId, catalogModels)
    val currentModelOption = catalogModels.firstOrNull { it.value == effectiveModelId }
    val modelLabel = remember(catalogEntries, stateModel, providerId) {
        catalog?.displayName(stateModel, providerId)
            ?: ModelNames.effectiveModel(stateModel, providerId)?.let(ModelNames::displayName)
            ?: "Model"
    }
    val rawEffortValue = chatState?.effort ?: ModelNames.suffixEffort(stateModel, providerId) ?: Effort.DEFAULT.value
    val effortValue = Effort.effectiveEffort(rawEffortValue, providerId, currentModelOption) ?: Effort.DEFAULT.value
    val effortLabel = Effort.label(effortValue)
    // What the turns actually run at (`effort_status`): a setting outside PPM, a cap or the model can
    // override the pick, and the chip shows what runs, as the web's does. Nothing known: the pick.
    val effortStatus = chatState?.effortStatus
    val shownEffort = shownEffort(effortValue, effortStatus)
    val effortNotice = effortNotice(shownEffort, effortStatus, modelLabel)
    val effortInEffect = if (effortStatus == null) effortLabel else shownEffort.level?.label.orEmpty()
    val thinkingEnabled = chatState?.thinking ?: true
    val permissionMode = chatTab?.permissionMode ?: PermissionMode.FALLBACK
    val permissionModeId = permissionMode.value

    // The account the chat runs on and its usage windows, as the footer's rings and ··· menu read them.
    // Antigravity's accounts are its own panel (`AntigravityUsagePanel`), not the Claude/Codex switcher.
    val isAntigravity = providerId == "antigravity"
    val hasAccounts = providerId == "claude" || providerId == "codex" || isAntigravity
    val switcher = rememberSwitchAccounts(model, providerId, enabled = (showAccountSheet || showUsageSheet) && !isAntigravity)
    val pickedAccountId = chatTab?.servingAccount?.id ?: chatTab?.claimedAccountId
    val pickedAccountLabel = chatTab?.servingAccount?.label ?: chatTab?.claimedAccountLabel
    val usageSummary = remember(providerId, usageInfo, pickedAccountId, pickedAccountLabel, switcher.accounts, stateModel) {
        resolveFooterUsage(providerId, usageInfo, pickedAccountId, pickedAccountLabel, if (isAntigravity) emptyList() else switcher.accounts, model = stateModel)
    }
    val accountName = usageSummary.accountLabel ?: "Default account"

    val isStreaming = chatState?.isRunning == true
    val startingConversation = chatTab?.firstSendPending == true
    val isNewChat = (chatTab == null || (chatTab.session == null && chatState?.items.isNullOrEmpty())) && chatTab?.firstSendPreview == null
    val currentSession = chatTab?.session?.let { s -> model.sessions.firstOrNull { it.id == s.id } ?: s }

    val unreadMap = model.events?.unread?.collectAsState()?.value.orEmpty()

    // The files this session changed (`SessionChangesChip`), not the project's git status.
    val sessionChanges = chatTab?.sessionChanges
    val changeFiles = sessionChanges?.files?.collectAsState()?.value.orEmpty()
    val changesLoaded = sessionChanges?.loaded?.collectAsState()?.value == true
    val changesUnloaded = sessionChanges?.unloadedCount?.collectAsState()?.value ?: 0
    val projectPath = model.projects.firstOrNull { it.name == chatTab?.project }?.path
    val changesChip = if (sessionChanges != null && model.info?.minimalMode != true) phoneChangesChip(changeFiles, changesLoaded, changesUnloaded) else null

    // Voice input, for the engine Settings → Voice picked; asked for the microphone the first time.
    val engine = model.voiceEngine
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (chatTab?.voiceMessage?.asking == true) chatTab.voiceMessage.permitted(granted) else model.voice.permitted(granted)
    }
    // With voice messages on, the same mic records one instead.
    val voiceMessages = chatTab?.voiceMessage?.takeIf { it.enabled }
    val toggleMic: (() -> Unit)? = when {
        voiceMessages != null -> ({ voiceMessages.toggle { askMic.launch(Manifest.permission.RECORD_AUDIO) } })
        chatTab != null && model.voice.supported(engine) -> ({ model.voice.toggle(chatTab, engine) { askMic.launch(Manifest.permission.RECORD_AUDIO) } })
        else -> null
    }
    val voiceRecorder = chatTab?.voiceMessage?.activeRecorder
    val listening = chatTab?.voiceListening == true
    var listeningSince by remember { mutableStateOf<Instant?>(null) }
    var voiceNow by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(listening) {
        listeningSince = if (listening) Instant.now() else null
        while (listening) {
            voiceNow = Instant.now()
            kotlinx.coroutines.delay(1_000)
        }
    }

    val attachPicked: (List<Uri>) -> Unit = { uris -> chatTab?.let { model.attach(context, it, uris) } }
    val pickers = rememberPhoneAttachPickers(attachPicked)

    // The connection chip (`useReconnectIndicator`): restarted on foreground resume, Retry reloads the chat.
    val reconnect = rememberReconnectIndicator(
        isReconnecting = chatState?.connection is ChatController.Connection.Reconnecting,
        windowVisible = model.windowVisible,
    )
    LaunchedEffect(model.resumes) {
        if (model.resumes > 0) reconnect.restart()
    }

    // The next-step box (ppm/155) and PPM's next-message suggestion, by the web's rules (`NextOffers`).
    val offersOffline = reconnect.stage != ReconnectStage.HIDDEN
    val shownNextStep = chatState?.let { st ->
        NextOffers.nextStepToShow(st.nextStep, idle = !st.isRunning, disabled = startingConversation || offersOffline)
    }
    val ppmSuggestion = if (chatTab != null && chatState != null) {
        NextOffers.suggestionToShow(
            chatState.suggestion, chatState.hiddenSuggestionId, idle = !chatState.isRunning,
            composerEmpty = chatTab.draft.text.isEmpty() && chatTab.agent == null,
            disabled = startingConversation || offersOffline, nextStepShown = shownNextStep != null,
        )
    } else {
        null
    }
    // Typing over PPM's suggestion turns it down; it comes back when the box is empty again.
    if (ppmSuggestion != null && chatTab != null && chatController != null) {
        LaunchedEffect(ppmSuggestion.id) {
            snapshotFlow { chatTab.draft.text.isNotEmpty() }.first { it }
            chatController.suggestionFeedback(ppmSuggestion.id, "dismissed")
        }
    }

    val replyEditBanner = chatTab?.let { t ->
        val reply = t.replyTo
        when {
            t.editFork != null -> PhoneReplyEditBanner(isEditing = true, snippet = "Your next send replaces it")
            reply != null -> PhoneReplyEditBanner(
                isEditing = false,
                title = if (reply.role == ReplyReference.Role.USER) "Replying to your message" else "Replying to AI",
                snippet = reply.quote.replace('\n', ' '),
            )
            else -> null
        }
    }
    val visitActive = { model.activeTabId?.let(visit) }
    // What the user types (`onContentChange`), as the tablet composer hears it: a recalled message
    // becomes a draft again, the draft is saved, and the `/` and `@` pickers open or close. A pick's
    // or a restore's own writes are not the user's, so only a changed text counts.
    val composerTransformation = remember(chatTab) {
        chatTab?.let { tab ->
            InputTransformation {
                // A pasted turn link becomes a chip and leaves the text.
                tab.turnLinks.takePastedLinks(this)
                if (!asCharSequence().contentEquals(originalText)) {
                    tab.historyIndex = -1
                    tab.updatePickers(asCharSequence(), selection.min)
                    tab.edited(asCharSequence())
                }
            }
        }
    }

    // The voice message's Whisper dialog and its auto-send, as the tablet's composer has them.
    if (chatTab != null) {
        VoiceMessageEffects(chatTab, mobile = true, blocked = startingConversation || ComposerTurnChips.blockedReason(turnChips) != null) { model.openSettings("voice") }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // The task(s) this chat works on sit above it, as at the top of the tablet's chat.
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
            dev.ohmyoops.ppm.app.ui.tasks.ChatTaskStrip(model, chatTab?.session?.id ?: chatState?.sessionId, chatTab?.project)
            PhoneChatScreen(
                composerState = composerState,
                onSendMessage = { text ->
                    if (chatTab != null && chatTab.pendingSend) {
                        // A send queued behind an upload or a transcript: pressing again cancels it.
                        chatTab.pendingSend = false
                    } else if (chatTab != null) {
                        // Sent while the AI works, it joins the server's queue (ChatTranscript.send).
                        if (chatTab.draft.text.toString() != text) {
                            chatTab.draft.setTextAndPlaceCursorAtEnd(text)
                        }
                        chatTab.submit()
                    } else {
                        model.newChat(pendingMessage = text)
                        visitActive()
                    }
                },
                onStopTurn = { chatController?.cancel() },
                queuedMessages = phoneQueuedMessages(chatState?.queue.orEmpty()),
                onSendQueuedNow = { chatController?.sendQueuedNow() },
                onEditQueued = { id ->
                    val controller = chatController
                    if (chatTab != null && controller != null) editQueuedMessage(model, chatTab, controller, id)
                },
                queuedEditLine = {
                    if (chatTab != null && chatState != null) QueuedEditLine(chatTab, chatController, chatState.queue)
                },
                activityChip = {
                    if (chatTab != null && chatState != null) {
                        PhoneActivityChip(model, chatTab, chatState) { visitActive() }
                        PhoneContextMeterChip(model, chatTab, chatController, chatState)
                    }
                },
                promptSuggestion = chatTab?.let { tab ->
                    ppmSuggestion?.text ?: offeredPromptSuggestion(
                        chatState?.promptSuggestion, tab.providerId, isStreaming, reconnect.stage != ReconnectStage.HIDDEN,
                        startingConversation, tab.draft.text, tab.agent != null,
                    )?.takeIf { shownNextStep == null }
                },
                onPromptSuggestionTaken = {
                    ppmSuggestion?.let { chatController?.suggestionFeedback(it.id, "used") }
                    chatTab?.edited()
                },
                onTurnOffSuggestion = ppmSuggestion?.let { offered ->
                    chatController?.let { chat -> { dev.ohmyoops.ppm.app.ui.turnOffSuggestions(model, chat, offered.id) } }
                },
                aboveComposerContent = {
                    if (chatTab != null) {
                        ChatSideQuestion(model, chatTab, chatTab.session?.id ?: chatState?.sessionId, Modifier.padding(horizontal = 12.dp))
                        dev.ohmyoops.ppm.app.ui.DeferredApprovalsBar(model, chatTab.session?.id ?: chatState?.sessionId)
                        dev.ohmyoops.ppm.app.ui.UsageLimitBannerHost(
                            model = model,
                            usageInfo = usageInfo,
                            providerId = providerId,
                            pickedAccountId = pickedAccountId,
                            onViewUsage = {
                                if (hasAccounts && !isAntigravity) {
                                    showUsageSheet = true
                                } else if (hasAccounts) {
                                    showAccountSheet = true
                                }
                            },
                            onSwitchAccount = if (usage != null && !chatTab.providerPending && !chatTab.firstSendPending) {
                                { id, label -> model.selectAccount(chatTab, id, label) { usage.reader.read(refresh = false) } }
                            } else {
                                null
                            },
                        )
                    }
                },
                schedulesChip = {
                    if (chatTab != null) dev.ohmyoops.ppm.app.ui.ChatWorktreeChip(model, chatTab, narrow = true)
                    if (chatTab != null && model.info?.minimalMode != true) {
                        dev.ohmyoops.ppm.app.ui.tasks.ManagerTasksChip(model, chatTab.session?.id ?: chatState?.sessionId, narrow = true)
                        ChatSessionSchedulesChip(model, chatTab.session?.id ?: chatState?.sessionId, narrow = true)
                    }
                },
                onRemoveQueued = { id -> chatController?.takeBackQueued(id, discard = true) },
                queuedImages = chatTab?.let { rememberChatImages(model, it.project) },
                // The transcript's own pill scrolls to the waiting card.
                onScrollToWaitingCard = null,
                modifier = Modifier.weight(1f).testTag("phone-chat-screen"),
                isNewChat = isNewChat,
                startingConversation = startingConversation,
                projectName = model.selectedProject ?: model.serverName,
                recentSessions = model.sessions,
                onOpenRecentSession = { session ->
                    // Picking a chat from a new chat's welcome shows it in this tab, as the web's does.
                    if (chatTab != null && chatTab.session == null) model.replaceTab(chatTab.tabId, session) else model.openTab(session)
                    visitActive()
                },
                onQuickOrientation = if (model.info?.minimalMode == true) null else ({ model.learnPpmMode = true }),
                pendingApproval = chatState?.pendingApproval,
                streaming = isStreaming,
                elapsedTurnLabel = rememberTurnElapsed(isStreaming, chatState?.liveStartedAt),
                providerId = providerId,
                modelLabel = modelLabel,
                effortLabel = effortInEffect,
                effortNotice = effortNotice,
                permissionModeId = permissionModeId,
                accountName = accountName,
                accountUsageText = phoneAccountUsageText(usageSummary),
                // ✦ Spec: a chat bound to a spec opens it, any other gets the workflow chooser (AppModelSpecs.kt).
                specModeEnabled = chatTab?.let { model.pendingSpecStart(it.tabId) != null } == true,
                onToggleSpecMode = chatTab?.let { tab -> { model.startSpec(tab.tabId) } },
                changes = changesChip,
                backgroundCommands = chatState?.backgroundShells.orEmpty().filter { !it.isStopped }
                    .map { PhoneBackgroundCommand(it.shellId, it.command, stopping = it.isStopping) },
                onViewBackgroundOutput = { id -> chatTab?.let { model.openBackgroundOutput(it.tabId, id) } },
                onStopBackgroundCommand = { id -> chatController?.killBackgroundShell(id) },
                replyEditBanner = replyEditBanner,
                onCancelReplyEdit = {
                    if (chatTab?.editFork != null) chatTab.cancelEdit() else chatTab?.selectReply(null)
                },
                attachments = phoneDraftAttachments(chatTab?.attachments.orEmpty()),
                onRemoveAttachment = { id -> chatTab?.let { model.removeAttachment(it, id) } },
                onOpenAttachment = { id -> chatTab?.let { openComposerPreview(imageViewer, it.attachments, id) } },
                onOpenAttachSheet = if (chatTab != null) ({ showAttachSheet = true }) else null,
                // The box pasted into keeps its focus, so the keyboard stays as it was.
                onPasteImages = chatTab?.let { tab -> { uris -> model.attach(context, tab, uris, raiseKeyboard = false) } },
                voiceRecording = listening || voiceRecorder != null,
                voiceElapsedLabel = listeningSince?.let { phoneElapsedLabel(it, voiceNow) } ?: "0:00",
                onToggleVoiceRecording = toggleMic,
                voiceRecordingBar = voiceRecorder?.let { recorder ->
                    { dev.ohmyoops.ppm.app.ui.VoiceRecordingBar(recorder, onCancel = { chatTab?.voiceMessage?.cancelRecording() }, onStop = null, mobile = true) }
                },
                voiceMessageContent = chatTab?.takeIf { it.voiceMessage.draft != null }?.let { tab ->
                    {
                        androidx.compose.foundation.layout.Column(verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
                            dev.ohmyoops.ppm.app.ui.ComposerVoiceChip(tab)
                            dev.ohmyoops.ppm.app.ui.ComposerVoiceTranscript(tab, enabled = !startingConversation)
                        }
                    }
                },
                voiceMicLabel = voiceMessages?.let { it.micBlockedReason ?: dev.ohmyoops.ppm.app.ChatVoiceMessage.RECORD_LABEL },
                onOpenModelEffortSheet = { showModelSheet = true },
                onOpenAccountSwitcher = if (chatTab != null && hasAccounts) ({ showAccountSheet = true }) else null,
                onOpenSessionChangesSheet = {
                    sessionChanges?.refresh()
                    showChangesSheet = true
                },
                onOpenSessionInfoSheet = { showSessionInfoSheet = true },
                sendEnabled = !startingConversation && ComposerTurnChips.blockedReason(turnChips) == null && chatTab?.voiceHolds != true,
                hasTurnChips = turnChips.isNotEmpty(),
                turnChips = if (chatTab != null && turnChips.isNotEmpty()) ({ ComposerTurnChipRow(chatTab) }) else null,
                composerInputTransformation = composerTransformation,
                // A photo or screenshot just taken, attached as the attach sheet's Photos attaches it.
                recentPhotoContent = { RecentPhotoChipHost(chatTab?.tabId, chatTab?.tabId, attachPicked) },
                pickerContent = {
                    if (chatTab != null) {
                        // The `/` and `@` pickers, as the tablet composer has them (`rememberComposerPickers`).
                        val pickers = rememberComposerPickers(model, chatTab)
                        if (pickers.isShowing) {
                            ComposerPickerList(model, chatTab, pickers, narrow = true, variant = PickerVariant.FLOATING)
                        }
                    }
                },
                connectionChip = {
                    if (chatController != null) {
                        ConnectionChip(
                            stage = reconnect.stage,
                            narrow = true,
                            onRetry = {
                                reconnect.restart()
                                chatController.reloadChat()
                            },
                        )
                    }
                },
                bannersContent = {
                    if (chatTab != null && chatController != null && chatState != null) {
                        PhoneChatBanners(
                            model, chatTab, chatController, chatState.turnStop.takeIf { !chatState.isRunning }, chatState.mcpNeedsAuth,
                            nextStep = shownNextStep,
                            runOutcome = chatState.runOutcome,
                            runOutcomeIdle = !chatState.isRunning,
                        )
                    }
                },
                transcriptContent = {
                    if (chatTab != null && chatController != null && chatState != null) {
                        PhoneTranscriptLocals(model, chatTab, chatController, chatState) {
                            val preview = chatTab.firstSendPreview
                            if (preview != null) {
                                FirstSendView(preview.content, preview.timestamp, Modifier.fillMaxSize())
                            } else {
                                // Fork and Edit are left out while a turn runs, and the switchers greyed out.
                                val running = chatState.isRunning
                                val editingId = chatTab.editFork?.messageId
                                val edits = remember(chatTab, running, editingId) {
                                    ChatEdits(
                                        onFork = if (running) null else { item, anchor -> model.edits.fork(chatTab, item, anchor) },
                                        onEdit = if (running) null else chatTab::armEdit,
                                        editingId = editingId,
                                        onSwitchVersion = { model.edits.switchVersion(chatTab, it) },
                                        versionsDisabled = running,
                                    )
                                }
                                Box(Modifier.fillMaxSize()) {
                                    ChatTranscriptView(
                                        state = chatState,
                                        onRespond = { req, ok, data -> chatController.respond(req, ok, data) },
                                        onLoadEarlier = chatController::loadEarlier,
                                        onReload = { chatController.reload() },
                                        modifier = Modifier.fillMaxSize(),
                                        jumps = remember(chatTab.tabId) { model.chatJumps.filter { it.first == chatTab.tabId }.map { it.second } },
                                        welcome = {
                                            chatTab.welcomeList?.let { list ->
                                                SessionListPanel(model, list, onOpen = { model.replaceTab(chatTab.tabId, it) }, Modifier.padding(horizontal = 16.dp))
                                            }
                                        },
                                        welcomeActions = if (model.info?.minimalMode == true) null else ({ OnboardingEntryRow(model, compact = true) }),
                                        onDismiss = chatController::dismissMessage,
                                        onClearErrors = chatController::clearErrors,
                                        jumpRequest = model.chatJump?.takeIf { it.sessionId == chatState.sessionId },
                                        onJumpTaken = model::chatJumpDone,
                                        turnTools = chatTab.turnLinks.tools,
                                        // Not while the draft, which may carry a reply of its own, is on its way, nor while an edit's version is made.
                                        onReply = if (chatTab.draftLoading || chatTab.editForking) null else chatTab::selectReply,
                                        edits = edits,
                                        bottomFade = true,
                                        // The phone's footer starts where the list ends (no `-12dp` pull as in `ChatPane`).
                                        overlappedByFooter = false,
                                    )
                                    ChatFindBar(model, chatTab, chatState, onLoadEarlier = chatController::loadEarlier)
                                }
                            }
                        }
                    }
                },
            )
        }

        if (chatTab?.editForking == true) PhoneEditForkingOverlay()

        if (showModelSheet) {
            val project = chatTab?.project ?: model.selectedProject.orEmpty()
            val providerInfos = model.newChats.preparationCache.peekProviders(project)
                ?: model.newChatCache.providers(project)
                ?: emptyList()
            val providers = remember(providerInfos, providerId) {
                (providerInfos.takeIf { list -> list.any { it.id == providerId } } ?: providerInfos + ProviderInfo(providerId, providerId.replaceFirstChar { it.uppercase() }))
                    .map { info ->
                        PhoneProviderOption(
                            id = info.id,
                            name = info.name,
                            subtitle = if (info.id == providerId) "Active provider" else "",
                            effortLevels = Effort.optionsFor(info.id).map { it.label },
                        )
                    }
            }
            val defaults = model.newChatCache.settings()?.defaults?.get(providerId)
            val defaultEffortLabel = Effort.label(defaults?.effort ?: Effort.DEFAULT.value)
            val availableModels = remember(catalogModels, providerId, defaults, shownEffort.level) {
                catalogModels.map { option ->
                    PhoneModelOption(
                        id = option.value,
                        name = ModelNames.shortLabel(option.label, providerId),
                        description = if (option.value == defaults?.model) "Default" else "",
                        defaultEffort = defaultEffortLabel,
                        effortLevels = Effort.optionsFor(
                            providerId,
                            option,
                            keepLevels = listOfNotNull(shownEffort.level?.value),
                        ).map { it.label },
                    )
                }
            }
            PhoneModelEffortSheet(
                providers = providers,
                selectedProviderId = providerId,
                models = availableModels,
                selectedModelId = effectiveModelId.orEmpty(),
                selectedEffort = effortLabel,
                thinkingEnabled = thinkingEnabled,
                providerLocked = chatTab?.session != null || chatTab == null,
                onSelectProvider = { id -> chatTab?.let { model.newChats.pickProvider(it, id) } },
                onSelectModel = { id ->
                    chatController?.setModel(id)
                    val target = catalogModels.firstOrNull { it.value == id }
                    if (Effort.shouldResetOnModelSwitch(rawEffortValue, providerId, target)) {
                        chatController?.setEffort(Effort.HIGH)
                    }
                },
                onSelectEffort = { label ->
                    Effort.entries.firstOrNull { it.label.equals(label, ignoreCase = true) }?.let { chatController?.setEffort(it) }
                },
                onToggleThinking = { enabled -> chatController?.setThinking(enabled) },
                inEffectEffort = if (effortStatus == null) null else shownEffort.level?.label ?: "None",
                effortNotice = effortNotice,
                onResetEffortToDefault = {
                    (Effort.of(defaults?.effort) ?: Effort.DEFAULT).let { chatController?.setEffort(it) }
                },
                onDismiss = { showModelSheet = false },
            )
        }

        if (showModesSheet) {
            PhoneModesSheet(
                selectedModeId = permissionModeId,
                onSelectMode = { modeId ->
                    val picked = PermissionMode.entries.firstOrNull { it.value == modeId }
                    if (picked != null) {
                        chatTab?.pickMode(picked)
                    }
                    showModesSheet = false
                },
                onDismiss = { showModesSheet = false },
            )
        }

        if (showChangesSheet && chatTab != null && sessionChanges != null) {
            PhoneSessionChangesSheet(
                files = phoneChangedFiles(changeFiles, projectPath),
                onToggleReviewed = { path ->
                    changeFiles.firstOrNull { it.path == path }?.let { file -> sessionChanges.setReviewed(listOf(file), !file.reviewed) }
                },
                onOpenFileDiff = { path ->
                    showChangesSheet = false
                    reviewing = openPhoneSessionReview(model, chatTab, chatState?.title ?: currentSession?.title, sessionChanges.paths, path)
                },
                onDismiss = { showChangesSheet = false },
            )
        }

        if (showSessionInfoSheet) {
            val session = currentSession
            val hasUnread = session != null && unreadMap.containsKey(session.id)
            PhoneSessionInfoSheet(
                info = PhoneSessionInfoData(
                    sessionId = session?.id ?: chatTab?.tabId ?: "new",
                    title = session?.title?.ifBlank { "Untitled session" }
                        ?: tabTitle?.ifBlank { "New Chat" }
                        ?: "New Chat",
                    modelLabel = modelLabel,
                    modeLabel = permissionMode.label,
                    accountLabel = accountName,
                    costLabel = phoneCostLabel(usageInfo?.totalCostUsd),
                    projectName = model.selectedProject ?: model.serverName,
                    createdByLabel = session?.parentTitle?.takeIf { session.spawnedBy != null && it.isNotBlank() },
                ),
                hasUnread = hasUnread,
                extras = moreExtras,
                onRename = session?.let { { renaming = true } },
                onOpenModelSheet = {
                    showSessionInfoSheet = false
                    showModelSheet = true
                },
                onOpenModeSheet = {
                    showSessionInfoSheet = false
                    showModesSheet = true
                },
                // Unread lives in the server's event stream; with none open there is nothing to mark.
                onMarkAsUnread = session?.takeIf { model.events != null }?.let { s -> { if (hasUnread) model.markRead(s.id) else model.markUnread(s) } },
                onShowLogs = session?.let { s ->
                    {
                        model.openLogs(chat = s.id)
                        visitActive()
                    }
                },
                onOpenSessionDebug = session?.let { { debugOpen = true } },
                onDismiss = { showSessionInfoSheet = false },
            )
        }

        if (renaming && currentSession != null) {
            PromptDialog(
                message = "Rename session",
                initial = currentSession.title,
                onConfirm = { title ->
                    renaming = false
                    scope.launch { model.rename(currentSession, title) }
                },
                onDismiss = { renaming = false },
            )
        }

        if (debugOpen && chatTab != null && currentSession != null) {
            val itemCount by rememberUpdatedState((chatState?.items?.size ?: 0) + if (chatState?.live != null) 1 else 0)
            SessionDebugDialog(
                model = model,
                project = chatTab.project,
                sessionId = currentSession.id,
                messageCount = { itemCount },
                onDismiss = { debugOpen = false },
            )
        }

        if (showAttachSheet) {
            PhoneAttachSheet(
                onPickPhotos = pickers.photos,
                onOpenCamera = pickers.camera,
                onPickFiles = pickers.files,
                onDismiss = { showAttachSheet = false },
                permissionModeLabel = permissionMode.shortLabel,
                permissionModeAlert = permissionModeId == "bypassPermissions",
                onOpenPermissionMode = { showModesSheet = true },
            )
        }

        if (showAccountSheet && chatTab != null && usage != null) {
            PhoneAccountSheet(
                model = model,
                tab = chatTab,
                usage = usage,
                summary = usageSummary,
                switcher = switcher,
                onDismiss = { showAccountSheet = false },
                onViewUsage = if (!isAntigravity) {
                    {
                        showAccountSheet = false
                        showUsageSheet = true
                    }
                } else {
                    null
                },
            )
        }

        if (showUsageSheet && chatTab != null && usage != null && !isAntigravity) {
            PhoneAccountUsageSheet(
                model = model,
                tab = chatTab,
                usage = usage,
                summary = usageSummary,
                switcher = switcher,
                onSwitchAccount = {
                    showUsageSheet = false
                    showAccountSheet = true
                },
                onDismiss = { showUsageSheet = false },
            )
        }

        if (showHistorySheet) {
            Sheet(
                title = "Chat History",
                onDismiss = { showHistorySheet = false },
                forceBottomSheet = true,
                modifier = Modifier.testTag("phone-chat-history-sheet"),
            ) {
                val list = model.sidebarList
                val search = model.sidebarSearch
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight()
                        .testTag("phone-chat-history-list"),
                ) {
                    if (list != null && search != null) {
                        // The sidebar's history: search, tags, pin, rename, mark unread, delete with its confirm, Load more.
                        SessionHistoryPanel(
                            model,
                            list,
                            search,
                            onNavigate = {
                                showHistorySheet = false
                                visitActive()
                            },
                            Modifier.fillMaxSize(),
                        )
                    } else {
                        val tokens = LocalPpmTokens.current
                        BasicText(
                            "Choose a project to see its chats.",
                            Modifier.padding(16.dp),
                            style = ppmText(13f, lineHeight = 18f).copy(color = tokens.text3.color),
                        )
                    }
                }
            }
        }

        reviewing?.let { opened ->
            PhoneSessionReviewOverlay(
                model = model,
                opened = opened,
                onClose = { reviewing = null },
            )
        }
    }
}

/**
 * Between the transcript and the composer, as ChatPane stacks them: the new chat's provider gate
 * (`new-chat-provider-gate.tsx`), the stopped turn's Continue, and the MCP sign-in bar.
 */
@Composable
private fun PhoneChatBanners(
    model: AppModel,
    tab: ChatTab,
    chat: ChatController,
    stop: dev.ohmyoops.ppm.protocol.TurnStop?,
    mcpNeedsAuth: List<String>,
    nextStep: dev.ohmyoops.ppm.protocol.NextStepBox? = null,
    runOutcome: dev.ohmyoops.ppm.protocol.RunOutcome? = null,
    runOutcomeIdle: Boolean = false,
) {
    if (tab.providerPending) {
        when (val gate = tab.gate) {
            is NewChatGate.Unavailable -> {
                val alternative = gate.alternatives.firstOrNull()
                PhoneProviderGateBar(
                    providerName = gate.provider,
                    message = "${gate.provider} is not available. Choose a provider for this chat.",
                    actionLabel = alternative?.let { "Use ${it.name}" } ?: "Check again",
                    onAction = {
                        if (alternative != null) model.newChats.select(tab, alternative.id, gate.settings) else model.newChats.retry(tab)
                    },
                )
            }
            is NewChatGate.Failed -> PhoneProviderGateBar(
                providerName = "Chat settings",
                message = "Could not load chat settings. ${gate.message}",
                actionLabel = "Retry",
                onAction = { model.newChats.retry(tab) },
            )
            null -> {
                val tokens = LocalPpmTokens.current
                BasicText(
                    "Preparing chat…",
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                    style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color),
                )
            }
        }
    }
    if (stop != null) {
        TurnStopBar(
                            stop,
                            onContinue = { chat.send(CONTINUE_AFTER_STOP, TurnOptions(permissionMode = tab.permissionMode?.value)) },
                            onNewChat = { model.newChat(providerId = tab.providerId) },
                            onOpenAccounts = { model.openSettings("accounts") },
                            onOpenRecoverySettings = { model.openSettings("ai") },
                        )
    }
    // How the last turn went, and what PPM suggested or learned from this chat (ppm/154).
    val learningLines = dev.ohmyoops.ppm.app.ui.learning.rememberChatLearning(
        model, tab.session?.id ?: chat.state.value.sessionId, tab.project, idle = runOutcomeIdle, outcome = runOutcome, stop = stop,
    )
    dev.ohmyoops.ppm.app.ui.learning.ChatLearningLines(model, learningLines, tab.project)
    // The next-step box under the last answer (ppm/155): a button sends its label, as Continue does.
    nextStep?.let { box ->
        dev.ohmyoops.ppm.chat.NextStepBoxView(box, onReply = { label -> chat.send(label, TurnOptions(permissionMode = tab.permissionMode?.value)) })
    }
    if (mcpNeedsAuth.any { it !in model.mcpSignInDismissed }) {
        McpSignInBar(
            mcpNeedsAuth,
            model.mcpSignInDismissed,
            onSignIn = { model.openMcpSignIn(tab.project.ifEmpty { null }, it) },
            onHide = model::dismissMcpSignIn,
        )
    }
}

/** Over the chat while an edit's version is made (`editForking`): every touch stopped there. */
@Composable
private fun PhoneEditForkingOverlay() {
    val tokens = LocalPpmTokens.current
    Row(
        Modifier
            .fillMaxSize()
            .background(tokens.bgSolid.opacity(0.7).color)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PpmIcon(ProductIcon.Loader2, 16.dp, tokens.text2.color, spinning = true)
        BasicText("Creating edited version…", style = ppmText(14f, lineHeight = 20f).copy(color = tokens.text2.color))
    }
}
