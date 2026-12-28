package dev.ohmyoops.ppm.app.ui.phone.settings

import dev.ohmyoops.ppm.app.ui.AccountFocus
import dev.ohmyoops.ppm.app.ui.AccountFocusRequest
import dev.ohmyoops.ppm.app.ui.AccountHoldLine
import dev.ohmyoops.ppm.app.ui.AccountPriorityRow
import dev.ohmyoops.ppm.app.ui.AccountPrioritySheet
import dev.ohmyoops.ppm.app.ui.AccountReveal
import dev.ohmyoops.ppm.app.ui.ClaudeLimitResetsButton
import dev.ohmyoops.ppm.app.ui.AccountCapsEditor
import dev.ohmyoops.ppm.app.ui.CapsBlock
import dev.ohmyoops.ppm.app.ui.CodexResetCreditButton
import dev.ohmyoops.ppm.app.ui.DailyGuardBox
import dev.ohmyoops.ppm.app.ui.RunningChatsChip
import dev.ohmyoops.ppm.app.ui.RunningChatsSheet
import dev.ohmyoops.ppm.app.ui.rememberAccountReveal
import dev.ohmyoops.ppm.app.ui.rememberRunningChats
import dev.ohmyoops.ppm.app.ui.runningChatsKey
import dev.ohmyoops.ppm.client.setAccountPriority
import dev.ohmyoops.ppm.client.spendClaudeLimitReset
import dev.ohmyoops.ppm.client.spendCodexResetCredit
import dev.ohmyoops.ppm.protocol.ClaudeLimitResetGrant
import dev.ohmyoops.ppm.protocol.ClaudeLimitResets
import dev.ohmyoops.ppm.protocol.RunningChat
import dev.ohmyoops.ppm.state.AccountHold
import dev.ohmyoops.ppm.state.CodexCredit
import dev.ohmyoops.ppm.state.antigravityAccountHold
import dev.ohmyoops.ppm.state.claudeAccountHold
import dev.ohmyoops.ppm.state.claudeResetResultMessage
import dev.ohmyoops.ppm.app.ui.CodexCreditBlock
import dev.ohmyoops.ppm.state.codexAccountHold
import dev.ohmyoops.ppm.state.codexCreditHoldLine
import dev.ohmyoops.ppm.state.codexCreditLines
import dev.ohmyoops.ppm.state.resetCreditOutcome
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import kotlinx.coroutines.delay
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.PpmSwitch
import dev.ohmyoops.ppm.app.ui.SettingsPasswordInput
import dev.ohmyoops.ppm.app.ui.SettingsTextInput
import dev.ohmyoops.ppm.client.accountUsages
import dev.ohmyoops.ppm.client.accounts
import dev.ohmyoops.ppm.client.accountsAddManual
import dev.ohmyoops.ppm.client.accountsDelete
import dev.ohmyoops.ppm.client.accountsOAuthExchange
import dev.ohmyoops.ppm.client.accountsOAuthUrl
import dev.ohmyoops.ppm.client.activeAccount
import dev.ohmyoops.ppm.client.antigravityAccountsOverview
import dev.ohmyoops.ppm.client.antigravityDeleteAccount
import dev.ohmyoops.ppm.client.antigravityStartLogin
import dev.ohmyoops.ppm.client.antigravitySubmitLoginCode
import dev.ohmyoops.ppm.client.antigravityUsages
import dev.ohmyoops.ppm.client.codexAccounts
import dev.ohmyoops.ppm.client.codexAddApiKey
import dev.ohmyoops.ppm.client.codexDeleteAccount
import dev.ohmyoops.ppm.client.codexStartBrowserLogin
import dev.ohmyoops.ppm.client.codexStartDeviceLogin
import dev.ohmyoops.ppm.client.codexSubmitBrowserCallback
import dev.ohmyoops.ppm.client.codexUsages
import dev.ohmyoops.ppm.client.renameAccount
import dev.ohmyoops.ppm.client.setAccountDailyGuard
import dev.ohmyoops.ppm.client.setAccountStatus
import dev.ohmyoops.ppm.client.setAntigravityAccountStatus
import dev.ohmyoops.ppm.client.setAccountUsageCaps
import dev.ohmyoops.ppm.client.setAntigravityDailyGuard
import dev.ohmyoops.ppm.client.setAntigravityUsageCaps
import dev.ohmyoops.ppm.client.setCodexUsageCaps
import dev.ohmyoops.ppm.client.setCodexAccountStatus
import dev.ohmyoops.ppm.client.setCodexDailyGuard
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.kit.BottomActionCard
import dev.ohmyoops.ppm.design.kit.ListRow
import dev.ohmyoops.ppm.design.kit.Sheet
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.AntigravityAccount
import dev.ohmyoops.ppm.protocol.DailyGuard
import dev.ohmyoops.ppm.protocol.UsageInfo
import dev.ohmyoops.ppm.protocol.array
import dev.ohmyoops.ppm.protocol.get
import dev.ohmyoops.ppm.state.AGY_CAP_WINDOWS
import dev.ohmyoops.ppm.protocol.CapWindow
import dev.ohmyoops.ppm.state.CapsView
import dev.ohmyoops.ppm.state.ClaudeCardView
import dev.ohmyoops.ppm.state.capsView
import dev.ohmyoops.ppm.state.claudeCapWindows
import dev.ohmyoops.ppm.state.codexCapWindows
import dev.ohmyoops.ppm.state.claudeCardView
import dev.ohmyoops.ppm.state.codexPlanLabel
import dev.ohmyoops.ppm.state.antigravityBucketRows
import dev.ohmyoops.ppm.state.currentAntigravityUsage
import dev.ohmyoops.ppm.state.formatResetTime
import dev.ohmyoops.ppm.state.settings.AntigravityLoginFlow
import dev.ohmyoops.ppm.state.settings.CodexBrowserLoginFlow
import dev.ohmyoops.ppm.state.settings.CodexDeviceLoginFlow
import dev.ohmyoops.ppm.state.settings.OAuthCodeFlowStart
import dev.ohmyoops.ppm.state.settings.parseAntigravityLoginStart
import dev.ohmyoops.ppm.state.settings.parseCodexBrowserLogin
import dev.ohmyoops.ppm.state.settings.parseCodexDeviceLogin
import dev.ohmyoops.ppm.state.settings.parseOAuthCodeFlowStart
import dev.ohmyoops.ppm.state.usagePercent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** A click spins the icon at least this long, as the web's `MIN_REFRESH_SPIN_MS` does. */
internal const val MIN_REFRESH_SPIN_MS = 400L

