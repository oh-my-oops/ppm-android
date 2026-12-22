package dev.ohmyoops.ppm.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import java.text.BreakIterator
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.Rgba
import dev.ohmyoops.ppm.design.ThemeShadow
import dev.ohmyoops.ppm.design.ThemeTokens
import dev.ohmyoops.ppm.design.WebCursor
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.cssBorderInset
import dev.ohmyoops.ppm.design.cssBorderPx
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmShadow
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.rememberHover
import dev.ohmyoops.ppm.protocol.AccountInfo
import dev.ohmyoops.ppm.protocol.AccountUsageEntry
import dev.ohmyoops.ppm.protocol.DailyGuard
import dev.ohmyoops.ppm.protocol.LimitBucket
import dev.ohmyoops.ppm.state.CapsView
import dev.ohmyoops.ppm.state.CardUsageRow
import dev.ohmyoops.ppm.state.claudeUsageRows
import dev.ohmyoops.ppm.state.dailyGuardLines
import dev.ohmyoops.ppm.state.UsageTone
import dev.ohmyoops.ppm.state.claudeTokenNote
import dev.ohmyoops.ppm.state.currentClaudeUsage
import dev.ohmyoops.ppm.state.formatExpiry
import dev.ohmyoops.ppm.state.formatLastUpdated
import dev.ohmyoops.ppm.state.formatResetTime
import dev.ohmyoops.ppm.state.isClaudeUsageStale
import dev.ohmyoops.ppm.state.isExpired
import dev.ohmyoops.ppm.state.isoMillis
import dev.ohmyoops.ppm.state.tokenStatus
import dev.ohmyoops.ppm.state.usagePercent

/** Where a card sits (`layout`): a card in the sideways strip, or a cell of the fullscreen grid. */
enum class AccountCardLayout { Strip, Grid }

/** A figure's colour: `pctColor` / `barColor`, or `text-text-subtle` where there is none. */
fun ThemeTokens.tone(tone: UsageTone): Rgba = when (tone) {
    UsageTone.Success -> success
    UsageTone.Warning -> warning
    UsageTone.Error -> error
    UsageTone.Subtle -> text3
}

/** `duration-500` on Tailwind's easing: how a card's flash comes and goes. */
private val FlashFade = tween<Color>(500, easing = FastOutSlowInEasing)

