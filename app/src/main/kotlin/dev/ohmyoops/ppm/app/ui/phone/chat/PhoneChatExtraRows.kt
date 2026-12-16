package dev.ohmyoops.ppm.app.ui.phone.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.ui.ChatMoreExtras
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.kit.Sheet

/**
 * The phone's View, Bookmarks and Export as Markdown, as the web's ··· menu shows them on a phone,
 * grouped under Session info's own actions. View cycles in place, as the menu row does.
 */
@Composable
internal fun PhoneChatExtraRows(extras: ChatMoreExtras, onOpenBookmarks: () -> Unit, onDismiss: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tokens.panel.color)
            .cssBorder(tokens.border.color, shape),
    ) {
        SessionInfoActionRow(
            icon = ProductIcon.Eye,
            label = "View",
            hint = extras.viewMode.label + " · Ctrl+O",
            testTag = "phone-more-view-mode",
            onClick = extras.onCycleView,
        )
        extras.bookmarks?.let { bookmarks ->
            SessionInfoActionRow(
                icon = ProductIcon.Bookmark,
                label = "Bookmarks",
                showTopBorder = true,
                hint = bookmarks.count.takeIf { it > 0 }?.toString(),
                testTag = "phone-more-bookmarks",
                onClick = onOpenBookmarks,
            )
        }
        extras.onFind?.let { find ->
            SessionInfoActionRow(
                icon = ProductIcon.Search,
                label = "Find in chat",
                showTopBorder = true,
                testTag = "phone-more-find-in-chat",
                onClick = {
                    onDismiss()
                    find()
                },
            )
        }
        extras.onExport?.let { export ->
            SessionInfoActionRow(
                icon = ProductIcon.Download,
                label = "Export as Markdown",
                showTopBorder = true,
                testTag = "phone-more-export-markdown",
                onClick = {
                    onDismiss()
                    export()
                },
            )
        }
        extras.onLearnFromTurn?.let { learn ->
            SessionInfoActionRow(
                icon = ProductIcon.Lightbulb,
                label = "Learn from this turn",
                showTopBorder = true,
                testTag = "phone-more-learn-from-turn",
                onClick = {
                    onDismiss()
                    learn()
                },
            )
        }
        extras.org?.let { org ->
            val show = org.onShowAgent
            if (org.agentTitle != null && show != null) {
                SessionInfoActionRow(
                    icon = ProductIcon.Users,
                    label = org.agentTitle,
                    showTopBorder = true,
                    hint = "Agent",
                    testTag = "phone-more-org-agent",
                    onClick = {
                        onDismiss()
                        show()
                    },
                )
            }
            org.onTurnIntoAgent?.let { turn ->
                SessionInfoActionRow(
                    icon = ProductIcon.UserPlus,
                    label = "Turn into agent",
                    showTopBorder = true,
                    testTag = "phone-more-org-turn-into-agent",
                    onClick = {
                        onDismiss()
                        turn()
                    },
                )
            }
        }
    }
}

/** Bookmarks in place of Session info: Back returns to it, a tap on a turn closes both. */
@Composable
internal fun PhoneBookmarksSheet(bookmarks: ChatMoreExtras.Bookmarks, onBack: () -> Unit, onDismiss: () -> Unit) {
    Sheet(title = "Bookmarks", onDismiss = onDismiss, onBack = onBack, forceBottomSheet = true) {
        bookmarks.content(onBack, onDismiss, false)
    }
}
