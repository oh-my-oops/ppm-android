package dev.ohmyoops.ppm.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.state.media.QualityToggleState
import dev.ohmyoops.ppm.state.media.VideoQuality

/**
 * Original / Smooth as two halves of one chip (`quality-toggle.tsx`: 28 dp, 26 on a phone), shared by
 * a report card's file viewer and the File Explorer's video. While Smooth is being prepared its half
 * shows a spinner and cannot be pressed.
 */
@Composable
fun QualityToggle(state: QualityToggleState, onChange: (VideoQuality) -> Unit, modifier: Modifier = Modifier) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val shape = RoundedCornerShape(999.dp)
    val padding = if (mobile) 8.dp else 10.dp
    Row(
        modifier.height(if (mobile) 26.dp else 28.dp).clip(shape).background(tokens.panel2.color, shape).cssBorder(tokens.border.color, shape)
            .semantics { contentDescription = "Video quality" }.testTag("quality-toggle"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable
        fun Half(quality: VideoQuality, label: String, title: String) {
            val on = state.value == quality
            Box(
                Modifier.height(if (mobile) 26.dp else 28.dp)
                    .then(if (on) Modifier.background(tokens.accent.color) else Modifier)
                    .ppmClickable(role = Role.Button, onClickLabel = title) { onChange(quality) }
                    .semantics { selected = on }
                    .padding(horizontal = padding)
                    .testTag("quality-${quality.wire}"),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(label, style = ppmText(11.5f, FontWeight.Medium).copy(color = (if (on) tokens.accentFg else tokens.text2).color), maxLines = 1)
            }
        }
        Half(VideoQuality.ORIGINAL, "Original", "The file as it is: best picture, needs a fast link")
        if (state.smoothPending) {
            Row(
                Modifier.height(if (mobile) 26.dp else 28.dp).padding(horizontal = padding)
                    .semantics { disabled(); contentDescription = "The smooth copy is being prepared" }
                    .testTag("quality-smooth"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PpmIcon(ProductIcon.Loader2, 12.dp, tokens.text3.color, spinning = true)
                BasicText("Smooth", style = ppmText(11.5f).copy(color = tokens.text3.color), maxLines = 1)
            }
        } else {
            Half(VideoQuality.SMOOTH, "Smooth", "About 4 Mbit/s at the same resolution: plays without stalling on a slow link")
        }
    }
}