/**
 * One account as every provider shows it (account-card.tsx, dense), in one order: its name and
 * badges, the Use button and the on/off switch beside them, its windows ([rows], Claude's own
 * unless a provider hands over its own), its usage caps ([capsViews], [onEditCaps] to set them), the Daily guard
 * the server reports for an account with a weekly window, its free resets ([resetCreditAction], a
 * section of their own at the bottom), and a
 * footer of the facts worth acting on — when the figures were read and when the sign-in ends. An expired account, or one
 * whose sign-in was refused, is dimmed; the expired one also loses its switch.
 *
 * The badges' explanations are the web's tooltips, which a tap never opens there: they wait for
 * the mouse hover pass. "Expired" and "Sign in again" lead to Settings until it can sign an
 * account in again.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountCard(
    entry: AccountUsageEntry,
    isActive: Boolean,
    accountInfo: AccountInfo?,
    layout: AccountCardLayout,
    modifier: Modifier = Modifier,
    flash: Boolean = false,
    onToggle: ((id: String, status: String) -> Unit)? = null,
    toggling: Boolean = false,
    onSelect: ((id: String) -> Unit)? = null,
    unselectableReason: String? = null,
    selecting: Boolean = false,
    planLabel: String? = null,
    reauthHint: String? = null,
    onReauth: ((id: String) -> Unit)? = null,
    dailyGuard: DailyGuard? = null,
    onDailyGuardToggle: (() -> Unit)? = null,
    dailyGuardToggling: Boolean = false,
    /** The windows to draw; null is a Claude account's own, read from [entry]. */
    rows: List<CardUsageRow>? = null,
    capsViews: List<CapsView> = emptyList(),
    /** Opens the form that sets the caps of one group of [capsViews] (ppm/236); null leaves the caps read only. */
    onEditCaps: ((CapsView) -> Unit)? = null,
    /** A line under the name (an e-mail) and a small outlined tag beside it (where the login lives). */
    subtitle: String? = null,
    typeLabel: String? = null,
    toggleTag: String? = null,
    typeLabelTag: String? = null,
    planLabelTag: String? = null,
    resetCreditAction: (@Composable () -> Unit)? = null,
    staleUsageHint: String? = null,
    now: Long = System.currentTimeMillis(),
) {
    val tokens = LocalPpmTokens.current
    // A window whose reset has passed has restarted (ppm/125); the numbers of one read long ago are dimmed.
    val usage = currentClaudeUsage(entry.usage, now)
    val readLongAgo = if (rows == null) isClaudeUsageStale(usage.lastFetchedAt, now) else staleUsageHint != null
    val cannotRenew = claudeTokenNote(accountInfo, now)?.takeIf { !it.needsSignIn }
    val status = accountInfo?.status ?: entry.accountStatus
    val isExpired = accountInfo?.isExpired(now) == true
    val ts = tokenStatus(accountInfo, now)
    val needsReauth = accountInfo?.reauthRequired == true || reauthHint != null
    val grantExpiresAtMs = accountInfo?.grantExpiresAt?.takeIf { it != 0L }?.let { it * 1000 }
    val grantEndingSoon = grantExpiresAtMs != null && grantExpiresAtMs - now < 5 * 86_400_000L
    val showTokenStatus = accountInfo != null &&
        (ts.label == "temp" || ts.label == "unknown" || (ts.label == "expired" && !isExpired && !needsReauth))
    val refusedReason = when {
        isExpired -> "Token expired — sign in again"
        needsReauth -> "Sign in again to use this account"
        else -> unselectableReason
    }
    val shape = RoundedCornerShape(8.dp)
    val shownRows = rows ?: if (usage.hasBuckets) claudeUsageRows(entry.usage, now) else emptyList()
    // Tailwind writes `/10` and `/40` after `/5` and `/30`, so a flash outranks being active.
    val fill by animateColorAsState(
        when {
            flash -> tokens.accent.opacity(0.1).color
            isActive -> tokens.accent.opacity(0.05).color
            else -> Color.Transparent
        },
        FlashFade,
        label = "card fill",
    )
    val edge by animateColorAsState(
        when {
            flash -> tokens.accent.opacity(0.4).color
            isActive -> tokens.accent.opacity(0.3).color
            else -> tokens.border.opacity(0.5).color
        },
        FlashFade,
        label = "card edge",
    )
    val sized = when (layout) {
        // `shrink-0 snap-start min-w-[300px]`: as wide as its widest row, never narrower.
        AccountCardLayout.Strip -> Modifier.widthIn(min = 300.dp).width(IntrinsicSize.Max)
        AccountCardLayout.Grid -> Modifier
    }
    CardColumn(
        layout == AccountCardLayout.Grid,
        modifier
            .then(sized)
            .alpha(if (isExpired || needsReauth) 0.5f else 1f)
            .clip(shape)
            .background(fill)
            .cssBorder(edge, shape)
            // `overflow-hidden` cuts at the padding box, inside the border and its curve.
            .clip(RoundedCornerShape(8.dp - with(LocalDensity.current) { cssBorderPx(1.dp).toDp() }))
            .padding(10.dp),
    ) {
        val gap = if (layout == AccountCardLayout.Grid) Modifier.padding(bottom = 6.dp) else Modifier
        CardHeaderRow(gap.fillMaxWidth().height(20.dp)) {
            // `flex-1`: in the strip the card is as wide as the whole name, so it is never cut there.
            CardName(entry.accountLabel ?: entry.accountId.take(8), ppmText(14f, FontWeight.Medium, lineHeight = 20f).copy(color = tokens.text.color))
            val badge = ppmText(10f, FontWeight.Medium, lineHeight = 15f)
            // `AccountHint`s with nothing to do: `cursor-help`, for the tooltip behind them.
            val hint = Modifier.pointerHoverIcon(WebCursor.Help)
            if (isActive) BasicText("Active", hint, style = badge.copy(color = tokens.accent.color), maxLines = 1, softWrap = false)
            if (onSelect != null && !isActive) UseButton(selecting, refused = refusedReason != null) { onSelect(entry.accountId) }
            if (isExpired) {
                ReauthChip("Expired", onReauth?.let { { it(entry.accountId) } })
            } else if (needsReauth) {
                ReauthChip("Sign in again", onReauth?.let { { it(entry.accountId) } })
            }
            capsViews.firstOrNull { it.name == null && it.chip != null }?.let { CapChip(it.chip!!, it.chipWarning) }
            if (!entry.isOAuth && !isExpired) BasicText("API key", hint, style = ppmText(10f, lineHeight = 15f).copy(color = tokens.text3.color), maxLines = 1, softWrap = false)
            typeLabel?.let {
                val outline = RoundedCornerShape(4.dp)
                BasicText(
                    it.uppercase(),
                    Modifier.cssBorder(tokens.border.color, outline).padding(horizontal = 4.dp).let { m -> if (typeLabelTag != null) m.testTag(typeLabelTag) else m },
                    style = ppmText(10f, lineHeight = 15f).copy(color = tokens.text3.color, letterSpacing = 0.25.sp),
                    maxLines = 1,
                    softWrap = false,
                )
            }
            planLabel?.let {
                // `uppercase tracking-wide`: 0.025em.
                BasicText(it.uppercase(), hint.let { m -> if (planLabelTag != null) m.testTag(planLabelTag) else m }, style = ppmText(10f, lineHeight = 15f).copy(color = tokens.text3.color, letterSpacing = 0.25.sp), maxLines = 1, softWrap = false)
            }
            // `flex items-center gap-0.5 shrink-0`, there even when empty, so its gap still counts.
            Box {
                if (!isExpired && onToggle != null) {
                    Box(if (toggleTag != null) Modifier.testTag(toggleTag) else Modifier) {
                        PpmSwitch(
                            checked = status != "disabled",
                            enabled = !toggling && status != "cooldown",
                            onChange = { onToggle(entry.accountId, status) },
                        )
                    }
                }
            }
        }
        subtitle?.let { BasicText(it, gap, style = ppmText(10f, lineHeight = 15f).copy(color = tokens.text3.color), maxLines = 1, overflow = TextOverflow.Ellipsis) }
        if (shownRows.isNotEmpty()) {
            Column(gap.alpha(if (readLongAgo) 0.5f else 1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (row in shownRows) AccountUsageBar(row.label, row.pct, row.reset)
            }
        } else {
            BasicText(
                if (entry.isOAuth) "No usage data yet" else "Usage tracking not available for API keys",
                gap,
                style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color),
            )
        }
        if (onEditCaps != null || capsViews.any { !it.isEmpty }) CapsBlock(capsViews, gap, onEditCaps)
        dailyGuard?.let { DailyGuardBox(it, onDailyGuardToggle, dailyGuardToggling, gap) }
        // The account's free resets, last above the footer, so cards side by side line up.
        resetCreditAction?.let { Box(gap.fillMaxWidth()) { it() } }
        // Always there, even empty: `space-y` still puts its gap above it. `gap-2` both ways, so
        // the facts that wrap in a narrow grid cell sit 8 apart.
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            val fact = ppmText(10f, lineHeight = 15f)
            usage.lastFetchedAt?.let(::isoMillis)?.let { read ->
                val stale = staleUsageHint != null || readLongAgo
                FooterFact(
                    ProductIcon.RefreshCw,
                    formatLastUpdated(read, now).orEmpty(),
                    if (stale) tokens.warning else tokens.text3,
                    fact,
                    Modifier.testTag("account-card-last-read-${entry.accountId}-${if (stale) "stale" else "fresh"}"),
                )
            }
            if (grantExpiresAtMs != null && !needsReauth) {
                FooterFact(ProductIcon.KeyRound, "sign-in ${formatExpiry(grantExpiresAtMs, now)}", if (grantEndingSoon) tokens.warning else tokens.text3, fact)
            }
            if (cannotRenew != null) {
                BasicText(cannotRenew.text, Modifier.testTag("account-card-cannot-renew-${entry.accountId}"), style = fact.copy(color = tokens.warning.color))
            } else if (showTokenStatus) BasicText("© ${ts.label}", Modifier.pointerHoverIcon(WebCursor.Help), style = fact.copy(color = tokens.tone(ts.tone).color))
        }
    }
}

