package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.SettingsInstallProgress
import dev.ohmyoops.ppm.client.settingsInstallProgress
import dev.ohmyoops.ppm.client.undoSettingChange
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.TruncatedText
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What the settings card asks of the server: Undo of one change, and a background install's progress. */
interface SettingsToolActions {
    suspend fun undo(changeId: Long)

    suspend fun installProgress(component: String): SettingsInstallProgress?
}

/** [SettingsToolActions] on the open server. Equal for the same client. */
data class ServerSettingsToolActions(private val api: ApiClient) : SettingsToolActions {
    override suspend fun undo(changeId: Long) = api.undoSettingChange(changeId)

    override suspend fun installProgress(component: String) = api.settingsInstallProgress(component)
}

/** Where the card has none, it offers no Undo and no progress. */
val LocalSettingsToolActions = staticCompositionLocalOf<SettingsToolActions?> { null }

private const val INSTALL_POLL_MS = 1500L

private fun mb(bytes: Long) = "${Math.round(bytes / 1_000_000.0)} MB"

/**
 * The transcript card for the PPM Assistant's settings tools (`settings-tool-card.tsx`): each
 * setting it changed as before → after, how it was allowed (Full mode with no card, or a card the
 * user allowed), and an Undo per change — the user's own press, so no card; a value changed since
 * is left as it is and the reason is shown. A background install shows its progress here.
 */
