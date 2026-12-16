package dev.ohmyoops.ppm.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.state.AnswerListen

/** The chat's Listen (ppm/156), provided by the app; null where nothing can read aloud. */
val LocalAnswerListen = staticCompositionLocalOf<AnswerListen?> { null }

/**
 * Listen, after Reply under an answer (`ListenButton`): reads [text] aloud. While it plays, the
 * button stops it and Pause / Resume sits beside it; "Preparing…" while the PPM voice on the host
 * reads it.
 */
@Composable
internal fun AnswerListenButtons(text: String) {
    val listen = LocalAnswerListen.current ?: return
    if (text.isBlank()) return
    val id = remember(listen, text) { listen.idOf(text) }
    val playback by listen.playback.collectAsState()
    val playing = playback.playing == id
    val making = id in playback.making
    val accent = LocalPpmTokens.current.accent.color
    val label = when {
        playing -> "Stop"
        making -> "Preparing…"
        else -> "Listen"
    }
    val title = when {
        playing -> "Stop listening"
        making -> "Reading the answer aloud on this host…"
        else -> "Listen to this answer"
    }
    val icon = when {
        making -> ProductIcon.Loader2
        playing -> ProductIcon.Square
        else -> ProductIcon.Volume2
    }
    ActionButton(icon, label, title, standardSize = true, iconTint = if (playing) accent else null, spinning = making) { listen.press(text) }
    if (playing && playback.pausable) {
        val paused = playback.paused
        ActionButton(
            if (paused) ProductIcon.Play else ProductIcon.Pause,
            if (paused) "Resume" else "Pause",
            if (paused) "Resume reading" else "Pause reading",
            standardSize = true,
            iconTint = if (paused) accent else null,
        ) { if (paused) listen.resume() else listen.pause() }
    }
}