/** The refresh icon while it waits for Anthropic's numbers; the tag is what tests (and TalkBack's tree) find it by. */
@Composable
private fun SpinningRefreshIcon() {
    val spin = rememberInfiniteTransition(label = "accountsRefreshSpin")
    val angle by spin.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing)),
        label = "accountsRefreshSpinAngle",
    )
    PpmIcon(
        ProductIcon.RefreshCw, 18.dp, LocalPpmTokens.current.text2.color,
        Modifier.rotate(angle).testTag("phone-accounts-refresh-spinning"),
    )
}

data class PhoneUsageMeterItem(
    val label: String,
    /** Null is drawn "—": a window that is over, in a reading nothing has renewed (ppm/125). */
    val percent: Int?,
    val resetHint: String? = null,
)

/**
 * Builds the phone Claude account card's meters: 5-hour session, 7-day weekly, then any per-model limits.
 * A window the account does not report has no meter ([hasSession], [hasWeekly]), as on the other providers' cards.
 */
internal fun claudePhoneMeters(view: ClaudeCardView, hasSession: Boolean = true, hasWeekly: Boolean = true): List<PhoneUsageMeterItem> = buildList {
    if (hasSession) add(PhoneUsageMeterItem("5-hour session", view.sessionPercent, view.sessionReset))
    if (hasWeekly) add(PhoneUsageMeterItem("7-day weekly", view.weeklyPercent, view.weeklyReset))
    for (scoped in view.scopedBuckets) {
        add(PhoneUsageMeterItem(scoped.label, scoped.percent, scoped.reset))
    }
}

/**
 * A Codex account's meters in the phone's words: the windows the plan reports, a window at 0 % included. A read that
 * returned nothing at all keeps both, with dashes, so the card does not lose its height (`codex-usage-rows.tsx`).
 */
internal fun codexPhoneMeters(usage: UsageInfo?, now: Long): List<PhoneUsageMeterItem> {
    val session = usage?.session
    val weekly = usage?.weekly
    if (session == null && weekly == null) {
        return listOf(PhoneUsageMeterItem("5-hour session", null), PhoneUsageMeterItem("7-day weekly", null))
    }
    return buildList {
        session?.let { add(PhoneUsageMeterItem("5-hour session", usagePercent(it.utilization), formatResetTime(it, now))) }
        weekly?.let { add(PhoneUsageMeterItem("7-day weekly", usagePercent(it.utilization), formatResetTime(it, now))) }
    }
}

data class PhoneAccountCardData(
    val id: String,
    val provider: String,
    val label: String,
    val subtitle: String,
    val planLabel: String? = null,
    val status: String,
    val isActive: Boolean = false,
    val needsSignIn: Boolean = false,
    val meters: List<PhoneUsageMeterItem> = emptyList(),
    /** The name the account was given (`accountLabel`, empty for none); null where it cannot be renamed. */
    val renameCurrent: String? = null,
    /** A Claude account's free limit resets. */
    val limitResets: ClaudeLimitResets? = null,
    /** A Codex account's quota, which says what free resets it holds and whether a limit is reached. */
    val codexUsage: UsageInfo? = null,
    /** What is wrong with the account's login, when something is (a rejected or unrenewable token). */
    val tokenNote: String? = null,
    /** The meters' numbers were read long ago and are drawn dimmed; [usageUpdated] says how long ago ("18h 29m ago"). */
    val usageStale: Boolean = false,
    val usageUpdated: String? = null,
    /** The server's Daily guard reading; null for an account with no weekly window, which shows no block and no switch. */
    val dailyGuard: DailyGuard? = null,
    /** What the card says about the account's usage caps, read only; an Antigravity account has one per model group. */
    val capsViews: List<CapsView> = emptyList(),
    /** A Claude account's place in the order chats take accounts; null where there is none to set. */
    val priority: Int? = null,
    /** Why chats skip the account for now, and until when. */
    val hold: AccountHold? = null,
    /** A Codex account's credit hold and its credit and spend lines. */
    val creditHold: String? = null,
    val creditLines: List<String> = emptyList(),
) {
    val isEnabled: Boolean
        get() = status != "disabled"
}