@Composable
internal fun SettingsToolCard(call: SettingsToolCall, toolUseId: String?, output: String?, isError: Boolean, done: Boolean, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val actions = LocalSettingsToolActions.current
    val scope = rememberCoroutineScope()
    val result = remember(output, isError) { if (isError) null else settingsToolResult(output) }
    val undone = remember { mutableStateMapOf<Long, Boolean>() }
    var busy by remember { mutableStateOf<Long?>(null) }
    var undoError by remember { mutableStateOf<String?>(null) }
    val how = settingsApprovalLabel(result?.approval)
    val writes = call.tool == "settings_set" || call.tool == "settings_undo" || call.tool == "settings_install"
    // A read's answer is for the AI; a write's card says what happened, in a person's words.
    val message = remember(output, isError, result) { if (output == null || (!writes && !isError)) null else settingsToolMessage(output, isError, result) }
    val declined = message?.startsWith("Not changed:") == true
    val shape = RoundedCornerShape(11.dp)
    val green = result?.outcome == "changed" || result?.outcome == "undone"
    Column(
        modifier
            .fillMaxWidth()
            .testTag("settings-tool-card-" + call.tool)
            .clip(shape)
            .background(tokens.panel.color)
            .cssBorder(tokens.border.color, shape),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = if (mobile) 44.dp else 0.dp).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val tint = if (green) tokens.success else tokens.accent
            ToolChip(ToolChipStyle(ProductIcon.Settings2, tint.opacity(0.15), tint))
            TruncatedText(
                buildAnnotatedString {
                    append(settingsToolTitle(call, result))
                    // On a wider screen how it was allowed follows the title; a phone puts it below.
                    if (how != null && !mobile) withStyle(SpanStyle(color = tokens.text3.color, fontWeight = FontWeight.Normal)) { append(" · $how") }
                },
                ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text.color),
                Modifier.weight(1f).testTag("settings-tool-title"),
            )
            StatusIcon(if (isError) Status.FAILED else if (done) Status.DONE else Status.RUNNING)
        }
        if (how != null && mobile) {
            BasicText(how, Modifier.padding(start = 10.dp, end = 10.dp, bottom = 4.dp), style = ppmText(12f).copy(color = tokens.text3.color))
        }
        val line = ppmText(12f, lineHeight = 16f)
        if (result != null && result.changes.isNotEmpty() && call.tool != "settings_install") {
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            result.changes.forEachIndexed { i, c ->
                if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.opacity(0.6).color))
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp).testTag("setting-change-${c.changeId}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        BasicText(c.label, style = line.copy(color = tokens.text2.color))
                        BasicText(
                            buildAnnotatedString {
                                withStyle(SpanStyle(color = tokens.text3.color, textDecoration = TextDecoration.LineThrough)) { append(c.before.orEmpty()) }
                                withStyle(SpanStyle(color = tokens.text3.color)) { append(" → ") }
                                withStyle(SpanStyle(color = tokens.text.color, fontWeight = FontWeight.SemiBold)) { append(c.after.orEmpty()) }
                            },
                            style = line,
                        )
                    }
                    if (call.tool == "settings_set" && actions != null) {
                        if (undone[c.changeId] == true) {
                            BasicText("Undone", style = line.copy(color = tokens.text3.color))
                        } else {
                            UndoChip(busy == c.changeId, enabled = busy == null, tag = "undo-change-${c.changeId}") {
                                busy = c.changeId
                                undoError = null
                                scope.launch {
                                    try {
                                        actions.undo(c.changeId)
                                        undone[c.changeId] = true
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        undoError = "Not undone: " + (e.message ?: e.toString())
                                    } finally {
                                        busy = null
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        undoError?.let { err ->
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            BasicText(err, Modifier.padding(horizontal = 10.dp, vertical = 6.dp).testTag("settings-undo-error"), style = line.copy(color = tokens.error.color))
        }
        val installing = result?.installComponent
        if (result?.outcome == "installing" && installing != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) { InstallProgressView(installing, actions) }
        }
        if (message != null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
            BasicText(
                message,
                Modifier.padding(horizontal = 10.dp, vertical = 6.dp).testTag("settings-tool-message"),
                style = line.copy(color = (if (isError && !declined) tokens.error else tokens.text2).color),
            )
        }
    }
}

/** Undo on a change: a button with text, 28 dp, 26 on a phone. */
@Composable
private fun UndoChip(running: Boolean, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(999.dp)
    Row(
        Modifier
            .height(if (mobile) 26.dp else 28.dp)
            .testTag(tag)
            .ppmClickable(enabled = enabled, shape = shape, onClickLabel = "Undo", onClick = onClick)
            .cssBorder(tokens.border.color, shape)
            .alpha(if (enabled) 1f else 0.5f)
            .padding(horizontal = if (mobile) 5.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PpmIcon(if (running) ProductIcon.Loader2 else ProductIcon.Undo2, 12.dp, tokens.text.color, Modifier.size(12.dp), spinning = running)
        BasicText("Undo", style = ppmText(11.5f, FontWeight.Medium).copy(color = tokens.text.color), maxLines = 1)
    }
}

/** `InstallProgress`: polls the installer's own status route until the job ends. */
@Composable
private fun InstallProgressView(component: String, actions: SettingsToolActions?) {
    val tokens = LocalPpmTokens.current
    var progress by remember(component) { mutableStateOf<SettingsInstallProgress?>(null) }
    var failed by remember(component) { mutableStateOf(actions == null) }
    var unknown by remember(component) { mutableStateOf(false) }
    LaunchedEffect(component, actions) {
        if (actions == null) return@LaunchedEffect
        while (true) {
            val next = try {
                actions.installProgress(component)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed = true
                return@LaunchedEffect
            }
            if (next == null) {
                unknown = true
                return@LaunchedEffect
            }
            progress = next
            if (next.idle) return@LaunchedEffect
            delay(INSTALL_POLL_MS)
        }
    }
    val line = ppmText(12f, lineHeight = 16f)
    val p = progress
    when {
        failed || unknown -> BasicText("Progress is not available here; Settings shows it.", style = line.copy(color = tokens.text3.color))
        p == null -> BasicText("Reading progress…", style = line.copy(color = tokens.text3.color))
        p.error != null -> BasicText("The install stopped: ${p.error}", Modifier.testTag("install-state-error"), style = line.copy(color = tokens.error.color))
        p.idle -> BasicText(
            if (p.installed) "Installed." else "Not installed.",
            Modifier.testTag(if (p.installed) "install-state-done" else "install-state-idle"),
            style = line.copy(color = (if (p.installed) tokens.success else tokens.text3).color),
        )
        else -> Column(Modifier.fillMaxWidth().testTag("install-state-running"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText(
                buildAnnotatedString {
                    p.phase?.let { append("$it · ") }
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(mb(p.receivedBytes)) }
                    if (p.totalBytes > 0) append(" of ${mb(p.totalBytes)}")
                },
                style = line.copy(color = tokens.text.color),
            )
            val pct = if (p.totalBytes > 0) (p.receivedBytes.toFloat() / p.totalBytes).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp)).background(tokens.border.color)) {
                Box(Modifier.fillMaxWidth(pct).height(6.dp).background(tokens.accent.color))
            }
            BasicText("You can close this; Telegram and Settings follow it too.", style = line.copy(color = tokens.text3.color))
        }
    }
}
