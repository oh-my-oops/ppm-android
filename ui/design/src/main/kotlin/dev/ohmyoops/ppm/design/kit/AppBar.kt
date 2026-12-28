package dev.ohmyoops.ppm.design.kit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.LucideIcon
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.vector

/** Connection dot state rendered in the [AppBar] subline when present. */
enum class AppBarConnectionState {
    None,
    Connected,
    Reconnecting,
    Disconnected,
}

/** One trailing action button in [AppBar] (at most [KitSpec.APP_BAR_MAX_ACTIONS] = 2 are shown). */
data class AppBarAction(
    val icon: ImageVector,
    val label: String,
    val badgeDotColor: Color? = null,
    val tint: Color? = null,
    val enabled: Boolean = true,
    /** A red count on the button's corner (cards waiting on the user); 0 draws nothing. */
    val badgeCount: Int = 0,
    val onClick: () -> Unit,
    /** The count's colour when it is not the usual red. */
    val badgeColor: Color? = null,
    /** Drawn after the other actions and not counted against their limit (the PPM Assistant). */
    val pinned: Boolean = false,
) {
    constructor(
        icon: ProductIcon,
        label: String,
        badgeDotColor: Color? = null,
        tint: Color? = null,
        enabled: Boolean = true,
        badgeCount: Int = 0,
        onClick: () -> Unit,
        badgeColor: Color? = null,
        pinned: Boolean = false,
    ) : this(icon.vector, label, badgeDotColor, tint, enabled, badgeCount, onClick, badgeColor, pinned)

    constructor(
        icon: LucideIcon,
        label: String,
        badgeDotColor: Color? = null,
        tint: Color? = null,
        enabled: Boolean = true,
        badgeCount: Int = 0,
        onClick: () -> Unit,
        badgeColor: Color? = null,
        pinned: Boolean = false,
    ) : this(icon.vector, label, badgeDotColor, tint, enabled, badgeCount, onClick, badgeColor, pinned)
}

/**
 * Top app bar for phone screens and pushed pages (Foundation Section 1.1).
 *
 * - Root mode ([onBack] == null): 48 dp ☰ drawer button (with optional 9 dp attention dot),
 *   tappable title + subline that opens the tab switcher ([onTitleClick]), and up to 2 trailing
 *   48 dp action buttons.
 * - Pushed page mode ([onBack] != null): 48 dp Back arrow, static title (+ optional subline), and
 *   up to 2 trailing 48 dp action buttons.
 */
