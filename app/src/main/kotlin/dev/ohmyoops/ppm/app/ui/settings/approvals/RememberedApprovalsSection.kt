package dev.ohmyoops.ppm.app.ui.settings.approvals

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.SettingsToggleRow
import dev.ohmyoops.ppm.chat.REMEMBER_SUGGEST_AFTER
import dev.ohmyoops.ppm.client.rememberedApprovals
import dev.ohmyoops.ppm.client.removeRememberedApproval
import dev.ohmyoops.ppm.client.setHardLimitsInBypass
import dev.ohmyoops.ppm.client.setRememberedApprovalsEnabled
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.RememberedApprovalRule
import dev.ohmyoops.ppm.protocol.RememberedApprovalsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val VIA = mapOf("chat" to "in the chat", "assistant_card" to "on the Assistant's card", "telegram" to "on Telegram")

private val DAY_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.ENGLISH)

internal fun ruleDayTime(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String = DAY_TIME.format(Instant.ofEpochMilli(ms).atZone(zone))

/** "Used 4 times, last 14 Nov, 10:02" or "Not used yet" (`ruleUseLine`). */
internal fun ruleUseLine(rule: RememberedApprovalRule, zone: ZoneId = ZoneId.systemDefault()): String {
    val last = rule.lastUsedAt
    if (rule.useCount == 0 || last == null) return "Not used yet"
    return "Used ${rule.useCount} time" + (if (rule.useCount == 1) "" else "s") + ", last " + ruleDayTime(last, zone)
}

/**
 * Settings → Approvals (`RememberedApprovalsSection`): the kinds of request the user chose to have
 * approved without a card, and the one switch for the whole feature. A rule is made only by
 * pressing "Allow & remember" on a card; here it can only be read and removed. Turning the feature
 * off keeps the rules but stops every one of them and takes the button off every card.
 */
@Composable
fun RememberedApprovalsSection(model: AppModel) {
    val api = model.api ?: return
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val scope = rememberCoroutineScope()
    var state by remember(api) { mutableStateOf<RememberedApprovalsState?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loads by remember { mutableIntStateOf(0) }

    LaunchedEffect(api, loads) {
        try {
            state = api.rememberedApprovals()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }
    // A rule made on another screen (a card in a chat, Telegram) shows up here at once.
    val events = model.events
    DisposableEffect(events) {
        val off = events?.onApprovalRulesChanged { loads++ }
        onDispose { off?.invoke() }
    }

    fun run(action: suspend () -> Unit) {
        busy = true
        scope.launch {
            try {
                action()
                state = api.rememberedApprovals()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.toString()
            } finally {
                busy = false
            }
        }
    }

    val current = state
    val note = ppmText(12f, lineHeight = 18f).copy(color = tokens.text3.color)
    Column(Modifier.fillMaxWidth().testTag("remembered-approvals-section"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        BasicText(
            "Press “Allow & remember” on an approval card and PPM approves that kind of request by itself from then on, in that " +
                "project only, with one line in the chat saying so. After you allow the same kind $REMEMBER_SUGGEST_AFTER times, the " +
                "card suggests it. Pushes, deploys, deletions, database changes, the vault and anything that leaves the machine are " +
                "never remembered, and no AI can make or change a rule.",
            style = note,
        )
        val box = RoundedCornerShape(8.dp)
        Box(Modifier.fillMaxWidth().cssBorder(tokens.border.color, box).padding(horizontal = 16.dp, vertical = 10.dp)) {
            Box(Modifier.alpha(if (busy || current == null) 0.6f else 1f)) {
                SettingsToggleRow(
                    title = "Allow & remember",
                    subtitle = if (current?.enabled == true) {
                        "On: cards offer it, and the rules below approve requests by themselves."
                    } else {
                        "Off: every request asks, and no card offers to remember. The rules below are kept."
                    },
                    checked = current?.enabled ?: false,
                    onCheckedChange = { on -> if (!busy && current != null) run { api.setRememberedApprovalsEnabled(on) } },
                    testTag = "remembered-approvals-switch",
                )
            }
        }
        // Smart's hard limits in Bypass (b3d65e4e6); a server without them sends no such field, and the switch stays away.
        val inBypass = current?.hardLimitsInBypass
        if (inBypass != null) {
            Box(Modifier.fillMaxWidth().cssBorder(tokens.border.color, box).padding(horizontal = 16.dp, vertical = 10.dp).testTag("hard-limits-in-bypass")) {
                Box(Modifier.alpha(if (busy) 0.6f else 1f)) {
                    SettingsToggleRow(
                        title = "Always-ask limits also in Bypass",
                        subtitle = if (inBypass) {
                            "On: in Bypass, messages to other people, production, hard-to-undo deletes, money, secrets and permission changes still ask. " +
                                "Applies to a chat from its next start."
                        } else {
                            "Off: Bypass runs every tool with no card. The limits still ask in Smart and Ask."
                        },
                        checked = inBypass,
                        onCheckedChange = { on -> if (!busy) run { api.setHardLimitsInBypass(on) } },
                        testTag = "hard-limits-in-bypass-switch",
                    )
                }
            }
        }
        error?.let { BasicText(it, Modifier.testTag("remembered-approvals-error"), style = ppmText(13f).copy(color = tokens.error.color)) }
        if (current != null && current.rules.isEmpty()) {
            BasicText(
                "No rules yet. They appear here when you press “Allow & remember” on a card.",
                Modifier.testTag("remembered-approvals-empty"),
                style = ppmText(13f).copy(color = tokens.text3.color),
            )
        }
        val byProject = current?.rules.orEmpty().groupBy { it.projectName }
        for ((project, rules) in byProject) {
            Column(Modifier.fillMaxWidth().cssBorder(tokens.border.color, box)) {
                BasicText(
                    project.uppercase(),
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = ppmText(12f, FontWeight.SemiBold).copy(color = tokens.text3.color),
                )
                for (rule in rules) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(tokens.border.color))
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("approval-rule-" + rule.id),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PpmIcon(ProductIcon.ShieldCheck, 16.dp, tokens.success.color)
                        Column(Modifier.weight(1f)) {
                            val off = current?.enabled != true
                            BasicText(
                                rule.label,
                                style = ppmText(14f).copy(
                                    color = (if (off) tokens.text3 else tokens.text).color,
                                    textDecoration = if (off) TextDecoration.LineThrough else null,
                                ),
                            )
                            BasicText(
                                "Remembered " + (VIA[rule.createdVia] ?: "") + " " + ruleDayTime(rule.createdAt) + " · " + ruleUseLine(rule),
                                style = ppmText(12f).copy(color = tokens.text3.color),
                            )
                        }
                        // An icon button: 24 dp, 22 on a phone.
                        val shape = RoundedCornerShape(999.dp)
                        val label = "Remove “" + rule.label + "”"
                        Box(
                            Modifier
                                .height(if (mobile) 22.dp else 24.dp)
                                .widthIn(min = if (mobile) 22.dp else 26.dp)
                                .alpha(if (busy) 0.5f else 1f)
                                .ppmClickable(enabled = !busy, shape = shape) { run { api.removeRememberedApproval(rule.id) } }
                                .semantics { contentDescription = label }
                                .testTag("approval-rule-remove-" + rule.id),
                            contentAlignment = Alignment.Center,
                        ) { PpmIcon(ProductIcon.Trash2, 14.dp, tokens.error.color, Modifier.size(14.dp)) }
                    }
                }
            }
        }
    }
}