/**
 * Daily guard (`flex min-h-12 items-center justify-between gap-3 rounded-md border px-2.5 py-1.5`):
 * its title and help mark over today's share of the week, and its switch on the right. The same
 * block for Claude, Codex and Antigravity, drawn from the server's reading and never worked out
 * here: red, with what is used against the cap, once the guard is on and holding turns back (for
 * Antigravity: any model group; each has a line of its own).
 */
@Composable
internal fun DailyGuardBox(guard: DailyGuard, onToggle: (() -> Unit)?, toggling: Boolean, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val held = guard.held
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background((if (held) tokens.error.opacity(0.05) else tokens.panel.opacity(0.4)).color)
            .cssBorder((if (held) tokens.error.opacity(0.4) else tokens.border.opacity(0.5)).color, shape)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .testTag(if (held) "daily-guard-held" else "daily-guard"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // `min-w-0`: in a narrow grid cell the title wraps beside its help mark and the line
        // under it runs past the column a word at a time, as the web's do.
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ShrinkRow(6.dp, between = false) {
                BasicText("Daily guard", style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = (if (held) tokens.error else tokens.text2).color))
                // The help mark's tooltip waits for 13a; its `cursor-help` and hover colour do not.
                val hover = rememberHover(instant = true)
                Box(Modifier.pointerHoverIcon(WebCursor.Help).hoverable(hover.source)) {
                    PpmIcon(ProductIcon.CircleHelp, 14.dp, tokens.text.mix(tokens.text3, hover.lit.toDouble()).color)
                }
            }
            for (line in dailyGuardLines(guard)) {
                CssWrapText(
                    line.text,
                    ppmText(10f, lineHeight = 15f).copy(color = (if (line.held) tokens.error else tokens.text3).color, fontFeatureSettings = "tnum"),
                )
            }
        }
        if (onToggle != null) Box(Modifier.testTag("daily-guard-toggle")) { PpmSwitch(checked = guard.enabled, enabled = !toggling, onChange = onToggle) }
    }
}

