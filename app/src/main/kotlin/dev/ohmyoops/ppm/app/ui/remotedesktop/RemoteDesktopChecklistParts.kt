package dev.ohmyoops.ppm.app.ui.remotedesktop

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.remotedesktop.HostActionResult
import dev.ohmyoops.ppm.state.remotedesktop.InputBlocked
import dev.ohmyoops.ppm.state.remotedesktop.RemoteDesktopRequirement
import dev.ohmyoops.ppm.state.remotedesktop.RequirementAction
import dev.ohmyoops.ppm.state.remotedesktop.RescueNotice
import dev.ohmyoops.ppm.state.remotedesktop.inputBlockedText
import dev.ohmyoops.ppm.state.remotedesktop.requirementGateLabel
import dev.ohmyoops.ppm.state.remotedesktop.rescueNoticeText
import kotlinx.coroutines.launch

/*
 * The parts of the Remote Desktop checklist and viewer a Windows host brought in: a row's steps,
 * warning and safety (`remote-desktop-requirement-row.tsx`), a host action that says how it went
 * (`remote-desktop-host-action-button.tsx`), the safety net's notice (`remote-desktop-rescue-notice.tsx`)
 * and the input-blocked bar (`remote-desktop-input-blocked-bar.tsx`). All on the gate's own dark chrome.
 */

private val EMERALD_400 = Color(0xFF34D399)
private val AMBER_300 = Color(0xFFFCD34D)
private val RED_300 = Color(0xFFFCA5A5)
private val EMERALD_300 = Color(0xFF6EE7B7)
private val AMBER_100 = Color(0xFFFEF3C7)
private val EMERALD_50 = Color(0xFFECFDF5)
private val SKY_300 = Color(0xFF7DD3FC)
private val AMBER_50 = Color(0xFFFFFBEB)

/**
 * The viewer tells the gate whether a picture is proven (`PictureProofContext`); the gate confirms the
 * Windows helper's safety net by itself once it is.
 */
val LocalPictureProof = compositionLocalOf<(Boolean) -> Unit> { {} }

/**
 * Every button on the checklist: the standard text button (`TEXT_BUTTON`, 28 dp, 26 on a phone, fully
 * rounded, 11.5 sp) over the gate's own colours.
 */
@Composable
internal fun GateButton(
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    busy: Boolean = false,
    icon: ProductIcon? = null,
    primaryFill: Color = Color.White,
    primaryInk: Color = Color.Black,
    onClick: () -> Unit,
) {
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(999.dp)
    val ink = if (primary) primaryInk else Color.White
    Row(
        modifier
            .height(if (mobile) 26.dp else 28.dp)
            .alpha(if (enabled) 1f else if (primary) 0.4f else 0.5f)
            .background(if (primary) primaryFill else Color.White.copy(alpha = 0.10f), shape)
            .ppmClickable(enabled = enabled, shape = shape, onClickLabel = label, onClick = onClick)
            .padding(horizontal = if (mobile) 5.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        if (busy) PpmIcon(ProductIcon.Loader2, 14.dp, ink, spinning = true)
        else if (icon != null) PpmIcon(icon, 14.dp, ink)
        BasicText(label, style = ppmText(11.5f, if (primary) FontWeight.Medium else FontWeight.Normal, lineHeight = 16f).copy(color = ink))
    }
}

/**
 * One row of the checklist: what is missing, what to do in order ([RemoteDesktopRequirement.steps]),
 * what pressing the action costs (warning) and what protects the PC (safety), then its buttons.
 * Everything after the title shows only while the row is unmet.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RequirementRowView(
    req: RemoteDesktopRequirement,
    ffmpegInstalling: Boolean,
    onInstallFfmpeg: () -> Unit,
    onHostAction: suspend (String) -> HostActionResult?,
    onTerminal: (String) -> Unit,
    onOpenLink: (String) -> Unit,
    onAccept: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .testTag("remote-desktop-requirement-${req.id}"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(
            icon = if (req.ok) ProductIcon.CheckCircle2 else ProductIcon.Circle,
            size = 16.dp,
            tint = if (req.ok) EMERALD_400 else AMBER_300,
            modifier = Modifier.padding(top = 2.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(req.title, style = ppmText(13f, FontWeight.Medium, lineHeight = 18f).copy(color = Color.White))
                if (!req.ok) {
                    BasicText(requirementGateLabel(req.gates), style = ppmText(11f, lineHeight = 15f).copy(color = Color.White.copy(alpha = 0.50f)))
                }
            }
            if (!req.ok) {
                BasicText(req.detail, style = ppmText(13f, lineHeight = 18f).copy(color = Color.White.copy(alpha = 0.70f)))
                if (req.steps.isNotEmpty()) {
                    Column(
                        Modifier.padding(start = 4.dp).testTag("remote-desktop-requirement-${req.id}-steps"),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        req.steps.forEachIndexed { i, step ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                BasicText("${i + 1}.", style = ppmText(13f, lineHeight = 18f).copy(color = Color.White.copy(alpha = 0.50f)))
                                BasicText(step, Modifier.weight(1f), style = ppmText(13f, lineHeight = 18f).copy(color = Color.White.copy(alpha = 0.80f)))
                            }
                        }
                    }
                }
                req.warning?.let {
                    NoteBox(it, ProductIcon.TriangleAlert, AMBER_300, AMBER_300.copy(alpha = 0.30f), AMBER_300.copy(alpha = 0.10f), AMBER_100, "remote-desktop-requirement-${req.id}-warning")
                }
                req.safety?.let {
                    NoteBox(it, ProductIcon.ShieldCheck, EMERALD_300, EMERALD_300.copy(alpha = 0.25f), EMERALD_300.copy(alpha = 0.10f), EMERALD_50, "remote-desktop-requirement-${req.id}-safety")
                }
                if (req.actions.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        for (act in req.actions) {
                            when (act) {
                                is RequirementAction.Install -> GateButton(
                                    if (ffmpegInstalling) "Installing ffmpeg…" else act.label,
                                    busy = ffmpegInstalling,
                                    enabled = !ffmpegInstalling,
                                    onClick = onInstallFfmpeg,
                                )
                                is RequirementAction.Continue -> GateButton(
                                    act.label,
                                    Modifier.testTag("remote-desktop-requirement-${req.id}-continue"),
                                    onClick = onAccept,
                                )
                                is RequirementAction.Terminal -> GateButton(act.label, icon = ProductIcon.SquareTerminal) { onTerminal(act.command) }
                                is RequirementAction.Link -> GateButton(act.label, icon = ProductIcon.ExternalLink) { onOpenLink(act.url) }
                                is RequirementAction.Host -> HostActionButton(act.label, "remote-desktop-requirement-${req.id}-${act.action}") { onHostAction(act.action) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteBox(text: String, icon: ProductIcon, iconTint: Color, border: Color, fill: Color, ink: Color, tag: String) {
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .background(fill, shape)
            .cssBorder(border, shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(icon, 14.dp, iconTint, Modifier.padding(top = 1.dp))
        BasicText(text, style = ppmText(12f, lineHeight = 16f).copy(color = ink))
    }
}

/**
 * A checklist button that asks the host to do something. Some take seconds (bringing a Windows
 * session back waits for the helper's answer), so the button shows it is working and then says what
 * happened; when the host never answered it says so in a neutral colour.
 */
@Composable
internal fun HostActionButton(label: String, tag: String, run: suspend () -> HostActionResult?) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<HostActionResult?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        GateButton(label, Modifier.testTag(tag), enabled = !busy, busy = busy) {
            busy = true
            result = null
            scope.launch {
                try { result = run() } finally { busy = false }
            }
        }
        result?.let { r ->
            val message = r.message ?: return@let
            BasicText(
                message,
                Modifier.widthIn(max = 320.dp).testTag("$tag-result-${r.kind}"),
                style = ppmText(12f, lineHeight = 16f).copy(
                    color = when (r.kind) {
                        "ok" -> EMERALD_300
                        "pending" -> Color.White.copy(alpha = 0.70f)
                        else -> RED_300
                    },
                ),
            )
        }
    }
}

