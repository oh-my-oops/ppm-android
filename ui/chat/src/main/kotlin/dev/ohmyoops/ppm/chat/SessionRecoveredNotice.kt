package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.CssSides
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.ChatEvent
import dev.ohmyoops.ppm.protocol.TurnStop
import dev.ohmyoops.ppm.protocol.TurnStops

/** Turns listed before "Show N earlier turns": the newest ones, the ones the answer leans on. */
private const val NEWEST_SHOWN = 3

/** "the last 14 turns" / "all 14 earlier turns": how much PPM sent, in words (`recoveredTurnsLabel`). */
fun recoveredTurnsLabel(turns: Int, omittedTurns: Int): String {
    if (turns == 1) return if (omittedTurns > 0) "the last turn" else "the one earlier turn"
    return if (omittedTurns > 0) "the last $turns turns" else "all $turns earlier turns"
}

/**
 * Claude Code no longer had this chat, so PPM started a new Claude session in it and sent along
 * what it kept (`session-recovered-notice.tsx`). A note in the conversation rather than a box: the
 * meta text's size and colour, an icon in front, and "What was sent" opening the turns as a quiet
 * list under a hairline.
 */
@Composable
fun SessionRecoveredNotice(event: ChatEvent.SessionRecovered, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    var open by remember(event) { mutableStateOf(false) }
    var all by remember(event) { mutableStateOf(false) }
    val entries = event.entries
    val hidden = if (all) 0 else (entries.size - NEWEST_SHOWN).coerceAtLeast(0)
    val body = ppmText(13f, lineHeight = 19.5f)
    Row(
        modifier.fillMaxWidth().padding(vertical = 2.dp).testTag("session-recovered-notice"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.RotateCcw, 14.dp, tokens.text3.color, Modifier.padding(top = 3.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BasicText(
                    "New Claude session — PPM sent ${recoveredTurnsLabel(event.turns, event.omittedTurns)} it kept. ",
                    Modifier.weight(1f, fill = false),
                    style = body.copy(color = tokens.text2.color),
                )
                // A 44 px target on a phone, without making the line taller.
                Row(
                    Modifier
                        .heightIn(min = if (mobile) 44.dp else 0.dp)
                        .ppmClickable(pressedColor = Color.Transparent, role = Role.Button, onClickLabel = "What was sent") { open = !open }
                        .testTag("session-recovered-toggle"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    BasicText("What was sent", style = ppmText(13f, FontWeight.Medium, lineHeight = 19.5f).copy(color = tokens.accent.color), maxLines = 1, softWrap = false)
                    PpmIcon(if (open) ProductIcon.ChevronDown else ProductIcon.ChevronRight, 12.dp, tokens.accent.color)
                }
            }
            if (open) {
                Column(
                    Modifier
                        .padding(top = 8.dp)
                        .fillMaxWidth()
                        .cssBorder(tokens.border.color, sides = CssSides.Start, width = 2.dp)
                        .padding(start = 12.dp, top = 2.dp, bottom = 2.dp)
                        .testTag("session-recovered-sent"),
                ) {
                    val small = ppmText(11.5f, lineHeight = 17.25f)
                    BasicText(
                        "Sent to the new session · ${event.turns} ${if (event.turns == 1) "turn" else "turns"}, tool output not included",
                        Modifier.padding(bottom = 6.dp),
                        style = small.copy(color = tokens.text3.color),
                    )
                    if (hidden > 0) {
                        BasicText(
                            "Show $hidden earlier ${if (hidden == 1) "turn" else "turns"}",
                            Modifier
                                .padding(bottom = 8.dp)
                                .heightIn(min = if (mobile) 44.dp else 0.dp)
                                .ppmClickable(pressedColor = Color.Transparent, role = Role.Button) { all = true }
                                .testTag("session-recovered-show-all"),
                            style = ppmText(11.5f, FontWeight.Medium, lineHeight = 17.25f).copy(color = tokens.accent.color),
                        )
                    }
                    SelectionContainer {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (entry in entries.drop(hidden)) RecoveredEntry(entry.n, entry.user, entry.tools, entry.answer, mobile)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecoveredEntry(n: Int, user: String, tools: String?, answer: String, mobile: Boolean) {
    val tokens = LocalPpmTokens.current
    val text = ppmText(12.5f, lineHeight = 18.75f)
    val who = ppmText(11f, FontWeight.SemiBold, lineHeight = 18.75f)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText("$n", Modifier.width(20.dp).padding(top = 2.dp), style = ppmText(11f, kind = dev.ohmyoops.ppm.design.FontKind.MONO).copy(color = tokens.text3.color))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Line("You", user, mobile, who, text)
            if (tools != null) {
                Row(
                    Modifier.padding(start = if (mobile) 0.dp else 46.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    PpmIcon(ProductIcon.Terminal, 12.dp, tokens.text3.color)
                    BasicText(tools, style = ppmText(11f, kind = dev.ohmyoops.ppm.design.FontKind.MONO).copy(color = tokens.text3.color))
                }
            }
            Line("Claude", answer, mobile, who, text)
        }
    }
}

/** `You`/`Claude` before the text on a tablet, on a line of its own on a phone (`max-md:block`). */
@Composable
private fun Line(label: String, value: String, mobile: Boolean, who: androidx.compose.ui.text.TextStyle, text: androidx.compose.ui.text.TextStyle) {
    val tokens = LocalPpmTokens.current
    if (mobile) {
        Column {
            BasicText(label, style = who.copy(color = tokens.text3.color))
            BasicText(value, style = text.copy(color = tokens.text2.color))
        }
    } else {
        Row {
            BasicText(label, Modifier.widthIn(min = 46.dp), style = who.copy(color = tokens.text3.color))
            BasicText(value, Modifier.weight(1f), style = text.copy(color = tokens.text2.color))
        }
    }
}

/**
 * Claude Code no longer has the conversation (`TurnStopBar`'s session-missing branch): Continue would
 * only fail again, so it is a note at the end of the conversation — no box, the meta text's size
 * and colour — offering a fresh start here or a new chat (the next message starts a new session
 * either way), and, when recovery was off, the setting that would have kept the chat.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SessionMissingNote(
    stop: TurnStop,
    onStartFresh: () -> Unit,
    onNewChat: (() -> Unit)?,
    onOpenRecoverySettings: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    Row(
        modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 8.dp).testTag("turn-stop-session-missing"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.History, 14.dp, tokens.text3.color, Modifier.padding(top = 3.dp))
        Column(Modifier.weight(1f)) {
            BasicText(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Medium, color = tokens.text.color)) { append("${TurnStops.SESSION_MISSING_HEAD}.") }
                    append(" Your next message starts a new session.")
                },
                style = ppmText(13f, lineHeight = 19.5f).copy(color = tokens.text2.color),
            )
            FlowRow(
                Modifier.fillMaxWidth().padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(if (mobile) 8.dp else 14.dp),
                verticalArrangement = Arrangement.spacedBy(if (mobile) 8.dp else 4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                NoteAction("Start fresh here", ProductIcon.Play, tokens.accent.color, mobile, "turn-stop-start-fresh", onStartFresh)
                if (onNewChat != null) NoteAction("New chat", ProductIcon.MessageSquarePlus, tokens.text2.color, mobile, "turn-stop-new-chat", onNewChat)
                // `max-md:hidden`: the tablet only.
                if (!mobile && onOpenRecoverySettings != null && TurnStops.recoveryOff(stop)) {
                    BasicText(
                        "Recover chats like this automatically",
                        Modifier
                            .weight(1f)
                            .ppmClickable(pressedColor = Color.Transparent, role = Role.Button, onClick = onOpenRecoverySettings)
                            .testTag("turn-stop-recovery-settings"),
                        style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color, textAlign = androidx.compose.ui.text.style.TextAlign.End),
                    )
                }
            }
        }
    }
}

/** The note's actions: text buttons on a tablet, 44 px pills with a hairline on a phone (`NOTE_ACTION`). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun androidx.compose.foundation.layout.FlowRowScope.NoteAction(
    label: String,
    icon: ProductIcon,
    color: Color,
    mobile: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val tokens = LocalPpmTokens.current
    val pill = RoundedCornerShape(999.dp)
    Row(
        (if (mobile) Modifier.weight(1f).heightIn(min = 44.dp).background(tokens.panel2.color, pill).cssBorder(tokens.borderSoft.color, pill) else Modifier)
            .ppmClickable(pressedColor = if (mobile) tokens.surfaceHover.color else Color.Transparent, shape = if (mobile) pill else androidx.compose.ui.graphics.RectangleShape, role = Role.Button, onClick = onClick)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, if (mobile) Alignment.CenterHorizontally else Alignment.Start),
    ) {
        PpmIcon(icon, 12.dp, color)
        BasicText(label, style = ppmText(13f, FontWeight.Medium, lineHeight = 19.5f).copy(color = color), maxLines = 1, softWrap = false)
    }
}