/** "Cap reached · 95%" beside the name (red), or "Cap not checked" (amber): `CapReachedChip`. */
@Composable
private fun CapChip(text: String, warning: Boolean) {
    val tokens = LocalPpmTokens.current
    val color = if (warning) tokens.warning else tokens.error
    val shape = CircleShape
    BasicText(
        text,
        Modifier
            .clip(shape)
            .background(color.opacity(0.1).color)
            .cssBorder(color.opacity(0.4).color, shape)
            .padding(horizontal = 6.dp)
            .testTag(if (warning) "cap-unchecked-chip" else "cap-reached-chip"),
        style = ppmText(10f, FontWeight.Medium, lineHeight = 15f).copy(color = color.color),
        maxLines = 1,
        softWrap = false,
    )
}

/**
 * The caps under the bars (`AccountUsageCapsRow`): why the account is held back, caps the server
 * cannot check, what today spent against the daily caps, and the caps themselves. An Antigravity
 * account has one group of these per model group, each under its name and chip. With [onEdit] each
 * group ends in an Edit button (ppm/236), and a group with nothing to say still shows it, so a first
 * cap can be set; without it the block is read only and a group with nothing to say is left out.
 */
@Composable
internal fun CapsBlock(views: List<CapsView>, modifier: Modifier = Modifier, onEdit: ((CapsView) -> Unit)? = null) {
    val tokens = LocalPpmTokens.current
    Column(modifier.fillMaxWidth().testTag("account-usage-caps"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for ((index, view) in views.withIndex()) {
            if (view.isEmpty && onEdit == null) continue
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                view.name?.let { name ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        BasicText(name, style = ppmText(11f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text2.color))
                        view.chip?.let { CapChip(it, view.chipWarning) }
                    }
                }
                view.heldBack?.let { BasicText(it, Modifier.testTag("cap-held-back"), style = ppmText(12f, lineHeight = 16f).copy(color = tokens.error.color)) }
                for (line in view.unchecked) BasicText(line, Modifier.testTag("cap-unchecked"), style = ppmText(12f, lineHeight = 16f).copy(color = tokens.warning.color))
                view.today?.let { BasicText(it, Modifier.testTag("cap-daily-used"), style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text2.color)) }
                if (view.summary != null || onEdit != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(1f).testTag("cap-summary"),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PpmIcon(ProductIcon.Gauge, 14.dp, tokens.text3.color)
                            CssWrapText(
                                view.summary?.let { "Usage caps $it" } ?: "No usage caps",
                                ppmText(12f, lineHeight = 16f).copy(color = (if (view.summary != null) tokens.text2 else tokens.text3).color, fontFeatureSettings = "tnum"),
                            )
                        }
                        if (onEdit != null) EditCapsButton(onClick = { onEdit(view) }, modifier = Modifier.testTag("cap-edit-$index"))
                    }
                }
            }
        }
    }
}

/** "Edit caps": a small outlined button at the end of the caps line, 40 dp tall on a phone so a thumb can hit it. */
@Composable
private fun EditCapsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    val hover = rememberHover()
    Box(
        modifier
            .heightIn(min = if (LocalPpmMobile.current) 40.dp else 24.dp)
            .clip(shape)
            .pointerHoverIcon(WebCursor.Pointer)
            .ppmClickable(pressedColor = tokens.panel2.color, hoverColor = tokens.panel2.color, shape = shape, source = hover.source, onClick = onClick)
            .cssBorder(tokens.border.color, shape)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText("Edit caps", style = ppmText(11f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text2.color), maxLines = 1, softWrap = false)
    }
}

