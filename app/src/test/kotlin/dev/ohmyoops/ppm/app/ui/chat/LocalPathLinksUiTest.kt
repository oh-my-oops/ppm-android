package dev.ohmyoops.ppm.app.ui.chat

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import dev.ohmyoops.ppm.app.locatedPathOpensInEditor
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.chat.AgentSessionOpener
import dev.ohmyoops.ppm.chat.LocalAgentSessionOpener
import dev.ohmyoops.ppm.chat.LocalLocalPathLinks
import dev.ohmyoops.ppm.chat.LocalPathLinks
import dev.ohmyoops.ppm.chat.MarkdownView
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.LocatedPath
import dev.ohmyoops.ppm.state.AgentSessionIdentity
import dev.ohmyoops.ppm.state.LocateVerdicts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections

/**
 * Paths in an AI answer (124098525): asked about once the message has finished, in one batch with
 * the chat's project, on a phone and a tablet; and which checked file opens in the editor.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xxhdpi")
class LocalPathLinksUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private fun check(mobile: Boolean, project: String) {
        val asked = Collections.synchronizedList(mutableListOf<Pair<List<String>, String?>>())
        val verdicts = LocateVerdicts(CoroutineScope(SupervisorJob() + Dispatchers.Default)) { paths, p ->
            asked += paths to p
            paths.map { LocatedPath.Found(it, true, "/home/u/$it", null) }
        }
        var streaming by mutableStateOf(true)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                CompositionLocalProvider(
                    LocalLocalPathLinks provides LocalPathLinks(verdicts) { _, _, _ -> },
                    LocalAgentSessionOpener provides AgentSessionOpener(AgentSessionIdentity(project, "claude", "s1")) { _, _ -> },
                ) {
                    MarkdownView("Saved in ~/clips/out and `src/web/` — see docs/guide.md", streaming = streaming)
                }
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(LocateVerdicts.BATCH_DELAY_MS * 3)
        assertTrue("nothing is asked while the answer streams", asked.isEmpty())
        streaming = false
        composeRule.waitForIdle()
        Thread.sleep(300)
        composeRule.waitUntil(5_000) { verdicts.verdict("docs/guide.md", project.takeIf { it != "__assistant__" }) != null }
        val expected = project.takeIf { it != "__assistant__" }
        assertEquals(1, asked.size)
        assertEquals(setOf("~/clips/out", "src/web/", "docs/guide.md"), asked.single().first.toSet())
        assertEquals("relative paths read from the chat's project, never the Assistant's", expected, asked.single().second)
    }

    @Test
    fun `tablet - a finished answer asks about its paths once, with the chat's project`() = check(mobile = false, project = "app")

    @Test
    fun `phone - the Assistant's answer asks with no project`() = check(mobile = true, project = "__assistant__")

    @Test
    fun `a code or text file inside the project opens in the editor, anything else in the file browser`() {
        assertTrue(locatedPathOpensInEditor(LocatedPath.Found("src/a.ts", false, "/p/src", "/p/src/a.ts"), "/p"))
        assertFalse("a video", locatedPathOpensInEditor(LocatedPath.Found("a.mp4", false, "/p", "/p/a.mp4"), "/p"))
        assertFalse("outside the project", locatedPathOpensInEditor(LocatedPath.Found("~/a.ts", false, "/home/u", "/home/u/a.ts"), "/p"))
        assertFalse("a folder", locatedPathOpensInEditor(LocatedPath.Found("src/", true, "/p/src", null), "/p"))
        assertFalse("no project", locatedPathOpensInEditor(LocatedPath.Found("src/a.ts", false, "/p/src", "/p/src/a.ts"), null))
    }
}
