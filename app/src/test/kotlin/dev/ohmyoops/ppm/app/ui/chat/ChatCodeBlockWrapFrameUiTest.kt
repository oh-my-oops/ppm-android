package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.ChatMessageView
import dev.ohmyoops.ppm.chat.CodeBlockHost
import dev.ohmyoops.ppm.chat.LocalCodeBlockHost
import dev.ohmyoops.ppm.chat.LocalMoveReading
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.ChatBlock
import dev.ohmyoops.ppm.state.ChatItem
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import kotlin.math.abs

private const val F = "```"

/** Wrap on a stuck bar puts the block where it ends up at once: no layout shows it anywhere else. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h840dp-xhdpi")
class ChatCodeBlockWrapFrameUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val positions = mutableListOf<Float>()

    private fun item(id: String, markdown: String) =
        ChatItem(id, ChatItem.Role.ASSISTANT, listOf(ChatBlock.Text(markdown)), Instant.ofEpochSecond(1_700_000_000L))

    private fun show() {
        val code = (1..400).joinToString("\n") { "line-%04d".format(it) + " word".repeat(30) }
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
                val list: LazyListState = rememberLazyListState()
                CompositionLocalProvider(
                    LocalCodeBlockHost provides CodeBlockHost("wrap-frames", true),
                    LocalMoveReading provides { px -> list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset + px) },
                ) {
                    LazyColumn(Modifier.width(360.dp).height(700.dp).testTag("list"), list) {
                        item {
                            Box(Modifier.onGloballyPositioned { positions += it.positionInRoot().y }) {
                                ChatMessageView(item("a0", "${F}ts\n$code\n$F"), null)
                            }
                        }
                        item { ChatMessageView(item("a1", (1..60).joinToString("\n\n") { "after $it" }), null) }
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun press() {
        positions.clear()
        composeRule.onNodeWithContentDescription("Wrap long lines", useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
    }

    private fun assertOnlyFromAndTo(from: Float) {
        val seen = positions.toList()
        assertTrue("never moved", seen.isNotEmpty())
        val to = seen.last()
        assertTrue("did not move: $from to $to", abs(to - from) > 1000f)
        val elsewhere = seen.filter { abs(it - from) > 1f && abs(it - to) > 1f }
        assertTrue("from $from to $to by way of $elsewhere", elsewhere.isEmpty())
    }

    @Test
    fun noLayoutShowsTheBlockAnywhereButWhereItWasAndWhereItEndsUp() {
        show()
        composeRule.onNodeWithText("Show ", substring = true, useUnmergedTree = true).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("list").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 8000f) }
        composeRule.waitForIdle()
        val unwrapped = positions.last()
        press()
        assertOnlyFromAndTo(unwrapped)
        val wrapped = positions.last()
        press()
        assertOnlyFromAndTo(wrapped)
    }
}