/** A footer fact: a 12 px icon and its words, `inline-flex items-center gap-1`. */
@Composable
private fun FooterFact(icon: ProductIcon, text: String, color: Rgba, style: TextStyle, modifier: Modifier = Modifier) {
    Row(modifier.pointerHoverIcon(WebCursor.Help), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        PpmIcon(icon, 12.dp, color.color)
        BasicText(text, style = style.copy(color = color.color), maxLines = 1, softWrap = false)
    }
}

/**
 * "Use" (`px-1.5 py-0.5 rounded text-[10px] font-medium`): in the secondary colour, or the subtle
 * one when the account cannot take the chat, where pressing it says why. "Switching…" while the
 * switch is out.
 */
@Composable
private fun UseButton(selecting: Boolean, refused: Boolean, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(4.dp)
    val hover = rememberHover(enabled = !selecting)
    val rest = if (refused) tokens.text3 else tokens.text2
    val lit = if (refused) tokens.error else tokens.text
    val hoverFill = if (refused) tokens.error.opacity(0.1) else tokens.panel2
    Box(
        Modifier
            .clip(shape)
            .pointerHoverIcon(if (selecting) WebCursor.Wait else WebCursor.Pointer)
            .ppmClickable(
                enabled = !selecting,
                pressedColor = hoverFill.color,
                hoverColor = hoverFill.color,
                shape = shape,
                source = hover.source,
            ) { onClick() }
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        BasicText(
            if (selecting) "Switching…" else "Use",
            style = ppmText(10f, FontWeight.Medium, lineHeight = 15f).copy(color = lit.mix(rest, hover.lit.toDouble()).color),
        )
    }
}

/**
 * "Expired" / "Sign in again" (`AccountHint` with an action): red, dotted underline 2 px below,
 * `px-1 -mx-1` so its hover fill reaches past the word without moving it.
 */
@Composable
private fun ReauthChip(text: String, onClick: (() -> Unit)?) {
    val tokens = LocalPpmTokens.current
    val style = ppmText(10f, FontWeight.Medium, lineHeight = 15f).copy(color = tokens.error.color)
    if (onClick == null) {
        BasicText(text, Modifier.pointerHoverIcon(WebCursor.Help), style = style)
        return
    }
    val shape = RoundedCornerShape(4.dp)
    val hover = rememberHover()
    Box(
        Modifier
            .offsetOutward(4.dp)
            .clip(shape)
            .pointerHoverIcon(WebCursor.Pointer)
            .ppmClickable(pressedColor = tokens.error.opacity(0.1).color, hoverColor = tokens.error.opacity(0.1).color, shape = shape, source = hover.source, onClick = onClick)
            .padding(horizontal = 4.dp),
    ) {
        DottedUnderlineText(text, style, tokens.error.color)
    }
}

/**
 * A usage bar (`AccountUsageBar`): the window's name with "↻ resets in" on the right, then the
 * 8 px track filled to the figure and the figure itself, 40 px wide.
 */
@Composable
fun AccountUsageBar(label: String, pct: Int?, reset: String?) {
    val tokens = LocalPpmTokens.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        ShrinkRow(0.dp, between = true, Modifier.fillMaxWidth()) {
            BasicText(label, style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text.color))
            reset?.let { BasicText("↻ $it", style = ppmText(10f, lineHeight = 15f).copy(color = tokens.text3.color)) }
        }
        Row(Modifier.fillMaxWidth().height(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val color = pct?.let { tokens.tone(UsageTone.of(it)) } ?: tokens.text3
            BarTrack(pct, color, Modifier.weight(1f))
            BasicText(
                pct?.let { "$it%" } ?: "—",
                Modifier.width(40.dp),
                style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = color.color, textAlign = TextAlign.End, fontFeatureSettings = "tnum"),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

/**
 * The card's rows: `space-y-1.5` in the strip, and in the grid `flex flex-col justify-evenly` in
 * a cell that owns the height, each row at its own height and the room left shared around them.
 * Rows that no longer fit are centred, as Chrome falls `space-evenly` back to `center`, so the
 * card's `overflow-hidden` cuts both ends where a Column would squeeze the last rows to nothing.
 */
@Composable
private fun CardColumn(grid: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    if (!grid) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }
        return
    }
    Layout(content, modifier) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)) }
        val sizes = IntArray(placeables.size) { placeables[it].height }
        val positions = IntArray(sizes.size)
        // In a scrolling page (Settings → Accounts) no height is offered: `height: auto`, the rows' own.
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else sizes.sum().coerceAtLeast(constraints.minHeight)
        with(if (sizes.sum() > height) Arrangement.Center else Arrangement.SpaceEvenly) { arrange(height, sizes, positions) }
        layout(constraints.maxWidth, height) {
            placeables.forEachIndexed { i, placeable -> placeable.placeRelative(0, positions[i]) }
        }
    }
}

