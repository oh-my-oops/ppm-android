package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.ohmyoops.ppm.app.ui.phone.settings.PhonePillButton
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.runningChats
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.kit.Sheet
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.RunningChat
import dev.ohmyoops.ppm.state.AccountHold
import dev.ohmyoops.ppm.state.accountHoldText
import dev.ohmyoops.ppm.state.accountPriorityInputError
import dev.ohmyoops.ppm.state.accountPrioritySummary
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val RUNNING_CHATS_POLL_MS = 20_000L

fun runningChatsKey(provider: String, accountId: String): String = "$provider:$accountId"

/** The chats running on each account, re-read while the screen shows. A failed read keeps the last list. */
@Composable
internal fun rememberRunningChats(api: ApiClient?): Map<String, List<RunningChat>> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val chats by produceState(emptyMap<String, List<RunningChat>>(), api, lifecycle) {
        if (api == null) return@produceState
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                try {
                    value = api.runningChats().groupBy { runningChatsKey(it.provider, it.accountId) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
                delay(RUNNING_CHATS_POLL_MS)
            }
        }
    }
    return chats
}

@Composable
internal fun AccountHoldLine(accountId: String, hold: AccountHold) {
    val tokens = LocalPpmTokens.current
    BasicText(
        accountHoldText(hold, ZoneId.systemDefault()),
        modifier = Modifier.testTag("account-hold-$accountId"),
        style = ppmText(12f).copy(color = tokens.warning.color),
    )
}

/** What the web says under a Codex account: why it is held back from credits, then its credit and spend lines. */
@Composable
internal fun CodexCreditBlock(accountId: String, hold: String?, lines: List<String>) {
    if (hold == null && lines.isEmpty()) return
    val tokens = LocalPpmTokens.current
    Column(Modifier.testTag("codex-credit-$accountId")) {
        hold?.let { BasicText(it, style = ppmText(12f).copy(color = tokens.error.color)) }
        lines.forEach { BasicText(it, style = ppmText(12f).copy(color = tokens.text2.color)) }
    }
}

@Composable
internal fun AccountPriorityRow(accountId: String, priority: Int, onEdit: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val color = if (priority == 0) tokens.text3.color else tokens.text.color
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.ListOrdered, 14.dp, color)
        BasicText(
            accountPrioritySummary(priority),
            modifier = Modifier.weight(1f).testTag("account-priority-$accountId"),
            style = ppmText(12f).copy(color = color),
        )
        PhonePillButton(
            label = if (priority == 0) "Set priority" else "Edit",
            onClick = onEdit,
            modifier = Modifier.heightIn(min = 36.dp).testTag("account-priority-edit-$accountId"),
        )
    }
}

@Composable
internal fun AccountPrioritySheet(
    name: String,
    current: Int,
    onSave: suspend (Int) -> Unit,
    onCancel: () -> Unit,
    forceBottomSheet: Boolean,
) {
    val tokens = LocalPpmTokens.current
    val scope = rememberCoroutineScope()
    var raw by remember { mutableStateOf(current.toString()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val inputError = accountPriorityInputError(raw)
    val next = raw.trim().toIntOrNull()
    val canSave = !saving && inputError.isEmpty() && next != null && next != current

    val dismiss = { if (!saving) onCancel() }
    SheetWindow(forceBottomSheet, dismiss) { Sheet(
        title = "Account priority",
        onDismiss = dismiss,
        forceBottomSheet = forceBottomSheet,
        modifier = Modifier.testTag("account-priority-sheet"),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(
                "Chats use the account with the highest priority that still has room. When it is full they move on to " +
                    "the next one by themselves. Accounts with the same priority follow the rotation strategy.",
                style = ppmText(12f).copy(color = tokens.text3.color),
            )
            BasicText(
                "Priority for $name (0 is the default, higher goes first)",
                style = ppmText(12f).copy(color = tokens.text.color),
            )
            SettingsTextInput(
                value = raw,
                onValueChange = {
                    raw = it
                    error = null
                },
                placeholder = "0",
                keyboardType = KeyboardType.Number,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).testTag("account-priority-input"),
            )
            (inputError.ifEmpty { null } ?: error)?.let {
                BasicText(it, style = ppmText(12f).copy(color = tokens.error.color))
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
                        if (next == null) return@PhonePillButton
                        saving = true
                        error = null
                        scope.launch {
                            try {
                                onSave(next)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.message?.takeIf { it.isNotBlank() } ?: "Could not save the priority"
                                saving = false
                            }
                        }
                    },
                    // The pill itself says nothing about being disabled, so a screen reader is told here.
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("account-priority-save")
                        .semantics(mergeDescendants = true) { if (!canSave) disabled() },
                )
            }
        }
    } }
}

/** The bottom sheet of a phone screen; on a tablet the same sheet in a window of its own, over the settings. */
@Composable
private fun SheetWindow(bottomSheet: Boolean, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    if (bottomSheet) {
        content()
    } else {
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false), content = content)
    }
}

/** "N chats running" on an account card; opens the list. Draws nothing when the account runs none. */
@Composable
internal fun RunningChatsChip(accountId: String, accountName: String, chats: List<RunningChat>, onClick: () -> Unit) {
    if (chats.isEmpty()) return
    val tokens = LocalPpmTokens.current
    val count = chats.size
    val label = if (count == 1) "1 chat running on $accountName" else "$count chats running on $accountName"
    Row(
        Modifier
            .heightIn(min = 36.dp)
            .testTag("account-chats-chip-$accountId")
            .ppmClickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = label }
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(ProductIcon.MessageSquare, 14.dp, tokens.accent.color)
        BasicText("$count running", style = ppmText(12f).copy(color = tokens.accent.color))
    }
}

/** Belongs at the root of the screen, not inside a card: a sheet fills what holds it. */
@Composable
internal fun RunningChatsSheet(
    accountName: String,
    chats: List<RunningChat>,
    onOpen: (RunningChat) -> Unit,
    onDismiss: () -> Unit,
    forceBottomSheet: Boolean,
) {
    val tokens = LocalPpmTokens.current
    SheetWindow(forceBottomSheet, onDismiss) { Sheet(
        title = "Running on $accountName · ${chats.size}",
        onDismiss = onDismiss,
        forceBottomSheet = forceBottomSheet,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            chats.forEach { chat ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("account-running-chat-${chat.sessionId}")
                        .ppmClickable(role = Role.Button) { onOpen(chat) }
                        .padding(vertical = 8.dp),
                ) {
                    BasicText(
                        chat.title?.takeIf { it.isNotBlank() } ?: chat.sessionId.take(8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = ppmText(14f, FontWeight.Medium).copy(color = tokens.text.color),
                    )
                    BasicText(chat.project, style = ppmText(12f).copy(color = tokens.text3.color))
                }
            }
        }
    } }
}