/**
 * The one thing the user hears from the Windows helper's safety net: it ran and turned the virtual
 * display on (or found none). Floats over the checklist and the viewer alike; one OK button.
 */
@Composable
internal fun RescueNoticeBar(notice: RescueNotice, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier
            .widthIn(max = 576.dp)
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.85f), shape)
            .cssBorder(Color.White.copy(alpha = 0.15f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("remote-desktop-rescue-notice"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.MonitorSmartphone, 16.dp, SKY_300)
        BasicText(rescueNoticeText(notice), Modifier.weight(1f), style = ppmText(12f, lineHeight = 18f).copy(color = Color.White))
        GateButton("OK", Modifier.testTag("remote-desktop-rescue-notice-dismiss"), onClick = onDismiss)
    }
}

/**
 * "Windows is ignoring input": shown while the host drops this viewer's input because an
 * administrator app has focus there. Goes away by itself; can be dismissed until the next block.
 */
@Composable
internal fun RemoteDesktopInputBlockedBar(blocked: InputBlocked?, modifier: Modifier = Modifier) {
    var dismissed by remember { mutableStateOf<InputBlocked?>(null) }
    LaunchedEffect(blocked) { if (blocked == null) dismissed = null }
    if (blocked == null || (dismissed != null && dismissed?.app == blocked.app)) return
    val shape = RoundedCornerShape(8.dp)
    val mobile = LocalPpmMobile.current
    Row(
        modifier
            .background(Color.Black.copy(alpha = 0.85f), shape)
            .cssBorder(AMBER_300.copy(alpha = 0.30f), shape)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("remote-desktop-input-blocked"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PpmIcon(ProductIcon.ShieldAlert, 16.dp, AMBER_300)
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            BasicText(inputBlockedText(blocked.app), style = ppmText(12f, lineHeight = 16f).copy(color = AMBER_50))
            LocalRemoteDesktopDoors.current.unlockAdmin?.let { unlock ->
                UnlockAdminButton(unlock, "remote-desktop-input-blocked-unlock")
            }
        }
        Box(
            Modifier
                .size(if (mobile) 22.dp else 24.dp)
                .ppmClickable(shape = RoundedCornerShape(4.dp)) { dismissed = blocked }
                .semantics { contentDescription = "Dismiss" }
                .testTag("remote-desktop-input-blocked-dismiss"),
            contentAlignment = Alignment.Center,
        ) {
            PpmIcon(ProductIcon.X, 14.dp, Color.White.copy(alpha = 0.6f))
        }
    }
}

/** The notice dismissed last, by its run time (`ppm.remoteDesktop.rescueNoticeSeen`); kept on this device. */
internal object RescueNoticeSeen {
    private const val PREFS = "ppm-remote-desktop"
    private const val KEY = "rescueNoticeSeen"

    fun read(context: Context): String? =
        runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) }.getOrNull()

    fun write(context: Context, at: String) {
        runCatching { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, at).apply() }
    }
}