/**
 * `flex items-center gap-2` with the name `flex-1 min-w-0` and everything after it `shrink-0`:
 * the name takes whatever is left, down to nothing, and the rest keep their widths even past the
 * card's edge, where its `overflow-hidden` cuts them. A Row would squeeze the last one instead.
 */
@Composable
private fun CardHeaderRow(modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier, CardHeader)
}

private object CardHeader : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val gap = 8.dp.roundToPx()
        val height = constraints.maxHeight
        val rest = measurables.drop(1).map { it.measure(Constraints(maxHeight = height)) }
        val nameWidth = (constraints.maxWidth - rest.sumOf { it.width + gap }).coerceAtLeast(0)
        val name = measurables.first().measure(Constraints(maxWidth = nameWidth, maxHeight = height))
        return layout(constraints.maxWidth, height) {
            name.placeRelative(0, (height - name.height) / 2)
            var x = nameWidth + gap
            for (placeable in rest) {
                placeable.placeRelative(x, (height - placeable.height) / 2)
                x += placeable.width + gap
            }
        }
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        measurables.drop(1).sumOf { it.minIntrinsicWidth(height) + 8.dp.roundToPx() }

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        measurables.first().maxIntrinsicWidth(height) + measurables.drop(1).sumOf { it.maxIntrinsicWidth(height) + 8.dp.roundToPx() }

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) =
        measurables.maxOf { it.minIntrinsicHeight(Constraints.Infinity) }

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) =
        measurables.maxOf { it.maxIntrinsicHeight(Constraints.Infinity) }
}

/**
 * The account's name, `truncate`d as Chrome truncates: an ellipsis where it stops fitting, but
 * never in place of the first letter, which css-overflow-3 clips rather than ellipses — so a cell
 * too narrow for "W…" still shows "W…", cut at its edge, where Android alone would show "…".
 */
@Composable
private fun CardName(name: String, style: TextStyle) {
    val measurer = rememberTextMeasurer()
    val least = remember(name, style, measurer) {
        val first = BreakIterator.getCharacterInstance().run {
            setText(name)
            next().coerceAtLeast(0)
        }
        // Apart, as Android and Chrome both add the ellipsis: not kerned against the letter.
        measurer.measure(name.take(first), style, softWrap = false, maxLines = 1).size.width +
            measurer.measure("…", style, softWrap = false, maxLines = 1).size.width
    }
    BasicText(
        name,
        Modifier.clipToBounds().layout { measurable, constraints ->
            val room = constraints.maxWidth
            val placeable = measurable.measure(if (room < least) constraints.copy(minWidth = least, maxWidth = least) else constraints)
            layout(minOf(placeable.width, room), placeable.height) { placeable.placeRelative(0, 0) }
        },
        style = style,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        softWrap = false,
    )
}

/**
 * A flex row of items that all shrink (`flex-shrink: 1`, `min-width: auto`), centred across:
 * what does not fit is taken out of each in proportion to its natural width, never below its
 * longest word, and each wraps in what it keeps — "5-Hour / Session" beside "↻ 2h / 10m" in a
 * narrow grid cell. A Row would give each its whole width in turn. [between] puts the last item
 * at the far end (`justify-between`); otherwise they follow each other [gap] apart, and the row
 * is as wide as they are. Past even their longest words, they run over its end, as CSS's do.
 */
@Composable
private fun ShrinkRow(gap: Dp, between: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val policy = remember(gap, between) { ShrinkPolicy(gap, between) }
    Layout(content, modifier, policy)
}