@Composable
fun AppBar(
    title: String,
    modifier: Modifier = Modifier,
    subline: String? = null,
    sublineMono: Boolean = false,
    connectionState: AppBarConnectionState = AppBarConnectionState.None,
    hasUnreadAttention: Boolean = false,
    drawerDotColor: Color? = null,
    onDrawerClick: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    actions: List<AppBarAction> = emptyList(),
    statusBarsPadding: Boolean = false,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
) {
    val tokens = LocalPpmTokens.current
    val slotShape = RoundedCornerShape(12.dp)
    val titleShape = RoundedCornerShape(10.dp)
    val dotColor = drawerDotColor ?: if (hasUnreadAttention) tokens.error.color else null

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(tokens.panel2.color)
            .then(if (statusBarsPadding) Modifier.windowInsetsPadding(WindowInsets.statusBars) else Modifier)
            .cssBorder(tokens.border.color, width = 1.dp, sides = CssSides.Bottom),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(KitSpec.AppBarHeight)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            // Leading slot: Back button (pushed page) or ☰ menu button (root)
            if (onBack != null) {
                Box(
                    modifier = Modifier
                        .size(KitSpec.AppBarSlotSize)
                        .clip(slotShape)
                        .ppmClickable(
                            shape = slotShape,
                            hoverColor = tokens.surfaceHover.color,
                            onClickLabel = "Back",
                            onClick = onBack,
                        )
                        .semantics { contentDescription = "Back" },
                    contentAlignment = Alignment.Center,
                ) {
                    PpmIcon(
                        icon = ProductIcon.ArrowLeft,
                        size = KitSpec.AppBarIconSize,
                        tint = tokens.text.color,
                    )
                }
            } else if (onDrawerClick != null) {
                Box(
                    modifier = Modifier
                        .size(KitSpec.AppBarSlotSize)
                        .clip(slotShape)
                        .ppmClickable(
                            shape = slotShape,
                            hoverColor = tokens.surfaceHover.color,
                            onClickLabel = "Open navigation drawer",
                            onClick = onDrawerClick,
                        )
                        .semantics { contentDescription = "Open navigation drawer" },
                    contentAlignment = Alignment.Center,
                ) {
                    PpmIcon(
                        icon = ProductIcon.Menu,
                        size = KitSpec.AppBarIconSize,
                        tint = tokens.text.color,
                    )
                    if (dotColor != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = (-10).dp, y = 11.dp)
                                .size(KitSpec.AppBarBadgeDotSize)
                                .background(dotColor, CircleShape)
                                .cssBorder(tokens.panel2.color, CircleShape, width = 2.dp),
                        )
                    }
                }
            }

            // Center title area
            val titleModifier = Modifier
                .weight(1f)
                .minTouchTarget(minHeight = KitSpec.MinTouchTarget)
                .clip(titleShape)
                .then(
                    if (onTitleClick != null) {
                        Modifier.ppmClickable(
                            shape = titleShape,
                            hoverColor = tokens.surfaceHover.color,
                            onClickLabel = "Switch open tab",
                            onClick = onTitleClick,
                        )
                    } else {
                        Modifier
                    },
                )
                .padding(horizontal = 8.dp, vertical = 4.dp)

            Column(
                modifier = titleModifier,
                verticalArrangement = Arrangement.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    BasicText(
                        text = title,
                        style = ppmText(15f, FontWeight.SemiBold, lineHeight = 19f).copy(color = tokens.text.color),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (onTitleClick != null) {
                        PpmIcon(
                            icon = ProductIcon.ChevronDown,
                            size = 14.dp,
                            tint = tokens.text3.color,
                        )
                    }
                }
                if (!subline.isNullOrEmpty() || connectionState != AppBarConnectionState.None) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        val connColor = when (connectionState) {
                            AppBarConnectionState.None -> null
                            AppBarConnectionState.Connected -> tokens.success.color
                            AppBarConnectionState.Reconnecting -> tokens.warning.color
                            AppBarConnectionState.Disconnected -> tokens.error.color
                        }
                        if (connColor != null) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .background(connColor, CircleShape),
                            )
                        }
                        if (!subline.isNullOrEmpty()) {
                            BasicText(
                                text = subline,
                                style = ppmText(
                                    size = 12f,
                                    weight = FontWeight.Normal,
                                    kind = if (sublineMono) FontKind.MONO else FontKind.SANS,
                                    lineHeight = 15f,
                                ).copy(color = tokens.text2.color),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // Trailing action slots (capped at 2 per Requirement 2.1 & Foundation Section 1.1)
            for (action in actions.filterNot { it.pinned }.take(KitSpec.APP_BAR_MAX_ACTIONS) + actions.filter { it.pinned }) {
                Box(
                    modifier = Modifier
                        .size(KitSpec.AppBarSlotSize)
                        .clip(slotShape)
                        .ppmClickable(
                            enabled = action.enabled,
                            shape = slotShape,
                            hoverColor = tokens.surfaceHover.color,
                            onClickLabel = action.label,
                            onClick = action.onClick,
                        )
                        .semantics { contentDescription = action.label },
                    contentAlignment = Alignment.Center,
                ) {
                    val iconTint = when {
                        !action.enabled -> tokens.text3.opacity(0.45).color
                        action.tint != null -> action.tint
                        else -> tokens.text.color
                    }
                    PpmIcon(
                        vector = action.icon,
                        size = KitSpec.AppBarIconSize,
                        tint = iconTint,
                    )
                    if (action.badgeDotColor != null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = (-12).dp, y = 12.dp)
                                .size(KitSpec.AppBarSlotDotSize)
                                .background(action.badgeDotColor, CircleShape)
                                .cssBorder(tokens.panel2.color, CircleShape, width = 2.dp),
                        )
                    }
                    if (action.badgeCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = (-4).dp, y = 4.dp)
                                .defaultMinSize(minWidth = 18.dp, minHeight = 18.dp)
                                .background(action.badgeColor ?: tokens.error.color, RoundedCornerShape(999.dp))
                                .padding(horizontal = 5.dp)
                                .testTag("app-bar-action-badge")
                                // The button's own label already says "· N waiting". After the tag:
                                // a semantics modifier placed inside this one would be cleared too.
                                .clearAndSetSemantics { },
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                appBarBadgeText(action.badgeCount),
                                style = ppmText(10.5f, FontWeight.SemiBold).copy(color = Color.White),
                            )
                        }
                    }
                }
            }

            if (trailingContent != null) {
                trailingContent()
            }
        }
    }
}

/** The text on an [AppBarAction]'s count badge: the number, or "99+" past 99. */
fun appBarBadgeText(count: Int): String = if (count > 99) "99+" else count.toString()
