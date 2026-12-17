package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.ContributingRange
import dev.ohmyoops.ppm.protocol.UsageContributing
import dev.ohmyoops.ppm.state.LimitRow
import dev.ohmyoops.ppm.state.ManageUsageLink
import dev.ohmyoops.ppm.state.accountUsageResetLine
import dev.ohmyoops.ppm.state.contributingCauseRows
import dev.ohmyoops.ppm.state.contributingMcpRows
import dev.ohmyoops.ppm.state.contributingRangeNote
import dev.ohmyoops.ppm.state.msUntilNextReset
import dev.ohmyoops.ppm.state.passedResets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val ACCOUNT_USAGE_TITLE = "Account and usage"

/**
 * "Account and usage" bottom sheet (ppm/180, `AccountUsageDialog` in `account-usage-panel.tsx`):
 * the account and its plan, every limit window with its reset time and coloured bar, the
 * provider's manage-usage link, and (for Claude) what has been consuming the limits on this server.
 */
@Composable
fun AccountUsageSheet(
    account: String?,
    plan: String?,
    rows: List<LimitRow>,
    manage: ManageUsageLink?,
    showContributing: Boolean,
    contributingAccountId: String?,
    loadContributing: (suspend (ContributingRange, String?) -> UsageContributing)? = null,
    onRefresh: (() -> Unit)? = null,
    onSwitchAccount: (() -> Unit)? = null,
    onClose: () -> Unit,
) {
    val maxSheetHeight = (LocalConfiguration.current.screenHeightDp * 0.85f).dp
    BottomSheet(
        onDismiss = onClose,
        modifier = Modifier
            .heightIn(max = maxSheetHeight)
            .testTag("account-usage-dialog")
            .semantics { paneTitle = ACCOUNT_USAGE_TITLE },
    ) {
        AccountUsagePanel(
            account = account,
            plan = plan,
            rows = rows,
            manage = manage,
            showContributing = showContributing,
            contributingAccountId = contributingAccountId,
            loadContributing = loadContributing,
            onRefresh = onRefresh,
            onSwitchAccount = onSwitchAccount,
            onClose = onClose,
        )
    }
}

private sealed interface ContributingLoad {
    data object Loading : ContributingLoad
    data class Error(val message: String) : ContributingLoad
    data class Ready(val data: UsageContributing) : ContributingLoad
}

/**
 * Inner body of [AccountUsageSheet] (`AccountUsagePanel` in `account-usage-panel.tsx`), kept
 * separate from [BottomSheet]'s `Dialog` window so unit tests can drive it directly under Robolectric.
 */
