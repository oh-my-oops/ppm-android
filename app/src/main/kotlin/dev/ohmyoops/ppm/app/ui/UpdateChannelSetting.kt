package dev.ohmyoops.ppm.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ErrorToastMessage
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmShadow
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.protocol.UpdateChannel
import dev.ohmyoops.ppm.protocol.isPrerelease
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What the last channel change offered (`offer` of `update-channel-setting.tsx`). */
internal data class UpdateChannelOffer(val channel: UpdateChannel, val version: String?)

/** The note under the title, per channel (`NOTE`). */
internal fun updateChannelNote(channel: UpdateChannel): String = when (channel) {
    UpdateChannel.STABLE -> "Tested releases, each with full release notes."
    UpdateChannel.BETA -> "New features a few days before stable, each with a one-line note. Stable releases still come too."
}

/**
 * Settings → General → Update channel (`update-channel-setting.tsx`): which releases the server
 * machine is offered, read and changed through the version chip's [dev.ohmyoops.ppm.state.ServerUpgrade]
 * so the chip follows a switch at once. Hidden for a server older than channels, which reports none
 * and has no route to change one; [leadingSeparator] puts General's divider before it when shown.
 */
@Composable
internal fun UpdateChannelBlock(model: AppModel, leadingSeparator: Boolean = false) {
    val upgrade = model.upgrade ?: return
    val state by upgrade.state.collectAsState()
    LaunchedEffect(upgrade) { upgrade.ensureChecked() }
    if (state.checked && state.channel == null) return
    // Emitted here so a hidden block leaves no divider behind.
    if (leadingSeparator) Separator()
    val scope = rememberCoroutineScope()
    var saving by remember(upgrade) { mutableStateOf<UpdateChannel?>(null) }
    var offer by remember(upgrade) { mutableStateOf<UpdateChannelOffer?>(null) }
    UpdateChannelContent(
        channel = state.channel,
        saving = saving,
        offer = offer,
        serverVersion = state.currentVersion ?: model.info?.version,
        onPick = { next ->
            if (next != state.channel && saving == null) {
                saving = next
                scope.launch {
                    try {
                        val change = upgrade.changeChannel(next)
                        offer = UpdateChannelOffer(change.channel, change.availableVersion)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        model.toast(ErrorToastMessage("Could not change the update channel: ${e.message ?: e.javaClass.simpleName}"))
                    } finally {
                        saving = null
                    }
                }
            }
        },
    )
}

/**
 * The block itself: the title and the channel's note beside a Stable / Beta toggle that never moves
 * when the note's length changes (the row never wraps, the note takes the leftover width and the
 * toggle sits at the row's top), then what the change offered, the stays-on-beta note and the CLI line.
 * [channel] null is still loading: the toggle is disabled.
 */
@Composable
internal fun UpdateChannelContent(
    channel: UpdateChannel?,
    saving: UpdateChannel?,
    offer: UpdateChannelOffer?,
    serverVersion: String?,
    onPick: (UpdateChannel) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shown = saving ?: channel
    val muted = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color)
    // Moving back to stable never downgrades: a machine on a beta keeps it until a stable passes it.
    val staysOnBeta = channel == UpdateChannel.STABLE && !serverVersion.isNullOrEmpty() && isPrerelease(serverVersion)
    Column(modifier.fillMaxWidth().testTag("update-channel-setting"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SettingsSectionTitle("Update channel")
                BasicText(shown?.let(::updateChannelNote) ?: "Loading…", Modifier.testTag("update-channel-note"), style = muted)
            }
            val outer = RoundedCornerShape(50)
            Row(
                Modifier
                    .clip(outer)
                    .background(tokens.panel2.color, outer)
                    .padding(2.dp)
                    .semantics { contentDescription = "Update channel" }
                    .testTag("update-channel-toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                for (option in UpdateChannel.entries) {
                    val on = shown == option
                    val shape = RoundedCornerShape(50)
                    val enabled = channel != null && saving == null
                    Box(
                        Modifier
                            // `TEXT_CONTROL_HEIGHT`: the phone's 44 px touch target.
                            .height(if (mobile) 44.dp else 28.dp)
                            .then(if (on) Modifier.ppmShadow(tokens.shadowPanel, shape) else Modifier)
                            .clip(shape)
                            .background(if (on) tokens.bgSolid.color else Color.Transparent, shape)
                            .ppmClickable(enabled = enabled, shape = shape, role = Role.RadioButton, onClickLabel = option.label) { onPick(option) }
                            .semantics { selected = on }
                            .padding(horizontal = 12.dp)
                            .testTag("update-channel-option:" + option.wire),
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            option.label,
                            style = ppmText(11.5f, FontWeight.Medium, lineHeight = 15f).copy(color = if (on) tokens.text.color else tokens.text3.color),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        if (offer != null && offer.channel == channel) {
            BasicText(
                if (offer.version != null) {
                    "v${offer.version} is available — update from the version in the status bar."
                } else {
                    "You are on the newest ${offer.channel.wire} version."
                },
                Modifier.testTag("update-channel-offer"),
                style = muted,
            )
        }
        if (staysOnBeta) {
            BasicText(
                "This machine stays on v$serverVersion until a stable release passes it.",
                Modifier.testTag("update-channel-stays-on-beta"),
                style = muted,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText("Also: ", style = muted)
            BasicText("ppm config set update_channel beta", style = ppmText(11.5f, kind = FontKind.MONO, lineHeight = 16f).copy(color = tokens.text3.color))
        }
    }
}

