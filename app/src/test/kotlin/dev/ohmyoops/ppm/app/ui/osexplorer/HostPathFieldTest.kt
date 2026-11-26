package dev.ohmyoops.ppm.app.ui.osexplorer

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasImeAction
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.FsStat
import dev.ohmyoops.ppm.client.PpmError
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.HostDirectory
import dev.ohmyoops.ppm.protocol.HostFileEntry
import dev.ohmyoops.ppm.protocol.HostFilesystem
import dev.ohmyoops.ppm.protocol.HostPlace
import dev.ohmyoops.ppm.state.osexplorer.ExplorerViewPreferences
import dev.ohmyoops.ppm.state.osexplorer.HostPlaceLabels
import dev.ohmyoops.ppm.state.osexplorer.hostPlaceChips
import dev.ohmyoops.ppm.state.osexplorer.hostPlacesVocab
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Going to a typed path in the explorer (ba6407790, ab6b1a012): the phone's title turns into a path
 * field with the path as chips under it, the tablet's path field says why a path cannot open, and
 * two pinned folders sharing a name say where each one is.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1000dp-h800dp")
class HostPathFieldTest {
    private val compose = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(compose)

    private val home = HostDirectory(
        listOf(HostFileEntry("Clips", "/home/me/Clips", "directory", "directory")),
        "/home/me", "/home", listOf(HostPlace("/", "/"), HostPlace("home", "/home"), HostPlace("me", "/home/me")), "/", false,
    )
    private val clips = HostDirectory(
        listOf(HostFileEntry("Cut.MP4", "/home/me/Clips/Cut.MP4", "file", "file")),
        "/home/me/Clips", "/home/me", listOf(HostPlace("/", "/"), HostPlace("home", "/home"), HostPlace("me", "/home/me"), HostPlace("Clips", "/home/me/Clips")), "/", false,
    )
    private val session = explorerSessionOn(home, answer = { if (it == "/home/me/Clips") clips else home })

    @After
    fun close() = session.close()

    private val stat: suspend (String) -> FsStat = { path ->
        when (path) {
            "/home/me/Clips" -> FsStat(path, "Clips", "directory")
            "/home/me/Clips/Cut.MP4" -> FsStat(path, "Cut.MP4", "file")
            else -> throw PpmError.Server(404, "ENOENT", code = "ENOENT")
        }
    }

    private fun phone() = compose.setContent {
        PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) {
            val state by session.state.collectAsState()
            HostPhoneTopBar(session, state, stat) {}
        }
    }

    private val pathField = hasSetTextAction() and hasImeAction(ImeAction.Go)

    private fun height(tag: String) = with(compose.density) { compose.onNodeWithTag(tag).fetchSemanticsNode().size.height.toDp() }

    @Test
    fun `phone - the title turns into a path field, a file opens its folder with the file selected`() {
        phone()
        compose.onNodeWithTag("explorer-path-title").performClick()
        compose.onNodeWithTag("explorer-path-field").performTextReplacement("Clips/Cut.MP4")
        compose.onNodeWithTag("explorer-path-go").performClick()
        compose.waitForIdle()
        assertEquals("/home/me/Clips", session.state.value.path)
        assertEquals(setOf("/home/me/Clips/Cut.MP4"), session.state.value.selection)
        assertEquals("the field closes once it went", 0, compose.onAllNodesWithTag("explorer-path-field").fetchSemanticsNodes().size)
        compose.onNodeWithTag("explorer-path-title").assertTextEquals("Clips")
    }

    @Test
    fun `phone - a path that is not there says so in plain words and stays`() {
        phone()
        compose.onNodeWithTag("explorer-path-title").performClick()
        compose.onNodeWithTag("explorer-path-field").performTextReplacement("/nope")
        compose.onNodeWithTag("explorer-path-go").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("No folder or file at /nope.").assertExists()
        assertEquals("/home/me", session.state.value.path)
        compose.onNodeWithTag("explorer-path-cancel").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithTag("explorer-path-error").fetchSemanticsNodes().size)
    }

    @Test
    fun `phone - the path is a row of 26 dp chips, and a chip goes to its folder`() {
        phone()
        assertEquals(26.dp, height("explorer-crumb-2"))
        compose.onNodeWithTag("explorer-crumb-1").performClick()
        compose.waitForIdle()
        assertEquals("/home", session.state.value.path)
    }

    @Test
    fun `tablet - the path field says why a path cannot open, under the bar`() {
        compose.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
                val state by session.state.collectAsState()
                HostExplorerToolbar(session, state, ExplorerViewPreferences(), canUpload = false, stat = stat) {}
            }
        }
        compose.onNodeWithContentDescription("Edit path").performClick()
        compose.onNode(pathField).performTextReplacement("Clips/gone")
        compose.onNode(pathField).performImeAction()
        compose.waitForIdle()
        compose.onNodeWithTag("explorer-path-error").assertTextEquals("No folder or file at Clips/gone.")
        assertEquals("/home/me", session.state.value.path)
        compose.onNode(pathField).performTextReplacement("Clips/Cut.MP4")
        compose.waitForIdle()
        assertEquals("typing again clears what was wrong", 0, compose.onAllNodesWithTag("explorer-path-error").fetchSemanticsNodes().size)
        compose.onNode(pathField).performImeAction()
        compose.waitForIdle()
        assertEquals("/home/me/Clips", session.state.value.path)
        assertEquals(setOf("/home/me/Clips/Cut.MP4"), session.state.value.selection)
    }

    @Test
    fun `two pinned folders sharing a name say where each sits, and one folder pinned twice is one chip`() {
        val host = HostFilesystem("win32", "\\", "C:\\Users\\me", "pc", emptyList(), emptyList(),
            listOf(HostPlace("Projects", "C:\\Users\\me\\Projects"), HostPlace("Downloads", "C:\\Users\\me\\Downloads")), emptyList())
        val pins = listOf(HostPlace("Projects", "D:\\Projects"), HostPlace("Downloads", "c:\\users\\me\\downloads"))
        val labels = hostPlaceChips(pins, host, hostPlacesVocab(windows = true)).map { it.label }
        assertEquals(listOf("Projects · D:", "Downloads", "Home", "Projects · ~"), labels.take(4))
        assertEquals("~\\Work", HostPlaceLabels.locationHint("C:\\Users\\me\\Work\\x", "C:\\Users\\me"))
    }
}