@Composable
fun AccountUsagePanel(
    account: String?,
    plan: String?,
    rows: List<LimitRow>,
    manage: ManageUsageLink?,
    showContributing: Boolean,
    contributingAccountId: String?,
    loadContributing: (suspend (ContributingRange, String?) -> UsageContributing)? = null,
    onRefresh: (() -> Unit)? = null,
    onSwitchAccount: (() -> Unit)? = null,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val uriHandler = LocalUriHandler.current
    val clock = LocalResetClock.current
    val zone = LocalResetZone.current
    val nowMs = rememberResetClockMillis()

    // Re-read limits once for each reset timestamp that passes while the sheet stays open (ppm/184).
    val currentOnRefresh by rememberUpdatedState(onRefresh)
    val askedResets = remember { mutableSetOf<String>() }
    val rowSignature = remember(rows) { rows.joinToString("|") { "${it.key}@${it.resetsAt}" } }
    LaunchedEffect(rowSignature) {
        while (true) {
            val cb = currentOnRefresh ?: break
            val now = clock()
            val fresh = passedResets(rows, now).filter { askedResets.add(it) }
            if (fresh.isNotEmpty()) cb()
            val wait = msUntilNextReset(rows, now) ?: break
            delay((wait + 1_000L).coerceAtMost(2_000_000_000L))
        }
    }

    Column(modifier.fillMaxWidth().testTag("account-usage-panel")) {
        FooterPopoverHeader {
            BasicText(
                ACCOUNT_USAGE_TITLE,
                Modifier.weight(1f),
                style = ppmText(if (mobile) 14f else 13f, FontWeight.SemiBold, lineHeight = if (mobile) 20f else 18f).copy(
                    color = tokens.text.color,
                ),
                maxLines = 1,
                softWrap = false,
            )
            if (onSwitchAccount != null) {
                val switchShape = RoundedCornerShape(6.dp)
                Box(
                    Modifier
                        .clip(switchShape)
                        .ppmClickable(
                            pressedColor = tokens.surfaceHover.color,
                            hoverColor = tokens.surfaceHover.color,
                            shape = switchShape,
                            role = Role.Button,
                            onClickLabel = "Switch account",
                            onClick = onSwitchAccount,
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("account-usage-switch"),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        "Switch account",
                        style = ppmText(if (mobile) 12f else 11f, FontWeight.Medium, lineHeight = 16f).copy(
                            color = tokens.accent.color,
                        ),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            val closeShape = RoundedCornerShape(6.dp)
            Box(
                Modifier
                    .size(if (mobile) 36.dp else 24.dp)
                    .clip(closeShape)
                    .semantics { contentDescription = "Close" }
                    .ppmClickable(
                        pressedColor = tokens.surfaceHover.color,
                        hoverColor = tokens.surfaceHover.color,
                        shape = closeShape,
                        role = Role.Button,
                        onClick = onClose,
                    )
                    .testTag("account-usage-close"),
                contentAlignment = Alignment.Center,
            ) {
                PpmIcon(ProductIcon.X, 14.dp, tokens.text3.color)
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = if (mobile) 10.dp else 12.dp)
                .testTag("account-usage-body"),
        ) {
            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                BasicText(
                    account?.takeIf { it.isNotBlank() } ?: "Default account",
                    Modifier.testTag("account-usage-account"),
                    style = ppmText(if (mobile) 14f else 13f, FontWeight.Medium, lineHeight = 19f).copy(
                        color = tokens.text.color,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!plan.isNullOrBlank()) {
                    BasicText(
                        plan,
                        Modifier.testTag("account-usage-plan"),
                        style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .cssBorder(tokens.borderSoft.color, sides = CssSides.Top)
                    .padding(top = 4.dp),
            ) {
                if (rows.isEmpty()) {
                    BasicText(
                        "No usage reading for this account yet.",
                        Modifier.padding(vertical = 8.dp).testTag("account-usage-empty"),
                        style = ppmText(12f, lineHeight = 17f).copy(color = tokens.text3.color),
                    )
                } else {
                    for (row in rows) {
                        AccountLimitRowView(
                            row = row,
                            resetText = accountUsageResetLine(row.resetsAt, nowMs, zone),
                        )
                    }
                }
            }

            if (manage != null) {
                val linkShape = RoundedCornerShape(6.dp)
                Row(
                    Modifier
                        .padding(top = 4.dp)
                        .clip(linkShape)
                        .ppmClickable(
                            pressedColor = tokens.surfaceHover.color,
                            hoverColor = tokens.surfaceHover.color,
                            shape = linkShape,
                            role = Role.Button,
                            onClickLabel = manage.label,
                            onClick = { runCatching { uriHandler.openUri(manage.href) } },
                        )
                        .padding(vertical = 6.dp)
                        .testTag("account-usage-manage"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BasicText(
                        manage.label,
                        style = ppmText(if (mobile) 13f else 12f, lineHeight = 17f).copy(color = tokens.accent.color),
                        maxLines = 1,
                        softWrap = false,
                    )
                    PpmIcon(ProductIcon.ExternalLink, 12.dp, tokens.accent.color)
                }
            }

            if (showContributing && loadContributing != null) {
                ContributingSection(
                    accountId = contributingAccountId,
                    loadContributing = loadContributing,
                )
            }
        }
    }
}

@Composable
private fun AccountLimitRowView(
    row: LimitRow,
    resetText: String?,
) {
    val tokens = LocalPpmTokens.current
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .testTag("limit-row:${row.key}"),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicText(
                row.title,
                Modifier.weight(1f),
                style = ppmText(13f, FontWeight.Medium, lineHeight = 18f).copy(color = tokens.text.color),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(
                "${row.pct}%",
                Modifier.testTag("limit-pct:${row.key}"),
                style = ppmText(13f, FontWeight.SemiBold, lineHeight = 18f).copy(
                    color = footerUsageTextColor(row.pct),
                    fontFeatureSettings = "tnum",
                ),
                maxLines = 1,
                softWrap = false,
            )
        }
        if (resetText != null) {
            BasicText(
                resetText,
                Modifier.padding(top = 2.dp).testTag("limit-reset:${row.key}"),
                style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(6.dp))
        UsageTrack(pct = row.pct, modifier = Modifier.fillMaxWidth(), height = 6.dp)
    }
}

@Composable
private fun ContributingSection(
    accountId: String?,
    loadContributing: suspend (ContributingRange, String?) -> UsageContributing,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    var range by remember { mutableStateOf(ContributingRange.DAY) }
    var load by remember { mutableStateOf<ContributingLoad>(ContributingLoad.Loading) }
    val currentLoader by rememberUpdatedState(loadContributing)

    LaunchedEffect(range, accountId) {
        load = ContributingLoad.Loading
        load = try {
            ContributingLoad.Ready(currentLoader(range, accountId))
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            ContributingLoad.Error(t.message?.takeIf { it.isNotBlank() } ?: "Could not load usage details")
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .cssBorder(tokens.borderSoft.color, sides = CssSides.Top)
            .padding(top = 10.dp)
            .testTag("usage-contributing"),
    ) {
        BasicText(
            "What's contributing to your limits usage?",
            style = ppmText(if (mobile) 13f else 12f, FontWeight.SemiBold, lineHeight = 18f).copy(
                color = tokens.text.color,
            ),
        )
        BasicText(
            "Approximate · PPM chats on this machine only",
            Modifier.padding(top = 2.dp),
            style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color),
        )

        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(tokens.surfaceHover.color)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (option in ContributingRange.entries) {
                    val active = range == option
                    val tabShape = RoundedCornerShape(4.dp)
                    Box(
                        Modifier
                            .clip(tabShape)
                            .background(if (active) tokens.panel.color else androidx.compose.ui.graphics.Color.Transparent)
                            .semantics { selected = active }
                            .ppmClickable(
                                pressedColor = tokens.surfaceHover.color,
                                shape = tabShape,
                                role = Role.Tab,
                                onClick = { range = option },
                            )
                            .padding(horizontal = 12.dp, vertical = if (mobile) 5.dp else 3.dp)
                            .testTag("contributing-range-${option.wire}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            if (option == ContributingRange.DAY) "Day" else "Week",
                            style = ppmText(12f, if (active) FontWeight.Medium else FontWeight.Normal, lineHeight = 16f).copy(
                                color = if (active) tokens.text.color else tokens.text2.color,
                            ),
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
            BasicText(
                contributingRangeNote(range),
                Modifier.weight(1f),
                style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        when (val state = load) {
            ContributingLoad.Loading -> {
                BasicText(
                    "Reading this machine's chats…",
                    Modifier.padding(top = 8.dp).testTag("contributing-loading"),
                    style = ppmText(12f, lineHeight = 17f).copy(color = tokens.text3.color),
                )
            }
            is ContributingLoad.Error -> {
                BasicText(
                    state.message,
                    Modifier.padding(top = 8.dp).testTag("contributing-error"),
                    style = ppmText(12f, lineHeight = 17f).copy(color = tokens.error.color),
                )
            }
            is ContributingLoad.Ready -> {
                val causes = contributingCauseRows(state.data)
                val servers = contributingMcpRows(state.data)
                Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    if (causes.isEmpty() && servers.isEmpty()) {
                        val suffix = if (state.data.turns == 0) ": no turns in this range" else ""
                        BasicText(
                            "Nothing stands out$suffix.",
                            Modifier.testTag("contributing-empty"),
                            style = ppmText(12f, lineHeight = 17f).copy(color = tokens.text3.color),
                        )
                    }
                    for (cause in causes) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .testTag("contributing-cause:${cause.key}"),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            BasicText(
                                "${cause.pct}%",
                                Modifier.width(36.dp),
                                style = ppmText(12f, FontWeight.SemiBold, lineHeight = 17f).copy(
                                    color = tokens.text.color,
                                    textAlign = TextAlign.End,
                                    fontFeatureSettings = "tnum",
                                ),
                                maxLines = 1,
                                softWrap = false,
                            )
                            Column(Modifier.weight(1f)) {
                                BasicText(
                                    cause.title,
                                    style = ppmText(12f, FontWeight.Medium, lineHeight = 17f).copy(color = tokens.text.color),
                                )
                                BasicText(
                                    cause.detail,
                                    Modifier.testTag("contributing-detail:${cause.key}"),
                                    style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color),
                                )
                                BasicText(
                                    cause.hint,
                                    style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color),
                                )
                            }
                        }
                    }
                    if (servers.isNotEmpty()) {
                        Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            BasicText(
                                "% of usage",
                                style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color),
                            )
                            for (mcp in servers) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                        .testTag("contributing-mcp:${mcp.server}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    BasicText(
                                        "${mcp.pct}%",
                                        Modifier.width(36.dp),
                                        style = ppmText(12f, FontWeight.SemiBold, lineHeight = 17f).copy(
                                            color = tokens.text.color,
                                            textAlign = TextAlign.End,
                                            fontFeatureSettings = "tnum",
                                        ),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                    BasicText(
                                        mcp.server,
                                        Modifier.weight(1f),
                                        style = ppmText(12f, lineHeight = 17f).copy(color = tokens.text.color),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    BasicText(
                                        "MCP",
                                        style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color),
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                    if (state.data.unknownAccountTurns > 0) {
                        val n = state.data.unknownAccountTurns
                        BasicText(
                            "$n turn${if (n == 1) "" else "s"} with unknown account not counted",
                            Modifier.padding(top = 6.dp).testTag("contributing-unknown"),
                            style = ppmText(11f, lineHeight = 15f).copy(color = tokens.text3.color),
                        )
                    }
                }
            }
        }
    }
}
