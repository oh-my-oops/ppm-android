package dev.ohmyoops.ppm.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.design.LocalPpmMobile
import dev.ohmyoops.ppm.design.LocalPpmTokens
import dev.ohmyoops.ppm.design.cssBorder
import dev.ohmyoops.ppm.design.ppmClickable
import dev.ohmyoops.ppm.design.ppmText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * A session tool card's Stop waiting (`stopWaiting`): ends [sessionId]'s `wait: true` call on
 * [target] (every wait of that chat when null) in [project], and answers how many waits ended.
 */
fun interface CollabWaitStopper {
    suspend fun stop(project: String, sessionId: String, target: String?): Int
}

/** None, and a waiting card offers no Stop waiting. */
val LocalCollabWaitStopper = staticCompositionLocalOf<CollabWaitStopper?> { null }

/**
 * A wait in flight (`WaitingLine`): the chat reads nothing else until it ends, so the user can let
 * it go on. Any message sent to the chat ends the wait too; the other session keeps working either
 * way. Once a wait ended the call's answer replaces this line; 0 ended means the call is still
 * behind a card PPM asked the user first, or it was already over.
 */
@Composable
internal fun CollabWaitingLine(onStop: (suspend () -> Int)?) {
    val tokens = LocalPpmTokens.current
    val mobile = LocalPpmMobile.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    Row(
        Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(
            notice ?: "Waiting for its reply. A message to this chat also ends the wait.",
            Modifier.weight(1f).testTag("collab-waiting"),
            style = ppmText(12f, lineHeight = 16f).copy(color = tokens.text3.color),
        )
        if (onStop != null) {
            val shape = RoundedCornerShape(6.dp)
            Box(
                Modifier
                    .testTag("collab-stop-waiting")
                    .height(if (mobile) 44.dp else 28.dp)
                    .widthIn(min = if (mobile) 44.dp else 0.dp)
                    .alpha(if (busy) 0.6f else 1f)
                    .ppmClickable(enabled = !busy, shape = shape, pressedColor = tokens.panel2.color, hoverColor = tokens.panel2.color, onClickLabel = "Stop waiting") {
                        busy = true
                        notice = null
                        scope.launch {
                            try {
                                if (onStop() == 0) notice = "Nothing to stop yet: the call is still waiting for a card to be answered."
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                notice = "Could not stop the wait; try again."
                            } finally {
                                busy = false
                            }
                        }
                    }
                    // After the press area, so the whole box, border included, takes the tap.
                    .cssBorder(tokens.border.color, shape)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText("Stop waiting", style = ppmText(12f, FontWeight.Medium, lineHeight = 16f).copy(color = tokens.text.color))
            }
        }
    }
}
