package dev.ohmyoops.ppm.app.ui.assistant

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.cardFiles
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.protocol.AssistantCard
import dev.ohmyoops.ppm.protocol.WireJson
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val PHONE = "w400dp-h1600dp-xxhdpi"
private const val TABLET = "w1280dp-h1600dp-xhdpi"

/**
 * The files on a report card (web 29b736adb `card-files.tsx`): a row each with its name, size, Open
 * and Download, a thumbnail for a small picture in a box of fixed height, nothing for a card without
 * files; on a phone and a tablet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = TABLET)
class CardFilesUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = ScriptedAssistantServer()

    @After
    fun stop() = server.stop()

    private val video = "11111111111111111111111111111111"
    private val pdf = "22222222222222222222222222222222"
    private val zip = "33333333333333333333333333333333"
    private val shot = "44444444444444444444444444444444"
    private val huge = "55555555555555555555555555555555"

    private val files = """{"files":[
        |{"id":"$video","name":"walkthrough.mp4","size":87031808,"kind":"video","mime":"video/mp4","sha256":"a"},
        |{"id":"$pdf","name":"report.pdf","size":831488,"kind":"pdf","mime":"application/pdf","sha256":"b"},
        |{"id":"$zip","name":"logs.zip","size":90,"kind":"other","mime":"application/octet-stream","sha256":"c"},
        |{"id":"$shot","name":"before.png","size":120000,"kind":"image","mime":"image/png","sha256":"d"},
        |{"id":"$huge","name":"poster.png","size":9437184,"kind":"image","mime":"image/png","sha256":"e"}]}""".trimMargin()

    private fun parse(json: String) = AssistantCard.from(WireJson.parse(json))!!

    private fun show(mobile: Boolean, vararg cards: String): AppModel {
        for ((k, v) in ScriptedAssistantServer.base()) server.route(k, v)
        val (model, _) = server.model()
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = mobile) {
                Column(Modifier.verticalScroll(rememberScrollState())) { for (c in cards) AssistantCardView(model, parse(c)) }
            }
        }
        composeRule.waitForIdle()
        return model
    }

    private fun node(text: String) = composeRule.onNode(hasText(text), useUnmergedTree = true)

    private fun count(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size

    private fun rows(mobile: Boolean) {
        val model = show(mobile, ScriptedAssistantServer.card("d1", "done", payload = files))
        for (name in listOf("walkthrough.mp4", "report.pdf", "logs.zip", "before.png", "poster.png")) node(name).performScrollTo().assertIsDisplayed()
        node("83.0 MB").assertIsDisplayed()
        node("812 KB").assertIsDisplayed()
        node("90 B").assertIsDisplayed()
        // Play for a video, View for a PDF, Open for a picture, nothing to open for a zip.
        assertEquals(1, composeRule.onAllNodes(hasText("Play"), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(1, composeRule.onAllNodes(hasText("View"), useUnmergedTree = true).fetchSemanticsNodes().size)
        assertEquals(4, count("card-file-open"))
        assertEquals(5, count("card-file-download"))
        // Download says so on a tablet; on a phone it is its icon, named for a screen reader.
        val labelled = composeRule.onAllNodes(hasText("Download"), useUnmergedTree = true).fetchSemanticsNodes().size
        assertEquals(if (mobile) 0 else 5, labelled)
        composeRule.onNode(hasContentDescription("Download logs.zip") and hasTestTag("card-file-download")).assertExists()
        // The card's button standard: its press area sits inside a 1 dp CSS border that takes layout space (`AssistantUiTest.boxHeight`).
        composeRule.onAllNodesWithTag("card-file-open")[0].assertHeightIsEqualTo(if (mobile) 24.dp else 26.dp)
        // A thumbnail only for the picture under 8 MB, in a box that keeps its height while it loads.
        assertEquals(1, count("card-file-thumbnail"))
        composeRule.onNode(hasTestTag("card-file-thumbnail")).assertHeightIsEqualTo(224.dp)
        // Play opens the viewer on that file.
        node("Play").performScrollTo().performClick()
        assertEquals(video, model.cardFiles.openId)
        composeRule.onNode(hasContentDescription("Open before.png") and hasTestTag("card-file-thumbnail")).performScrollTo().performClick()
        assertEquals(shot, model.cardFiles.openId)
    }

    @Test
    fun `a done card lists its files with Open and Download on a tablet`() = rows(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a done card lists its files with Open and Download on a phone`() = rows(mobile = true)

    @Test
    fun `a text file or document offers Open, and one over the limit offers only Download`() {
        fun other(id: String, name: String, size: Long) = """{"id":"$id","name":"$name","size":$size,"kind":"other","mime":"application/octet-stream","sha256":"s"}"""
        val documents = listOf(
            other(video, "notes.md", 90), other(pdf, "plan.docx", 90), other(zip, "page.html", 90),
            other(shot, "huge.txt", 3L * 1024 * 1024),
        ).joinToString(",", """{"files":[""", "]}")
        show(mobile = false, ScriptedAssistantServer.card("d1", "done", payload = documents))
        assertEquals(3, count("card-file-open"))
        assertEquals(4, count("card-file-download"))
        node("3.0 MB · too large to read here").performScrollTo().assertIsDisplayed()
    }

    private fun decisionAndNone(mobile: Boolean) {
        val model = show(
            mobile,
            ScriptedAssistantServer.card("n1", "needs_decision", payload = """{"files":[{"id":"$pdf","name":"plan.pdf","size":1024,"kind":"pdf","mime":"application/pdf"}]}"""),
            ScriptedAssistantServer.card("n2", "failed", payload = "{}"),
            ScriptedAssistantServer.card("n3", "done", payload = """{"files":[{"id":"not-an-id","name":"x.pdf","kind":"pdf"}]}"""),
        )
        node("plan.pdf").assertIsDisplayed()
        // One row in all: a card from an older server, or with no file PPM can name, has none.
        assertEquals(1, count("card-files"))
        assertNull(model.cardFiles.openId)
        node("View").performClick()
        assertEquals(pdf, model.cardFiles.openId)
        assertTrue(composeRule.onAllNodes(hasText("x.pdf"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a decision card shows its files and a card without any shows nothing on a tablet`() = decisionAndNone(mobile = false)

    @Config(qualifiers = PHONE)
    @Test
    fun `a decision card shows its files and a card without any shows nothing on a phone`() = decisionAndNone(mobile = true)
}
