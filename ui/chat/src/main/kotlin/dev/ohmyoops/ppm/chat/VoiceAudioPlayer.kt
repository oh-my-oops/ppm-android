package dev.ohmyoops.ppm.chat

import android.content.Context
import android.media.MediaPlayer
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.FontKind
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.PpmIcon
import dev.ohmyoops.ppm.design.ProductIcon
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import dev.ohmyoops.ppm.design.webTitle
import dev.ohmyoops.ppm.protocol.VoiceMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Bar heights between 0.3 and 1 from a seed (`voiceBarHeights`): a stand-in waveform, the same for one message every time. */
fun voiceBarHeights(count: Int, seed: String): List<Double> {
    var h = 2166136261L.toInt()
    for (c in seed) h = (h xor c.code) * 16777619
    val out = ArrayList<Double>(count)
    repeat(count) {
        h = (h xor (h ushr 13)) * 0x5bd1e995
        val unsigned = h.toLong() and 0xffffffffL
        out += 0.3 + (unsigned % 1000) / 1000.0 * 0.7
    }
    return out
}

/**
 * A voice message's player (`VoiceAudioPlayer`): a round play/pause button, bars that fill as it
 * plays and seek where they are tapped, and the time. [load] gives the recording's bytes on the
 * first play only — the sent bubble's copy sits behind the token — and a failed load is tried
 * again on the next press.
 */
@Composable
fun VoiceAudioPlayer(
    load: suspend () -> ByteArray?,
    durationSec: Int,
    modifier: Modifier = Modifier,
    bars: Int = 24,
    small: Boolean = false,
    seed: String = "voice",
) {
    val tokens = LocalPpmTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentLoad by rememberUpdatedState(load)
    val player = remember { VoicePlayback() }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(player.playing) {
        while (player.playing) {
            player.tick()
            delay(100)
        }
    }
    val heights = remember(bars, seed) { voiceBarHeights(bars, seed) }
    val total = if (durationSec > 0) durationSec.toDouble() else 1.0
    val progress = (player.position / total).coerceAtMost(1.0)
    val label = when {
        player.failed -> "Recording unavailable, press to try again"
        player.playing -> "Pause voice message"
        else -> "Play voice message"
    }
    val button = if (small) 24.dp else 32.dp
    val icon = if (small) 12.dp else 14.dp
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (small) 6.dp else 10.dp),
    ) {
        Box(
            Modifier
                .size(button)
                .alpha(if (player.failed) 0.4f else 1f)
                .clip(CircleShape)
                .background(tokens.accent.color)
                .webTitle(label)
                .ppmClickable(pressedColor = tokens.accent.opacity(0.9).color, shape = CircleShape, onClickLabel = label) {
                    scope.launch { player.toggle(context) { currentLoad() } }
                }
                .semantics { contentDescription = label }
                .testTag("voice-play"),
            contentAlignment = Alignment.Center,
        ) {
            val glyph = when {
                player.loading -> ProductIcon.Loader2
                player.playing -> ProductIcon.Pause
                else -> ProductIcon.Play
            }
            PpmIcon(glyph, icon, tokens.accentFg.color, spinning = player.loading)
        }
        Row(
            Modifier
                .weight(1f)
                .height(if (small) 18.dp else 26.dp)
                .semantics {
                    contentDescription = "Position"
                    progressBarRangeInfo = ProgressBarRangeInfo(player.position.toFloat(), 0f..total.toFloat())
                }
                .pointerInput(total) {
                    detectTapGestures { offset ->
                        val fraction = offset.x / size.width.coerceAtLeast(1)
                        scope.launch { player.seek(context, fraction.toDouble() * total) { currentLoad() } }
                    }
                },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            heights.forEachIndexed { i, height ->
                val played = i.toDouble() / heights.size < progress
                Box(
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight(height.toFloat())
                        .clip(RoundedCornerShape(2.dp))
                        .background((if (played) tokens.accent else tokens.text3.opacity(0.5)).color),
                )
            }
        }
        BasicText(
            VoiceMessage.formatDuration(if (player.playing || player.position > 0) player.position else durationSec.toDouble()),
            style = ppmText(11f, kind = FontKind.MONO, lineHeight = 16f).copy(color = tokens.text2.color),
        )
    }
}

/** The platform player behind [VoiceAudioPlayer], made on the first play from a cache file. */
private class VoicePlayback {
    var playing by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var position by mutableDoubleStateOf(0.0)
    private var media: MediaPlayer? = null
    private var file: File? = null

    private suspend fun ready(context: Context, load: suspend () -> ByteArray?): MediaPlayer? {
        media?.let { return it }
        loading = true
        try {
            val bytes = load() ?: run {
                failed = true
                return null
            }
            val made = withContext(Dispatchers.IO) {
                val target = File.createTempFile("voice-play-", ".audio", context.cacheDir)
                target.writeBytes(bytes)
                file = target
                MediaPlayer().apply {
                    setDataSource(target.absolutePath)
                    prepare()
                }
            }
            made.setOnCompletionListener {
                playing = false
                position = 0.0
            }
            media = made
            return made
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            failed = true
            return null
        } finally {
            loading = false
        }
    }

    suspend fun toggle(context: Context, load: suspend () -> ByteArray?) {
        if (playing) {
            media?.pause()
            playing = false
            return
        }
        failed = false
        val player = ready(context, load) ?: return
        try {
            player.start()
            playing = true
        } catch (_: IllegalStateException) {
            failed = true
        }
    }

    suspend fun seek(context: Context, seconds: Double, load: suspend () -> ByteArray?) {
        val player = ready(context, load) ?: return
        runCatching { player.seekTo((seconds * 1000).toInt()) }
        position = seconds
    }

    fun tick() {
        val player = media ?: return
        runCatching { position = player.currentPosition / 1000.0 }
    }

    fun release() {
        media?.release()
        media = null
        file?.delete()
        file = null
        playing = false
    }
}