@Composable
fun PhoneAccountsPage(
    model: AppModel,
    onBack: () -> Unit,
    /** Opens the tablet's whole Accounts pane: rotation, encrypted backup and restore, token tests. */
    onOpenAllSettings: (() -> Unit)? = null,
) {
    val api = model.api
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    // An account the chat asked to be shown (`account-focus.ts`): its provider's tab opens on it.
    var focus by remember { mutableStateOf(AccountFocus.take()) }
    var activeProvider by remember { mutableStateOf(focus?.provider ?: "claude") }
    val pendingFocus = AccountFocus.pending
    LaunchedEffect(pendingFocus) {
        AccountFocus.take()?.let {
            activeProvider = it.provider
            focus = it
        }
    }
    var claudeCards by remember { mutableStateOf<List<PhoneAccountCardData>>(emptyList()) }
    var codexCards by remember { mutableStateOf<List<PhoneAccountCardData>>(emptyList()) }
    var antigravityCards by remember { mutableStateOf<List<PhoneAccountCardData>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    // The refresh button asked Anthropic and the numbers have not landed (or not been on screen for MIN_REFRESH_SPIN_MS).
    var refreshing by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    var guardTogglingId by remember { mutableStateOf<String?>(null) }

    // Sign-in flow states
    var oauthFlow by remember { mutableStateOf<OAuthCodeFlowStart?>(null) }
    var codexDeviceFlow by remember { mutableStateOf<CodexDeviceLoginFlow?>(null) }
    var codexBrowserFlow by remember { mutableStateOf<CodexBrowserLoginFlow?>(null) }
    var antigravityFlow by remember { mutableStateOf<AntigravityLoginFlow?>(null) }

    val runningChats = rememberRunningChats(api)

    suspend fun reloadAll(refresh: Boolean = false) {
        val client = api ?: return
        loading = true
        try {
            val now = System.currentTimeMillis()
            val accs = runCatching { client.accounts() }.getOrDefault(emptyList())
            val usages = runCatching { client.accountUsages(refresh = refresh) }.getOrDefault(emptyList())
            val activeId = runCatching { client.activeAccount()?.id }.getOrNull()
            val infoById = accs.associateBy { it.id }
            claudeCards = usages.map { entry ->
                val info = infoById[entry.accountId]
                val view = claudeCardView(info, entry.usage, now)
                PhoneAccountCardData(
                    id = entry.accountId,
                    provider = "claude",
                    label = entry.accountLabel?.takeIf { it.isNotBlank() } ?: info?.label ?: entry.accountId.take(8),
                    subtitle = info?.email ?: if (entry.isOAuth) "OAuth Account" else "API Key",
                    planLabel = if (entry.isOAuth) "Claude Max / Pro" else "API Key",
                    status = entry.accountStatus,
                    isActive = entry.accountId == activeId,
                    needsSignIn = entry.accountStatus == "expired" || entry.accountStatus == "error" ||
                        view.tokenNote?.needsSignIn == true,
                    renameCurrent = entry.accountLabel.orEmpty(),
                    limitResets = entry.usage.limitResets,
                    meters = claudePhoneMeters(view, hasSession = entry.usage.session != null, hasWeekly = entry.usage.weekly != null),
                    dailyGuard = entry.usage.dailyGuard,
                    capsViews = listOf(capsView(null, info?.caps?.caps, info?.caps?.state, claudeCapWindows(entry.usage, info?.caps?.caps), now)),
                    tokenNote = view.tokenNote?.text,
                    usageStale = view.stale,
                    usageUpdated = view.updatedAgo,
                    priority = info?.priority,
                    hold = claudeAccountHold(info, entry.usage, now),
                )
            }

            val codexAccs = runCatching { client.codexAccounts() }.getOrDefault(emptyList())
            val codexUsageMap = runCatching { client.codexUsages() }.getOrDefault(emptyMap())
            codexCards = codexAccs.mapIndexed { idx, acc ->
                val u = codexUsageMap[acc.id]
                PhoneAccountCardData(
                    id = acc.id,
                    provider = "codex",
                    label = acc.label.ifBlank { acc.id.take(8) },
                    subtitle = listOfNotNull(acc.type.ifBlank { null }, codexPlanLabel(acc.planType)).joinToString(" · ").ifBlank { "OpenAI Codex" },
                    planLabel = codexPlanLabel(acc.planType),
                    status = acc.status,
                    isActive = idx == 0 && acc.status == "active",
                    needsSignIn = acc.status == "expired" || acc.status == "error" || acc.signedOut,
                    codexUsage = u ?: UsageInfo(),
                    meters = codexPhoneMeters(u, now),
                    dailyGuard = u?.dailyGuard,
                    capsViews = listOf(capsView(null, acc.caps.caps, acc.caps.state, codexCapWindows(u ?: UsageInfo()), now)),
                    hold = codexAccountHold(acc, u ?: UsageInfo(), now),
                    creditHold = codexCreditHoldLine(acc.creditHold, now),
                    creditLines = codexCreditLines(u?.codexRateLimits),
                )
            }

            val agOverview = runCatching { client.antigravityAccountsOverview() }.getOrNull()
            val agAccs = agOverview?.get("accounts")?.array.orEmpty().mapNotNull(AntigravityAccount::from)
            val agUsageMap = runCatching { client.antigravityUsages() }.getOrDefault(emptyMap())
            antigravityCards = agAccs.mapIndexed { idx, acc ->
                val u = currentAntigravityUsage(agUsageMap[acc.id] ?: UsageInfo(), now)
                val emailStr = acc.email.orEmpty()
                PhoneAccountCardData(
                    id = acc.id,
                    provider = "antigravity",
                    label = acc.label.ifBlank { emailStr.ifBlank { acc.id.take(8) } },
                    subtitle = emailStr.ifBlank { "Google Account" },
                    planLabel = acc.planType,
                    status = acc.status,
                    isActive = idx == 0 && acc.status == "active",
                    needsSignIn = acc.status == "expired" || acc.status == "error",
                    // Each quota group's week, then its five hours, as the Antigravity app lays them out.
                    meters = antigravityBucketRows(u, showUnread = true).map { (label, b) ->
                        PhoneUsageMeterItem(label, b?.let { usagePercent(it.utilization) }, b?.let { formatResetTime(it, now) })
                    },
                    dailyGuard = u.dailyGuard,
                    capsViews = listOf("gemini" to "Gemini", "claudeGpt" to "Claude & GPT").map { (key, name) ->
                        val group = acc.groupCaps[key]
                        capsView(name, group?.caps, group?.state, AGY_CAP_WINDOWS, now, group = key)
                    },
                    hold = antigravityAccountHold(acc, u, now),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            isError = true
            statusMsg = t.message ?: "Failed to load accounts"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(api) {
        if (api != null) reloadAll()
    }

    val currentCards = when (activeProvider) {
        "codex" -> codexCards
        "antigravity" -> antigravityCards
        else -> claudeCards
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(LocalPpmTokens.current.bgSolid.color),
    ) {
        PhoneSettingsSubPageHeader(
            title = "Accounts",
            onBack = onBack,
            trailingAction = {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .ppmClickable(
                            enabled = !refreshing,
                            onClickLabel = "Refresh accounts",
                            onClick = {
                                refreshing = true
                                scope.launch {
                                    val clicked = System.currentTimeMillis()
                                    try {
                                        reloadAll(refresh = true)
                                        // An answer that comes at once (a refresh inside 30 s of the last) still shows it happened.
                                        delay((clicked + MIN_REFRESH_SPIN_MS - System.currentTimeMillis()).coerceAtLeast(0))
                                    } finally {
                                        refreshing = false
                                    }
                                }
                            },
                        )
                        .testTag("phone-accounts-refresh"),
                    contentAlignment = Alignment.Center,
                ) {
                    if (refreshing) SpinningRefreshIcon() else PpmIcon(ProductIcon.RefreshCw, 18.dp, LocalPpmTokens.current.text2.color)
                }
            },
        )

        PhoneAccountsContent(
            onOpenAllSettings = onOpenAllSettings,
            activeProvider = activeProvider,
            onSelectProvider = { activeProvider = it },
            cards = currentCards,
            claudeCount = claudeCards.size,
            codexCount = codexCards.size,
            antigravityCount = antigravityCards.size,
            loading = loading,
            statusMsg = statusMsg,
            isError = isError,
            onToggleAccount = { card, enabled ->
                val nextStatus = if (enabled) "active" else "disabled"
                when (card.provider) {
                    "claude" -> claudeCards = claudeCards.map { if (it.id == card.id) it.copy(status = nextStatus) else it }
                    "codex" -> codexCards = codexCards.map { if (it.id == card.id) it.copy(status = nextStatus) else it }
                    "antigravity" -> antigravityCards = antigravityCards.map { if (it.id == card.id) it.copy(status = nextStatus) else it }
                }
                val client = api ?: return@PhoneAccountsContent
                scope.launch {
                    try {
                        when (card.provider) {
                            "claude" -> client.setAccountStatus(card.id, nextStatus)
                            "codex" -> client.setCodexAccountStatus(card.id, nextStatus)
                            "antigravity" -> client.setAntigravityAccountStatus(card.id, nextStatus)
                        }
                        reloadAll()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        isError = true
                        statusMsg = t.message ?: "Failed to update account"
                        reloadAll()
                    }
                }
            },
            guardTogglingId = guardTogglingId,
            onToggleDailyGuard = { card, enabled ->
                val client = api ?: return@PhoneAccountsContent
                guardTogglingId = card.id
                scope.launch {
                    try {
                        // The switch writes the account's flag; the server then answers the guard it works out at the read.
                        when (card.provider) {
                            "claude" -> client.setAccountDailyGuard(card.id, !enabled)
                            "codex" -> client.setCodexDailyGuard(card.id, !enabled)
                            "antigravity" -> client.setAntigravityDailyGuard(card.id, !enabled)
                        }
                        reloadAll()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        isError = true
                        statusMsg = t.message ?: "Could not change Daily guard"
                    } finally {
                        guardTogglingId = null
                    }
                }
            },
            onSaveCaps = api?.let { client ->
                { card, view, patch ->
                    // Throws the server's reason, which the form shows while staying open.
                    when (card.provider) {
                        "claude" -> client.setAccountUsageCaps(card.id, patch)
                        "codex" -> client.setCodexUsageCaps(card.id, patch)
                        "antigravity" -> client.setAntigravityUsageCaps(card.id, view.group ?: error("No model group"), patch)
                    }
                    isError = false
                    statusMsg = "Usage caps saved for ${card.label}."
                    scope.launch { reloadAll() }
                }
            },
            onRenameAccount = api?.let { client ->
                { card, label ->
                    // Throws the server's reason, which the sheet shows while staying open.
                    client.renameAccount(card.id, label)
                    isError = false
                    statusMsg = "Account renamed to \"$label\"."
                    scope.launch { reloadAll() }
                }
            },
            runningChats = runningChats,
            onOpenRunningChat = { chat ->
                model.openLinkedSession(chat.project, chat.sessionId, chat.provider, chat.title ?: "Chat")
            },
            onSavePriority = api?.let { client ->
                { card, priority ->
                    // Throws the server's reason, which the sheet shows while staying open.
                    client.setAccountPriority(card.id, priority)
                    claudeCards = claudeCards.map { if (it.id == card.id) it.copy(priority = priority) else it }
                    scope.launch { reloadAll() }
                }
            },
            onDeleteAccount = { card ->
                val client = api ?: return@PhoneAccountsContent
                scope.launch {
                    try {
                        when (card.provider) {
                            "claude" -> client.accountsDelete(card.id)
                            "codex" -> client.codexDeleteAccount(card.id)
                            "antigravity" -> client.antigravityDeleteAccount(card.id)
                        }
                        reloadAll()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        isError = true
                        statusMsg = t.message ?: "Failed to remove account"
                    }
                }
            },
            onStartSignIn = { provider, method ->
                val client = api ?: return@PhoneAccountsContent
                scope.launch {
                    try {
                        when (provider) {
                            "claude" -> {
                                val started = parseOAuthCodeFlowStart(client.accountsOAuthUrl())
                                if (started != null) {
                                    oauthFlow = started
                                    runCatching { uriHandler.openUri(started.url) }
                                }
                            }
                            "codex" -> {
                                if (method == "browser") {
                                    val started = parseCodexBrowserLogin(client.codexStartBrowserLogin())
                                    if (started != null) {
                                        codexBrowserFlow = started
                                        runCatching { uriHandler.openUri(started.authUrl) }
                                    }
                                } else {
                                    val started = parseCodexDeviceLogin(client.codexStartDeviceLogin())
                                    if (started != null) {
                                        codexDeviceFlow = started
                                        runCatching { uriHandler.openUri(started.verificationUrl) }
                                    }
                                }
                            }
                            "antigravity" -> {
                                val started = parseAntigravityLoginStart(client.antigravityStartLogin())
                                if (started != null) {
                                    antigravityFlow = started
                                    runCatching { uriHandler.openUri(started.authUrl) }
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        isError = true
                        statusMsg = t.message ?: "Failed to start sign-in"
                    }
                }
            },
            onSubmitCodeOrKey = { provider, mode, value, label ->
                val client = api ?: return@PhoneAccountsContent
                scope.launch {
                    try {
                        when (provider) {
                            "claude" -> {
                                if (mode == "oauth") {
                                    val state = oauthFlow?.state ?: ""
                                    client.accountsOAuthExchange(value.trim(), state)
                                    oauthFlow = null
                                } else {
                                    client.accountsAddManual(value.trim(), label?.trim()?.ifEmpty { null })
                                }
                            }
                            "codex" -> {
                                if (mode == "callback") {
                                    val flowId = codexBrowserFlow?.id ?: return@launch
                                    client.codexSubmitBrowserCallback(flowId, value.trim())
                                    codexBrowserFlow = null
                                } else {
                                    client.codexAddApiKey(value.trim(), label?.trim()?.ifEmpty { null })
                                }
                            }
                            "antigravity" -> {
                                val flowId = antigravityFlow?.id ?: return@launch
                                client.antigravitySubmitLoginCode(flowId, value.trim())
                                antigravityFlow = null
                            }
                        }
                        isError = false
                        statusMsg = "Account connected"
                        reloadAll()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        isError = true
                        statusMsg = t.message ?: "Failed to connect account"
                    }
                }
            },
            codexDeviceCode = codexDeviceFlow?.userCode,
            codexVerificationUrl = codexDeviceFlow?.verificationUrl,
            modifier = Modifier.weight(1f),
            focus = focus,
            spendClaudeReset = api?.let { client ->
                { card, grant -> claudeResetResultMessage(card.label, client.spendClaudeLimitReset(card.id, grant.id)) }
            },
            spendCodexReset = api?.let { client ->
                { card, credit -> resetCreditOutcome(client.spendCodexResetCredit(card.id, credit.id), card.label) }
            },
            onResetDone = { message, failed ->
                statusMsg = message
                isError = failed
                scope.launch { reloadAll() }
            },
        )
    }
}

@Composable
fun PhoneAccountsContent(
    activeProvider: String,
    onSelectProvider: (String) -> Unit,
    cards: List<PhoneAccountCardData>,
    claudeCount: Int = cards.count { it.provider == "claude" },
    codexCount: Int = cards.count { it.provider == "codex" },
    antigravityCount: Int = cards.count { it.provider == "antigravity" },
    loading: Boolean = false,
    statusMsg: String? = null,
    isError: Boolean = false,
    codexDeviceCode: String? = null,
    codexVerificationUrl: String? = null,
    onToggleAccount: (PhoneAccountCardData, Boolean) -> Unit,
    /** A card's Daily guard switch, with the state it is in now; [guardTogglingId] is the account whose write is out. */
    onToggleDailyGuard: (PhoneAccountCardData, enabled: Boolean) -> Unit = { _, _ -> },
    guardTogglingId: String? = null,
    onDeleteAccount: (PhoneAccountCardData) -> Unit,
    onStartSignIn: (provider: String, method: String) -> Unit = { _, _ -> },
    onSubmitCodeOrKey: (provider: String, mode: String, value: String, label: String?) -> Unit = { _, _, _, _ -> },
    modifier: Modifier = Modifier,
    onRenameAccount: (suspend (PhoneAccountCardData, String) -> Unit)? = null,
    /** Saves the changed caps of one group of a card's [PhoneAccountCardData.capsViews] (ppm/236); null leaves the caps read only. */
    onSaveCaps: (suspend (PhoneAccountCardData, CapsView, Map<CapWindow, Int?>) -> Unit)? = null,
    focus: AccountFocusRequest? = null,
    spendClaudeReset: (suspend (PhoneAccountCardData, ClaudeLimitResetGrant) -> String)? = null,
    spendCodexReset: (suspend (PhoneAccountCardData, CodexCredit) -> String)? = null,
    onResetDone: (message: String, failed: Boolean) -> Unit = { _, _ -> },
    /** Opens every account setting the tablet shows; null leaves the row out. */
    onOpenAllSettings: (() -> Unit)? = null,
    /** The chats running on each account, by [runningChatsKey]. */
    runningChats: Map<String, List<RunningChat>> = emptyMap(),
    onOpenRunningChat: (RunningChat) -> Unit = {},
    /** Saves a Claude account's priority; null leaves the card without the row. */
    onSavePriority: (suspend (PhoneAccountCardData, Int) -> Unit)? = null,
) {
    val tokens = LocalPpmTokens.current
    var priorityCard by remember { mutableStateOf<PhoneAccountCardData?>(null) }
    var chatsCard by remember { mutableStateOf<PhoneAccountCardData?>(null) }
    var menuCard by remember { mutableStateOf<PhoneAccountCardData?>(null) }
    var renameCard by remember { mutableStateOf<PhoneAccountCardData?>(null) }
    var capsEdit by remember { mutableStateOf<Pair<PhoneAccountCardData, CapsView>?>(null) }
    var profileCard by remember { mutableStateOf<PhoneAccountCardData?>(null) }
    var confirmDeleteCard by remember { mutableStateOf<PhoneAccountCardData?>(null) }
    var signInSheetOpen by remember { mutableStateOf(false) }

    // If profile sub-view is open, display it
    val viewingProfile = profileCard
    if (viewingProfile != null) {
        PhoneAccountProfileView(
            card = viewingProfile,
            onBack = { profileCard = null },
            modifier = modifier,
        )
        return
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PhoneSegmentedControl(
                items = listOf(
                    "claude" to "Claude ($claudeCount)",
                    "codex" to "Codex ($codexCount)",
                    "antigravity" to "Antigravity ($antigravityCount)",
                ),
                selectedId = activeProvider,
                onSelect = onSelectProvider,
                tagPrefix = "phone-accounts-provider",
            )

            if (!statusMsg.isNullOrBlank()) {
                BasicText(
                    text = statusMsg,
                    style = ppmText(12f).copy(
                        color = if (isError) tokens.error.color else tokens.success.color,
                    ),
                    modifier = Modifier.testTag("phone-accounts-status"),
                )
            }

            if (cards.isEmpty() && !loading) {
                PhoneSectionCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BasicText(
                            text = "No ${phoneProviderDisplayName(activeProvider)} accounts connected.",
                            style = ppmText(13f, FontWeight.Medium).copy(color = tokens.text.color),
                        )
                        BasicText(
                            text = "Tap + Add account below to sign in or add an API key.",
                            style = ppmText(12f, lineHeight = 17f).copy(color = tokens.text2.color),
                        )
                    }
                }
            }

            for (card in cards) {
                val claudeSpend = spendClaudeReset.takeIf { card.provider == "claude" }
                val codexSpend = spendCodexReset.takeIf { card.provider == "codex" }
                val codexUsage = card.codexUsage
                PhoneAccountCard(
                    card = card,
                    onToggle = { enabled -> onToggleAccount(card, enabled) },
                    onToggleDailyGuard = card.dailyGuard?.let { guard -> { onToggleDailyGuard(card, guard.enabled) } },
                    guardToggling = guardTogglingId == card.id,
                    onEditCaps = onSaveCaps?.let { { view -> capsEdit = card to view } },
                    onOpenSignIn = { signInSheetOpen = true },
                    onOpenMenu = { menuCard = card },
                    chats = runningChats[runningChatsKey(card.provider, card.id)].orEmpty(),
                    onOpenChats = { chatsCard = card },
                    onEditPriority = onSavePriority?.let { { priorityCard = card } },
                    reveal = rememberAccountReveal(focus, card.id),
                    resets = when {
                        claudeSpend != null -> {
                            { ClaudeLimitResetsButton(card.label, card.limitResets, { grant -> claudeSpend(card, grant) }, onResetDone) }
                        }
                        codexSpend != null && codexUsage != null -> {
                            { CodexResetCreditButton(card.label, codexUsage, { credit -> codexSpend(card, credit) }, onResetDone) }
                        }
                        else -> null
                    },
                )
            }

            if (onOpenAllSettings != null) {
                PhoneAllSettingsRow(
                    title = PHONE_ACCOUNTS_ALL_TITLE,
                    subtitle = "Rotation strategy, encrypted backup and restore, token tests",
                    tag = "phone-accounts-all-settings",
                    onClick = onOpenAllSettings,
                )
            }
        }

        val activeCount = cards.count { it.isEnabled && !it.needsSignIn }
        BottomActionCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(
                        text = "${cards.size} ${if (cards.size == 1) "account" else "accounts"}",
                        style = ppmText(13f, FontWeight.SemiBold).copy(color = tokens.text.color),
                    )
                    BasicText(
                        text = "$activeCount active",
                        style = ppmText(11f).copy(color = tokens.text2.color),
                    )
                }
                PhonePillButton(
                    label = "+ Add account",
                    primary = true,
                    onClick = { signInSheetOpen = true },
                    modifier = Modifier.testTag("phone-accounts-add-btn"),
                )
            }
        }
    }

    // Account ⋮ Menu Sheet
    val currentMenuCard = menuCard
    if (currentMenuCard != null) {
        Sheet(
            title = currentMenuCard.label,
            subtitle = currentMenuCard.subtitle,
            onDismiss = { menuCard = null },
            forceBottomSheet = true,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ListRow(
                    title = "View profile",
                    subtitle = "Account details and usage windows",
                    leadingContent = { PpmIcon(ProductIcon.Users, 18.dp, tokens.text2.color) },
                    modifier = Modifier.testTag("phone-account-view-profile-${currentMenuCard.id}"),
                    onClick = {
                        menuCard = null
                        profileCard = currentMenuCard
                    },
                )
                if (onRenameAccount != null && currentMenuCard.renameCurrent != null) {
                    ListRow(
                        title = "Rename account",
                        subtitle = "Give this account a name of its own",
                        leadingContent = { PpmIcon(ProductIcon.Pencil, 18.dp, tokens.text2.color) },
                        modifier = Modifier.testTag("phone-account-rename-${currentMenuCard.id}"),
                        onClick = {
                            menuCard = null
                            renameCard = currentMenuCard
                        },
                    )
                }
                ListRow(
                    title = "Remove account",
                    subtitle = "Disconnect from this PPM server",
                    leadingContent = { PpmIcon(ProductIcon.Trash2, 18.dp, tokens.error.color) },
                    modifier = Modifier.testTag("phone-account-remove-${currentMenuCard.id}"),
                    onClick = {
                        menuCard = null
                        confirmDeleteCard = currentMenuCard
                    },
                )
            }
        }
    }

    val prioritised = priorityCard
    val prioritisedValue = prioritised?.priority
    if (prioritised != null && prioritisedValue != null && onSavePriority != null) {
        AccountPrioritySheet(
            name = prioritised.label,
            current = prioritisedValue,
            onSave = { priority -> onSavePriority(prioritised, priority); priorityCard = null },
            onCancel = { priorityCard = null },
            forceBottomSheet = true,
        )
    }

    chatsCard?.let { card ->
        val chats = runningChats[runningChatsKey(card.provider, card.id)].orEmpty()
        // The last chat ended while the list was open: it closes rather than come back by itself later.
        if (chats.isEmpty()) {
            LaunchedEffect(card.id) { chatsCard = null }
        } else {
            RunningChatsSheet(
                accountName = card.label,
                chats = chats,
                onOpen = { chat -> chatsCard = null; onOpenRunningChat(chat) },
                onDismiss = { chatsCard = null },
                forceBottomSheet = true,
            )
        }
    }

    val editing = capsEdit
    if (editing != null && onSaveCaps != null) {
        AccountCapsEditor(
            accountName = editing.first.label,
            view = editing.second,
            asSheet = true,
            onSave = { patch -> onSaveCaps(editing.first, editing.second, patch); capsEdit = null },
            onCancel = { capsEdit = null },
        )
    }

    val renaming = renameCard
    if (renaming != null && onRenameAccount != null) {
        PhoneAccountRenameSheet(
            current = renaming.renameCurrent.orEmpty(),
            onSave = { label -> onRenameAccount(renaming, label); renameCard = null },
            onCancel = { renameCard = null },
        )
    }

    // Remove Account Confirmation Sheet
    val targetDelete = confirmDeleteCard
    if (targetDelete != null) {
        Sheet(
            title = "Remove ${targetDelete.label}?",
            subtitle = "This disconnects the account from your PPM server. Active chats switch to the next enabled account.",
            onDismiss = { confirmDeleteCard = null },
            forceBottomSheet = true,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                PhonePillButton(
                    label = "Cancel",
                    onClick = { confirmDeleteCard = null },
                    modifier = Modifier.weight(1f),
                )
                PhonePillButton(
                    label = "Remove account",
                    danger = true,
                    onClick = {
                        confirmDeleteCard = null
                        onDeleteAccount(targetDelete)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("phone-account-confirm-remove-${targetDelete.id}"),
                )
            }
        }
    }

    // Sign-in / Add Account Sheet
    if (signInSheetOpen) {
        PhoneAccountSignInSheet(
            provider = activeProvider,
            codexDeviceCode = codexDeviceCode,
            codexVerificationUrl = codexVerificationUrl,
            onDismiss = { signInSheetOpen = false },
            onStartSignIn = { method -> onStartSignIn(activeProvider, method) },
            onSubmit = { mode, value, label ->
                signInSheetOpen = false
                onSubmitCodeOrKey(activeProvider, mode, value, label)
            },
        )
    }
    }
}

