package dev.ohmyoops.ppm.app.ui.phone.files

import android.app.Application
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.ui.files.CSV_CELL_TAG
import dev.ohmyoops.ppm.app.ui.files.FileBody
import dev.ohmyoops.ppm.app.ui.files.FileCsvView
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.client.xlsxSheet
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import dev.ohmyoops.ppm.state.workspace.WorkspaceTab
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The workbook preview drawn the way the file looks, with the value popover and zoom
 * (`xlsx-preview-look.test.tsx`), and the CSV table sized to its content (ppm/115).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
class XlsxCsvLookUiTest {
    private val composeRule = createComposeRule()

    @get:Rule
    val rules: RuleChain = withComposeActivity(composeRule)

    private val server = MockWebServer()
    private lateinit var model: AppModel

    /** What `GET …/xlsx-sheet` answers for the small styled sheet of the web's test. */
    private val styled = """{"ok":true,"data":{
        "sheets":["Invoices","Notes"],"sheet":0,
        "rows":[["Quarterly summary",null,null,null],["Invoice No.","Customer","Net","Hidden"],["INV-1001","Acme Widgets Ltd","1234.5","x"],["INV-1002",null,"-12.5","y"],["A long note that spills",null,null,null]],
        "columns":4,"truncatedRows":false,"truncatedColumns":false,
        "display":[null,null,[null,null,"£1,234.50"],[null,null,"(12.50)"],null],
        "styles":[{},{"bold":true,"color":"#FFFFFF","fill":"#1F4E79","align":"center","wrap":true,"borderBottom":"1px solid #BFBFBF"},{"align":"right"},{"align":"right","color":"#FF0000"},{"bold":true,"fontSize":16},{"borderTop":"1px solid #BFBFBF"}],
        "cellStyles":[[4],[1,1,1,1],[0,0,2],[5,0,3],null],
        "baseFontSize":11,"colWidths":[89,196,100,0],"defaultColWidth":64,
        "rowHeights":{"0":37,"1":48},"defaultRowHeight":20,"merges":[[0,0,0,2]],"gridlines":true}}"""

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                MockResponse.Builder().addHeader("Content-Type", "application/json")
                    .body(if (request.url.encodedPath.endsWith("xlsx-sheet")) styled else """{"ok":true,"data":{}}""").build()
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "t")
    }

    @After
    fun stop() = server.close()

    private fun shown(tag: String) = composeRule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun textShown(text: String) = composeRule.onAllNodesWithText(text, substring = true, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
    private fun width(tag: String): Dp = composeRule.onNodeWithTag(tag).getUnclippedBoundsInRoot().let { it.right - it.left }
    private fun tagText(tag: String): String =
        composeRule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config
            .getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() }.joinToString("") { it.text }

    private val xlsxTab = WorkspaceTab(
        id = "editor:book.xlsx", type = "editor", title = "book.xlsx", projectId = "proj",
        metadata = buildJsonObject { put("filePath", JsonPrimitive("book.xlsx")); put("projectName", JsonPrimitive("proj")) },
    )

    @Test
    fun `the server's look fields are read`() = runBlocking {
        val sheet = model.api!!.xlsxSheet("proj", "book.xlsx", 0)
        assertEquals("£1,234.50", sheet.display?.get(2)?.get(2))
        assertEquals("#1F4E79", sheet.styles?.get(1)?.fill)
        assertEquals(16.0, sheet.styles?.get(4)?.fontSize)
        assertEquals(listOf(89.0, 196.0, 100.0, 0.0), sheet.colWidths)
        assertEquals(mapOf(0 to 37.0, 1 to 48.0), sheet.rowHeights)
        assertEquals(listOf(listOf(0, 0, 0, 2)), sheet.merges)
        assertEquals(true, sheet.gridlines)
    }

    @Test
    fun `a phone draws formatted text, merged areas and hidden columns, and a tapped cell opens its value`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { PhoneFileTabHost(model = model, tab = xlsxTab) }
        }
        composeRule.waitUntil(5_000) { shown("phone-xlsx-cell-C3") }
        assertFalse(textShown("Tap a cell"))
        assertTrue(textShown("£1,234.50"))
        assertFalse("the stored value is not what the cell shows", textShown("1234.5"))
        // A1:C1 is one area from A1; the cells it covers and the hidden column D are not drawn.
        assertEquals(385.dp, width("phone-xlsx-cell-A1"))
        assertFalse(shown("phone-xlsx-cell-B1"))
        assertFalse(shown("phone-xlsx-cell-D3"))
        assertEquals(100.dp, width("phone-xlsx-cell-C3"))

        composeRule.onNodeWithTag("phone-xlsx-cell-C3").performClick()
        composeRule.waitUntil(2_000) { shown("phone-xlsx-cell-popover") }
        assertEquals("C3", tagText("phone-xlsx-cell-ref"))
        assertEquals("£1,234.50", tagText("phone-xlsx-cell-value"))
        assertTrue(shown("phone-xlsx-cell-raw"))
        assertTrue(textShown("1234.5"))

        // The same cell again closes it; another moves it; Close closes it.
        composeRule.onNodeWithTag("phone-xlsx-cell-C3").performClick()
        composeRule.waitUntil(2_000) { !shown("phone-xlsx-cell-popover") }
        composeRule.onNodeWithTag("phone-xlsx-cell-B3").performClick()
        composeRule.waitUntil(2_000) { shown("phone-xlsx-cell-popover") }
        assertEquals("Acme Widgets Ltd", tagText("phone-xlsx-cell-value"))
        assertFalse(shown("phone-xlsx-cell-raw"))
        composeRule.onNodeWithTag("phone-xlsx-cell-close").performClick()
        composeRule.waitUntil(2_000) { !shown("phone-xlsx-cell-popover") }

        // An empty cell says so.
        composeRule.onNodeWithTag("phone-xlsx-cell-B4").performClick()
        composeRule.waitUntil(2_000) { textShown("Empty cell") }
    }

    @Test
    fun `the zoom picker scales the grid and the sheet tabs stay`() {
        // The picker's list is a Popup, which needs resources this test run does not load: the pick goes to the controller.
        val api = model.api!!
        val controller = PhoneXlsxController({ s -> api.xlsxSheet("proj", "book.xlsx", s) }, model.scope)
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { PhoneXlsxViewer(controller) }
        }
        controller.start()
        composeRule.waitUntil(5_000) { shown("phone-xlsx-cell-C3") }
        assertTrue(shown("phone-xlsx-zoom") && textShown("100%"))
        composeRule.runOnIdle { controller.setZoom(2.0) }
        composeRule.waitUntil(2_000) { textShown("200%") && width("phone-xlsx-cell-C3") == 200.dp }
        assertEquals(178.dp, width("phone-xlsx-cell-A2"))
        assertTrue(shown("phone-xlsx-sheet-0") && shown("phone-xlsx-sheet-1"))
        assertTrue(textShown("Invoices") && textShown("Notes"))
    }

    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h1280dp")
    fun `a tablet's xlsx tab opens the same workbook preview`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { FileBody(model, xlsxTab) }
        }
        composeRule.waitUntil(5_000) { shown("phone-xlsx-cell-C3") }
        assertTrue(textShown("£1,234.50"))
        assertEquals(385.dp, width("phone-xlsx-cell-A1"))
        composeRule.onNodeWithTag("phone-xlsx-cell-C4").performClick()
        composeRule.waitUntil(2_000) { shown("phone-xlsx-cell-popover") }
        assertEquals("(12.50)", tagText("phone-xlsx-cell-value"))
        assertTrue(textShown("-12.5"))
    }

    private val csv = "Id,Customer name,Net\n1,Acme Widgets Ltd,\"1,234.50\"\n2,Bo,-12\n"

    @Test
    fun `a phone's CSV columns are sized to their content`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = true) { FileCsvView(csv, wrap = false) }
        }
        composeRule.waitUntil(5_000) { shown(CSV_CELL_TAG + 1) }
        val id = composeRule.onAllNodesWithTag(CSV_CELL_TAG + 0)[0].getUnclippedBoundsInRoot().let { it.right - it.left }
        val name = composeRule.onAllNodesWithTag(CSV_CELL_TAG + 1)[0].getUnclippedBoundsInRoot().let { it.right - it.left }
        assertEquals(64f, id.value, 1.5f)
        assertTrue("a long name widens its column: $name", name > 100.dp && name < 360.dp)
        assertTrue(textShown("1,234.50"))
    }

    @Test
    @Config(sdk = [34], qualifiers = "w800dp-h1280dp")
    fun `a tablet's CSV table no longer gives every column 150`() {
        composeRule.setContent {
            PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) { FileCsvView(csv, wrap = false) }
        }
        composeRule.waitUntil(5_000) { shown(CSV_CELL_TAG + 2) }
        val widths = (0..2).map { c -> composeRule.onAllNodesWithTag(CSV_CELL_TAG + c)[0].getUnclippedBoundsInRoot().let { it.right - it.left } }
        assertTrue(widths.toString(), widths.none { it == 150.dp })
        assertTrue(widths.toString(), widths[1] > widths[0])
    }
}
