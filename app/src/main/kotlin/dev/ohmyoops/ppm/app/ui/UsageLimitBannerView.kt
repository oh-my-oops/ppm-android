package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.design.ClampedText
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.webTitle
import dev.ohmyoops.ppm.protocol.UsageInfo
import dev.ohmyoops.ppm.state.SwitchAccount
import dev.ohmyoops.ppm.state.UsageLimitBanner
import dev.ohmyoops.ppm.state.resolveFooterUsage
import kotlinx.coroutines.launch

/**
 * "You've used 76% of your weekly limit · resets Wed 12:00 PM" over the composer, from 75% of any window
 * (ppm/152, `usage-limit-banner.tsx`). View usage opens the accounts' usage; when another account still has
 * room, one button moves the chat there. × hides it until that window resets, on this device.
 *
 * [onSwitchAccount] is null where the chat cannot change account right now (first send pending, Antigravity).
 */
@Composable
fun UsageLimitBannerHost(
    model: AppModel,
    usageInfo: UsageInfo?,
    providerId: String?,
    pickedAccountId: String?,
    onViewUsage: () -> Unit,
    onSwitchAccount: (suspend (String, String?) -> String?)?,
) {
    if (usageInfo == null || providerId == "antigravity") return
    val now = LocalResetClock.current()
    val accountId = usageInfo.activeAccountId
    val keyOf = { key: UsageLimitBanner.Key -> UsageLimitBanner.dismissKey(providerId, accountId, key) }
    val list = UsageLimitBanner.windows(resolveFooterUsage(providerId, usageInfo, pickedAccountId, now = now))
    val shown = UsageLimitBanner.bannerWindow(list, model.chatPrefs.usageBannerDismissed, keyOf)
    val canSwitch = onSwitchAccount != null
    // Accounts are read only while the banner is up: the footer's menu reads them on its own.
    val switcher = rememberSwitchAccounts(model, providerId, enabled = canSwitch && shown != null)
    if (shown == null) return
    val room = if (canSwitch) UsageLimitBanner.accountWithRoom(switcher.accounts, accountId) else null
    val scope = rememberCoroutineScope()
    var switching by remember { mutableStateOf(false) }
    UsageLimitBannerRow(
        window = shown,
        now = now,
        room = room,
        switching = switching,
        onSwitch = { acc ->
            switching = true
            scope.launch {
                try {
                    if (onSwitchAccount?.invoke(acc.id, acc.label) == null) switcher.reload()
                } finally {
                    switching = false
                }
            }
        },
        onViewUsage = onViewUsage,
        onDismiss = { model.chatPrefs.dismissUsageBanner(keyOf(shown.key), UsageLimitBanner.periodOf(shown)) },
    )
}

/** The banner's row, without the reads behind it. */
@Composable
fun UsageLimitBannerRow(
    window: UsageLimitBanner.Window,
    now: Long,
    room: SwitchAccount?,
    switching: Boolean,
    onSwitch: (SwitchAccount) -> Unit,
    onViewUsage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val full = window.pct >= 100
    val tone = if (full) tokens.error else tokens.warning
    val (used, resets) = UsageLimitBanner.text(window, now)
    Row(
        Modifier
            .fillMaxWidth()
            .background(tone.opacity(0.1).color)
            .cssBorder(tone.opacity(0.3).color, sides = CssSides.Bottom)
            .padding(horizontal = if (mobile) 8.dp else 12.dp, vertical = if (mobile) 4.dp else 6.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag("usage-banner-${window.key.wire}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.AlertTriangle, 14.dp, tone.color)
        val text = buildAnnotatedString {
            withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.Medium)) { append(used) }
            if (resets != null) withStyle(SpanStyle(color = tokens.text2.color)) { append(" · $resets") }
        }
        ClampedText(
            text,
            ppmText(12f, lineHeight = 16f),
            maxLines = if (mobile) 2 else Int.MAX_VALUE,
            modifier = Modifier.weight(1f).testTag("usage-banner-text"),
        )
        if (room != null) {
            BannerButton(
                label = if (mobile) "Switch" else "Switch to ${room.label}",
                title = "Move this chat to ${room.label}",
                enabled = !switching,
                tag = "usage-banner-switch",
            ) { onSwitch(room) }
        }
        BannerButton(label = "View usage", title = null, enabled = true, tag = "usage-banner-view", onClick = onViewUsage)
        val shape = RoundedCornerShape(4.dp)
        Box(
            Modifier
                .size(if (mobile) 32.dp else 24.dp)
                .clip(shape)
                .ppmClickable(shape = shape, onClickLabel = "Hide until this limit resets", onClick = onDismiss)
                .webTitle("Hide until this limit resets")
                .testTag("usage-banner-dismiss"),
            contentAlignment = Alignment.Center,
        ) {
            PpmIcon(ProductIcon.X, 14.dp, tokens.text3.color)
        }
    }
}

@Composable
private fun BannerButton(label: String, title: String?, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    var m = Modifier
        .height(24.dp)
        .alpha(if (enabled) 1f else 0.5f)
        .clip(shape)
        .cssBorder(tokens.border.color, shape)
        .ppmClickable(enabled = enabled, shape = shape, onClickLabel = title ?: label, onClick = onClick)
        .padding(horizontal = 8.dp)
        .testTag(tag)
    if (title != null) m = m.webTitle(title)
    Box(m, contentAlignment = Alignment.Center) {
        BasicText(label, style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text.color), maxLines = 1)
    }
}
