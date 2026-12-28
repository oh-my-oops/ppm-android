package dev.ohmyoops.ppm.app.ui.remotedesktop

import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.runtime.compositionLocalOf

/**
 * What PPM's own viewer may ask of the Console Host box around it. Both are null unless the service
 * is on: then "Unlock admin screens" is offered, and a viewer that cannot work hands over.
 */
internal data class RemoteDesktopDoors(
    val unlockAdmin: (() -> Unit)? = null,
    val viewerCannotWork: (() -> Unit)? = null,
)

internal val LocalRemoteDesktopDoors = compositionLocalOf { RemoteDesktopDoors() }

/** The web's text button for the admin door (`UnlockAdminButton`). */
@Composable
internal fun UnlockAdminButton(onClick: () -> Unit, tag: String, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier
            .height(if (LocalPpmMobile.current) 36.dp else 28.dp)
            .clip(shape)
            .background(tokens.accent.color)
            .ppmClickable(shape = shape, onClick = onClick)
            .padding(horizontal = 10.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        PpmIcon(ProductIcon.ShieldCheck, 14.dp, tokens.accentFg.color)
        BasicText("Unlock admin screens", style = ppmText(12f).copy(color = tokens.accentFg.color), maxLines = 1)
    }
}