@Composable
private fun PhoneAccountCard(
    card: PhoneAccountCardData,
    onToggle: (Boolean) -> Unit,
    onToggleDailyGuard: (() -> Unit)?,
    guardToggling: Boolean,
    onEditCaps: ((CapsView) -> Unit)?,
    onOpenSignIn: () -> Unit,
    onOpenMenu: () -> Unit,
    chats: List<RunningChat>,
    onOpenChats: () -> Unit,
    onEditPriority: (() -> Unit)?,
    reveal: AccountReveal? = null,
    resets: (@Composable () -> Unit)? = null,
) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(14.dp)
    val borderColor = when {
        reveal?.flash == true -> tokens.accent.color
        card.needsSignIn -> tokens.warning.opacity(0.45).color
        card.isActive -> tokens.accent.opacity(0.55).color
        else -> tokens.borderSoft.color
    }

    Column(
        modifier = Modifier
            .then(if (reveal != null) Modifier.bringIntoViewRequester(reveal.requester) else Modifier)
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.panel.color)
            .cssBorder(borderColor, shape)
            .padding(14.dp)
            .testTag("phone-account-card-${card.id}"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    // The status chip keeps its own width and the name takes what is left, cut with "…": a long
                    // email once squeezed "Active" into three lines.
                    BasicText(
                        text = card.label,
                        modifier = Modifier.weight(1f, fill = false),
                        style = ppmText(14f, FontWeight.SemiBold).copy(color = tokens.text.color),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val badgeText = when {
                        card.needsSignIn -> "Needs sign-in"
                        card.isActive -> "Active"
                        !card.isEnabled -> "Disabled"
                        else -> null
                    }
                    if (badgeText != null) {
                        val badgeColor = when {
                            card.needsSignIn -> tokens.warning
                            card.isActive -> tokens.success
                            else -> tokens.text3
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(badgeColor.opacity(0.14).color)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .testTag("phone-account-badge-${card.id}"),
                        ) {
                            BasicText(
                                text = badgeText,
                                style = ppmText(10f, FontWeight.SemiBold).copy(color = badgeColor.color),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
                BasicText(
                    text = card.subtitle,
                    style = ppmText(12f).copy(color = tokens.text2.color),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (card.needsSignIn) {
                PhonePillButton(
                    label = "Sign in",
                    primary = true,
                    onClick = onOpenSignIn,
                    modifier = Modifier.testTag("phone-account-signin-${card.id}"),
                )
            } else {
                Box(
                    modifier = Modifier
                        .ppmClickable(
                            onClickLabel = "Toggle ${card.label}",
                            onClick = { onToggle(!card.isEnabled) },
                        )
                        .testTag("phone-account-toggle-${card.id}"),
                ) {
                    PpmSwitch(
                        checked = card.isEnabled,
                        onChange = { onToggle(!card.isEnabled) },
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .ppmClickable(
                        onClickLabel = "Account actions for ${card.label}",
                        onClick = onOpenMenu,
                    )
                    .testTag("phone-account-more-${card.id}"),
                contentAlignment = Alignment.Center,
            ) {
                PpmIcon(ProductIcon.MoreVertical, 18.dp, tokens.text2.color)
            }
        }

        RunningChatsChip(card.id, card.label, chats, onOpenChats)

        // What is wrong with the login: said once, above the numbers it makes untrustworthy.
        if (card.tokenNote != null) {
            BasicText(
                text = card.tokenNote,
                style = ppmText(11f, FontWeight.Medium).copy(color = tokens.warning.color),
                modifier = Modifier.testTag("phone-account-note-${card.id}"),
            )
        }

        // Stacked vertical usage meters. Numbers read long ago are dimmed, and say how long ago.
        if (card.meters.isNotEmpty()) {
            if (card.usageStale && card.usageUpdated != null) {
                BasicText(
                    text = "Updated ${card.usageUpdated}",
                    style = ppmText(11f).copy(color = tokens.warning.color),
                    modifier = Modifier.testTag("phone-account-stale-${card.id}"),
                )
            }
            Column(
                modifier = Modifier.alpha(if (card.usageStale) 0.5f else 1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (meter in card.meters) {
                    val clamped = (meter.percent ?: 0).coerceIn(0, 100)
                    val barColor = when {
                        clamped >= 90 -> tokens.error.color
                        clamped >= 75 -> tokens.warning.color
                        else -> tokens.accent.color
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BasicText(
                                text = meter.label,
                                modifier = Modifier.weight(1f),
                                style = ppmText(11f, FontWeight.Medium).copy(color = tokens.text2.color),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val rightText = buildString {
                                append(if (meter.percent == null) "—" else "$clamped%")
                                if (!meter.resetHint.isNullOrBlank()) {
                                    append(" · ")
                                    append(meter.resetHint)
                                }
                            }
                            BasicText(
                                text = rightText,
                                style = ppmText(11f, kind = FontKind.MONO).copy(color = tokens.text3.color),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(tokens.panel2.color),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(fraction = (clamped / 100f).coerceIn(0f, 1f))
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(barColor),
                            )
                        }
                    }
                }
            }
        }

        card.hold?.let { AccountHoldLine(card.id, it) }
        CodexCreditBlock(card.id, card.creditHold, card.creditLines)

        // Under the bars, in the order of every provider's card: caps, then priority, then the Daily guard.
        if (onEditCaps != null || card.capsViews.any { !it.isEmpty }) CapsBlock(card.capsViews, onEdit = onEditCaps)
        if (card.priority != null && onEditPriority != null) AccountPriorityRow(card.id, card.priority, onEditPriority)
        card.dailyGuard?.let { DailyGuardBox(it, onToggleDailyGuard, guardToggling) }

        // The account's free resets, a section of its own at the bottom of the card.
        resets?.invoke()
    }
}

@Composable
private fun PhoneAccountProfileView(
    card: PhoneAccountCardData,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.bgSolid.color),
    ) {
        PhoneSettingsSubPageHeader(
            title = card.label,
            onBack = onBack,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PhoneSectionCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ProfileFieldRow("Provider", phoneProviderDisplayName(card.provider))
                    ProfileFieldRow("Identity", card.subtitle)
                    if (!card.planLabel.isNullOrBlank()) {
                        ProfileFieldRow("Plan", card.planLabel)
                    }
                    ProfileFieldRow("Status", card.status.replaceFirstChar { it.uppercase() })
                }
            }

            if (card.meters.isNotEmpty()) {
                PhoneSectionCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        BasicText(
                            text = "Current Usage Windows",
                            style = ppmText(13f, FontWeight.SemiBold).copy(color = tokens.text.color),
                        )
                        for (m in card.meters) {
                            ProfileFieldRow(
                                label = m.label,
                                value = (m.percent?.let { "$it%" } ?: "—") + (m.resetHint?.let { " ($it)" } ?: ""),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileFieldRow(label: String, value: String) {
    val tokens = LocalPpmTokens.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = label,
            style = ppmText(12f).copy(color = tokens.text2.color),
        )
        BasicText(
            text = value,
            style = ppmText(12f, FontWeight.Medium, kind = FontKind.MONO).copy(color = tokens.text.color),
        )
    }
}

@Composable
private fun PhoneAccountSignInSheet(
    provider: String,
    codexDeviceCode: String?,
    codexVerificationUrl: String?,
    onDismiss: () -> Unit,
    onStartSignIn: (method: String) -> Unit,
    onSubmit: (mode: String, value: String, label: String?) -> Unit,
) {
    val tokens = LocalPpmTokens.current
    var mode by remember(provider) {
        mutableStateOf(
            when (provider) {
                "codex" -> "device"
                else -> "oauth"
            },
        )
    }
    var codeOrKeyInput by remember { mutableStateOf("") }
    var labelInput by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    Sheet(
        title = "Sign in to ${phoneProviderDisplayName(provider)}",
        onDismiss = onDismiss,
        forceBottomSheet = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (provider) {
                "claude" -> {
                    PhoneSegmentedControl(
                        items = listOf(
                            "oauth" to "Browser OAuth",
                            "key" to "Token / API Key",
                        ),
                        selectedId = mode,
                        onSelect = { mode = it },
                        tagPrefix = "phone-claude-signin-mode",
                    )
                    if (mode == "oauth") {
                        BasicText(
                            text = "1. Open Anthropic sign-in in your browser.\n2. Copy the code#state shown on the callback page and paste it below.",
                            style = ppmText(12f, lineHeight = 17f).copy(color = tokens.text2.color),
                        )
                        PhonePillButton(
                            label = "Open browser",
                            primary = true,
                            onClick = { onStartSignIn("oauth") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("phone-claude-open-browser"),
                        )
                        SettingsTextInput(
                            value = codeOrKeyInput,
                            onValueChange = { codeOrKeyInput = it },
                            placeholder = "Paste authorization code#state",
                            mono = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("phone-claude-code-input"),
                        )
                        PhonePillButton(
                            label = "Exchange code",
                            primary = true,
                            enabled = codeOrKeyInput.isNotBlank(),
                            onClick = { onSubmit("oauth", codeOrKeyInput, null) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("phone-claude-exchange-btn"),
                        )
                    } else {
                        SettingsTextInput(
                            value = labelInput,
                            onValueChange = { labelInput = it },
                            placeholder = "Label (e.g. Work Max)",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        SettingsPasswordInput(
                            value = codeOrKeyInput,
                            onValueChange = { codeOrKeyInput = it },
                            placeholder = "sk-ant-...",
                            visible = passwordVisible,
                            onToggleVisible = { passwordVisible = !passwordVisible },
                            modifier = Modifier.fillMaxWidth(),
                            inputTestTag = "phone-claude-key-input",
                        )
                        PhonePillButton(
                            label = "Add account",
                            primary = true,
                            enabled = codeOrKeyInput.isNotBlank(),
                            onClick = { onSubmit("key", codeOrKeyInput, labelInput) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("phone-claude-add-key-submit"),
                        )
                    }
                }

                "codex" -> {
                    PhoneSegmentedControl(
                        items = listOf(
                            "device" to "Device code",
                            "browser" to "Browser",
                            "key" to "API key",
                        ),
                        selectedId = mode,
                        onSelect = { mode = it },
                        tagPrefix = "phone-codex-signin-mode",
                    )
                    when (mode) {
                        "device" -> {
                            BasicText(
                                text = "Start device login to get an 8-character code for auth.openai.com/codex/device.",
                                style = ppmText(12f, lineHeight = 17f).copy(color = tokens.text2.color),
                            )
                            if (!codexDeviceCode.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(tokens.panel2.color)
                                        .padding(12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        text = codexDeviceCode,
                                        style = ppmText(18f, FontWeight.Bold, kind = FontKind.MONO).copy(color = tokens.accent.color),
                                    )
                                }
                            }
                            PhonePillButton(
                                label = if (codexDeviceCode.isNullOrBlank()) "Start device code login" else "Open verification page",
                                primary = true,
                                onClick = { onStartSignIn("device") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        "browser" -> {
                            PhonePillButton(
                                label = "Open browser login",
                                onClick = { onStartSignIn("browser") },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SettingsTextInput(
                                value = codeOrKeyInput,
                                onValueChange = { codeOrKeyInput = it },
                                placeholder = "Paste http://localhost:1455/auth/callback?...",
                                mono = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            PhonePillButton(
                                label = "Submit callback URL",
                                primary = true,
                                enabled = codeOrKeyInput.isNotBlank(),
                                onClick = { onSubmit("callback", codeOrKeyInput, null) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        else -> {
                            SettingsTextInput(
                                value = labelInput,
                                onValueChange = { labelInput = it },
                                placeholder = "Label (optional)",
                                modifier = Modifier.fillMaxWidth(),
                            )
                            SettingsPasswordInput(
                                value = codeOrKeyInput,
                                onValueChange = { codeOrKeyInput = it },
                                placeholder = "sk-...",
                                visible = passwordVisible,
                                onToggleVisible = { passwordVisible = !passwordVisible },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            PhonePillButton(
                                label = "Add API key",
                                primary = true,
                                enabled = codeOrKeyInput.isNotBlank(),
                                onClick = { onSubmit("key", codeOrKeyInput, labelInput) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                else -> {
                    BasicText(
                        text = "Sign in with Google for Antigravity, then paste the callback URL or authorization code if needed.",
                        style = ppmText(12f, lineHeight = 17f).copy(color = tokens.text2.color),
                    )
                    PhonePillButton(
                        label = "Open Google sign-in",
                        primary = true,
                        onClick = { onStartSignIn("google") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SettingsTextInput(
                        value = codeOrKeyInput,
                        onValueChange = { codeOrKeyInput = it },
                        placeholder = "Paste callback URL or code",
                        mono = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    PhonePillButton(
                        label = "Complete sign-in",
                        primary = true,
                        enabled = codeOrKeyInput.isNotBlank(),
                        onClick = { onSubmit("code", codeOrKeyInput, null) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

/** Mirrors ACCOUNT_LABEL_MAX on the server, which is what actually enforces it. */
internal const val PHONE_ACCOUNT_LABEL_MAX = 80

/**
 * Rename account (`account-rename-dialog.tsx`, its bottom-sheet form): Save is live once the
 * trimmed name is new; a refusal shows the server's reason and keeps the sheet open.
 */
@Composable
internal fun PhoneAccountRenameSheet(
    current: String,
    onSave: suspend (String) -> Unit,
    onCancel: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    var name by remember(current) { mutableStateOf(current) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val trimmed = name.trim()
    val canSave = trimmed.isNotEmpty() && trimmed != current && !saving
    Sheet(
        title = "Rename account",
        onDismiss = { if (!saving) onCancel() },
        forceBottomSheet = true,
        modifier = Modifier.testTag("phone-account-rename-sheet"),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingsTextInput(
                value = name,
                onValueChange = { name = it.take(PHONE_ACCOUNT_LABEL_MAX) },
                placeholder = "e.g. Personal, Work",
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("phone-account-rename-input"),
            )
            error?.let {
                BasicText(it, Modifier.testTag("phone-account-rename-error"), style = ppmText(12f).copy(color = tokens.error.color))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PhonePillButton(
                    label = "Cancel",
                    enabled = !saving,
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp),
                )
                PhonePillButton(
                    label = if (saving) "Saving…" else "Save",
                    primary = true,
                    enabled = canSave,
                    onClick = {
                        saving = true
                        error = null
                        scope.launch {
                            try {
                                onSave(trimmed)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.message?.takeIf { it.isNotBlank() } ?: "Could not rename the account"
                                saving = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("phone-account-rename-save"),
                )
            }
        }
    }
}