private class ShrinkPolicy(private val gap: Dp, private val between: Boolean) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val gapPx = gap.toPx()
        val sizes = sizes(measurables, constraints.maxWidth, gapPx)
        // Edges rounded rather than widths, so the items and the gaps between them add up.
        val edges = sizes.runningFoldIndexed(0.0) { i, x, size -> x + size + if (i > 0) gapPx else 0f }.drop(1)
        val placeables = measurables.mapIndexed { i, measurable ->
            val start = if (i == 0) 0.0 else edges[i - 1] + gapPx
            measurable.measure(Constraints.fixedWidth((edges[i].roundToInt() - start.roundToInt()).coerceAtLeast(0)))
        }
        val natural = edges.lastOrNull()?.roundToInt() ?: 0
        val width = natural.coerceAtMost(constraints.maxWidth).coerceAtLeast(constraints.minWidth)
        val height = placeables.maxOfOrNull { it.height } ?: 0
        return layout(width, height) {
            placeables.forEachIndexed { i, placeable ->
                var x = if (i == 0) 0 else (edges[i - 1] + gapPx).roundToInt()
                // The last at the far end, unless the ones before it already reach past that.
                if (between && i > 0 && i == placeables.lastIndex) x = maxOf(x, width - placeable.width)
                placeable.placeRelative(x, (height - placeable.height) / 2)
            }
        }
    }

    private fun IntrinsicMeasureScope.gaps(count: Int) = (gap.toPx() * (count - 1).coerceAtLeast(0)).roundToInt()

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        measurables.sumOf { it.minIntrinsicWidth(height) } + gaps(measurables.size)

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        measurables.sumOf { it.maxIntrinsicWidth(height) } + gaps(measurables.size)

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) =
        maxIntrinsicHeight(measurables, width)

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int): Int {
        val sizes = sizes(measurables, width, gap.toPx())
        return measurables.indices.maxOfOrNull { measurables[it].maxIntrinsicHeight(sizes[it].roundToInt()) } ?: 0
    }

    /**
     * Flex shrinking: the overflow taken from each item in proportion to its natural width, any
     * item pushed below its longest word frozen there and the rest shared out again.
     */
    private fun sizes(measurables: List<IntrinsicMeasurable>, room: Int, gap: Float): List<Double> {
        val basis = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity).toDouble() }
        val gaps = gap.toDouble() * (measurables.size - 1).coerceAtLeast(0)
        if (room == Constraints.Infinity || basis.sum() + gaps <= room) return basis
        val floor = measurables.map { it.minIntrinsicWidth(Constraints.Infinity).toDouble() }
        val sizes = basis.toMutableList()
        val frozen = BooleanArray(basis.size)
        do {
            val free = room - gaps - basis.indices.sumOf { if (frozen[it]) sizes[it] else basis[it] }
            val share = basis.indices.filterNot { frozen[it] }.sumOf { basis[it] }
            var violated = false
            for (i in basis.indices) {
                if (frozen[i] || share == 0.0) continue
                sizes[i] = basis[i] + free * basis[i] / share
                if (sizes[i] < floor[i]) {
                    sizes[i] = floor[i]
                    frozen[i] = true
                    violated = true
                }
            }
        } while (violated)
        return sizes
    }
}

/**
 * Text wrapped as CSS wraps it (`overflow-wrap: normal`): at spaces only, a word longer than the
 * line alone on its line and running past the box, where Android would break the word. Lines are
 * filled greedily, as Chrome fills them.
 */
@Composable
private fun CssWrapText(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val laidOut = remember { mutableStateOf<TextLayoutResult?>(null) }
    val policy = remember(text, style, measurer) { CssWrapPolicy(text, style, measurer) { laidOut.value = it } }
    Layout(modifier.semantics { this.text = AnnotatedString(text) }.drawBehind { laidOut.value?.let { drawText(it) } }, policy)
}

private class CssWrapPolicy(
    private val text: String,
    private val style: TextStyle,
    private val measurer: TextMeasurer,
    private val onLayout: (TextLayoutResult) -> Unit,
) : MeasurePolicy {
    private fun line(s: String) = measurer.measure(s, style, softWrap = false, maxLines = 1)

    /** [text] with a break wherever CSS would put one in [room] pixels, laid out. */
    private fun wrapped(room: Int): TextLayoutResult {
        val out = StringBuilder()
        var current = ""
        for (word in text.split(' ')) {
            val longer = if (current.isEmpty()) word else "$current $word"
            if (current.isNotEmpty() && line(longer).getLineRight(0) > room) {
                out.append(current).append('\n')
                current = word
            } else {
                current = longer
            }
        }
        out.append(current)
        return measurer.measure(out.toString(), style, softWrap = false)
    }

    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val result = wrapped(constraints.maxWidth)
        onLayout(result)
        return layout(result.size.width.coerceIn(constraints.minWidth, constraints.maxWidth), result.size.height.coerceAtLeast(constraints.minHeight)) {}
    }

    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) =
        text.split(' ').maxOfOrNull { line(it).size.width } ?: 0

    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = line(text).size.width

    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = wrapped(width).size.height

    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = wrapped(width).size.height
}

/** `flex-1 h-2 rounded-full bg-border overflow-hidden`, filled to [pct] (at most all of it). */
@Composable
private fun BarTrack(pct: Int?, color: Rgba, modifier: Modifier) {
    val tokens = LocalPpmTokens.current
    Box(modifier.height(8.dp).clip(CircleShape).background(tokens.border.color)) {
        if (pct != null) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(pct.coerceIn(0, 100) / 100f).clip(CircleShape).background(color.color))
        }
    }
}

/** A Claude window as a usage bar (`AccountBucketRow`); nothing when the window is absent. */
@Composable
fun AccountBucketRow(label: String, bucket: LimitBucket?, now: Long, unknown: Boolean = false) {
    bucket ?: return
    // [unknown]: the window is over and the reading is stale, so no number is known for it: "—", not 0 % (ppm/125).
    AccountUsageBar(label, if (unknown) null else usagePercent(bucket.utilization), formatResetTime(bucket, now))
}

/** Tailwind's `shadow-sm` under a switch's track, and `shadow-lg` under its thumb (and a dialog). */
private val TrackShadow = listOf(
    ThemeShadow(0.0, 1.0, 3.0, 0.0, Rgba(0.0, 0.0, 0.0, 0.1)),
    ThemeShadow(0.0, 1.0, 2.0, -1.0, Rgba(0.0, 0.0, 0.0, 0.1)),
)
internal val ShadowLg = listOf(
    ThemeShadow(0.0, 10.0, 15.0, -3.0, Rgba(0.0, 0.0, 0.0, 0.1)),
    ThemeShadow(0.0, 4.0, 6.0, -4.0, Rgba(0.0, 0.0, 0.0, 0.1)),
)

/**
 * The web's Switch (Radix): a 36×20 track in the accent when on and the input colour when off,
 * inside a 2 px transparent border, and a 16 px thumb in the page colour that slides 16 px.
 * Half-faded while it cannot be used.
 */
@Composable
fun PpmSwitch(checked: Boolean, enabled: Boolean = true, onChange: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val track by animateColorAsState(
        if (checked) tokens.accent.color else tokens.border.color,
        tween(150, easing = FastOutSlowInEasing),
        label = "switch track",
    )
    val slide by animateDpAsState(if (checked) 16.dp else 0.dp, tween(150, easing = FastOutSlowInEasing), label = "switch thumb")
    Box(
        TrackShadow.fold(Modifier.size(36.dp, 20.dp).alpha(if (enabled) 1f else 0.5f) as Modifier) { m, s -> m.ppmShadow(s, CircleShape) }
            .clip(CircleShape)
            .background(track)
            .pointerHoverIcon(if (enabled) WebCursor.Pointer else WebCursor.NotAllowed)
            .ppmClickable(enabled = enabled, pressedColor = Color.Transparent, role = Role.Switch, onClick = onChange)
            .cssBorderInset(2.dp, 2.dp, 2.dp, 2.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            ShadowLg.fold(Modifier.offset(x = slide).size(16.dp) as Modifier) { m, s -> m.ppmShadow(s, CircleShape) }
                .clip(CircleShape)
                .background(tokens.bgSolid.color),
        )
    }
}

/**
 * `underline decoration-dotted underline-offset-2`: square dots as thick as a tenth of the text,
 * as long, with gaps as long, starting 2 px under the baseline.
 */
@Composable
private fun DottedUnderlineText(text: String, style: TextStyle, color: Color) {
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    BasicText(
        text,
        Modifier.drawBehind {
            val line = layout ?: return@drawBehind
            val thickness = (style.fontSize.value / 10f).sp.toPx()
            val dot = thickness.roundToInt().coerceAtLeast(1).toFloat()
            val top = (line.getLineBaseline(0) + 2.dp.toPx()).roundToInt().toFloat()
            var x = 0f
            val right = line.size.width.toFloat()
            while (x < right) {
                drawRect(color, Offset(x, top), Size(minOf(dot, right - x), thickness))
                x += 2 * dot
            }
        },
        style = style,
        onTextLayout = { layout = it },
        maxLines = 1,
        softWrap = false,
    )
}

/** Lays a box out [by] wider on each side than it draws its neighbours' room: `-mx-1` around `px-1`. */
private fun Modifier.offsetOutward(by: Dp): Modifier = this.then(
    Modifier.layout { measurable, constraints ->
        val extra = by.roundToPx()
        val placeable = measurable.measure(constraints)
        layout((placeable.width - 2 * extra).coerceAtLeast(0), placeable.height) { placeable.place(-extra, 0) }
    },
)
