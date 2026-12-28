package dev.ohmyoops.ppm.app.ui.assistant

import android.app.Application
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import dev.ohmyoops.ppm.app.AppModel
import dev.ohmyoops.ppm.app.withComposeActivity
import dev.ohmyoops.ppm.client.ApiClient
import dev.ohmyoops.ppm.design.BuiltInThemes
import dev.ohmyoops.ppm.design.PpmThemeProvider
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.test.StandardTestDispatcher
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A card's text files and office documents, against a fake server that counts every request. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w900dp-h1200dp-xxhdpi")
class CardFileDocumentsUiTest {
    private val compose = createComposeRule(StandardTestDispatcher())

    @get:Rule
    val rules: RuleChain = withComposeActivity(compose)

    private val server = MockWebServer()
    private lateinit var model: AppModel
    private val asked = CopyOnWriteArrayList<String>()
    private val id = "0123456789abcdef0123456789abcdef"
    @Volatile private var name = "notes.md"
    @Volatile private var size = 100L
    @Volatile private var body = ""
    @Volatile private var opened = """{"projectName":"demo","filePath":"out/report.docx"}"""

    private fun json(code: Int, body: String) = MockResponse.Builder().code(code).addHeader("Content-Type", "application/json").body(body).build()

    @Before
    fun setUp() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked += request.method + " " + request.target
                val path = request.url.encodedPath
                return when {
                    path.endsWith("/info") -> json(200, """{"ok":true,"data":{"file":{"id":"$id","name":"$name","size":$size,"kind":"other","mime":"application/octet-stream","sha256":"s"},"createdAt":1}}""")
                    path.endsWith("/open") -> json(200, """{"ok":true,"data":$opened}""")
                    path == "/api/card-files/$id" -> MockResponse.Builder().code(200).body(body).build()
                    path.endsWith("/docx-html") -> json(200, """{"ok":true,"data":{"html":"<p>Quarterly</p>"}}""")
                    else -> json(404, """{"ok":false,"error":"Not found"}""")
                }
            }
        }
        server.start()
        model = AppModel(ApplicationProvider.getApplicationContext<Application>())
        model.api = ApiClient(server.url("/"), "secret")
    }

    @After
    fun tearDown() = server.close()

    private fun show() = compose.setContent {
        PpmThemeProvider(theme = BuiltInThemes.auroraDark, mobile = false) {
            CardFileViewer(model, model.api!!, id, onClose = {})
        }
    }

    private fun present(matcher: androidx.compose.ui.test.SemanticsMatcher) =
        compose.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitFor(matcher: androidx.compose.ui.test.SemanticsMatcher) = compose.waitUntil(10_000) { compose.waitForIdle(); present(matcher) }

    /** Gives anything the page might fetch the time to reach the server. */
    private fun settle() = repeat(20) { compose.waitForIdle(); Thread.sleep(25) }

    private val fileOnly get() = listOf("GET /api/card-files/$id/info", "GET /api/card-files/$id")

    @Test
    fun `markdown is drawn from the card's bytes and none of its pictures are fetched`() {
        val outside = server.url("/outside.png").toString()
        body = "# Heading\n\n![a]($outside) ![b][ref] ![c](docs/p.png) ![d](/api/fs/raw?path=/etc/passwd)\n\n<img src=\"$outside\">\n\n[ref]: $outside\n"
        show()
        waitFor(hasTestTag("card-file-markdown"))
        waitFor(hasText("Heading", substring = true))
        settle()
        assertEquals(fileOnly, asked.toList())
        compose.onNode(hasTestTag("card-file-source-toggle"), useUnmergedTree = true).performClick()
        waitFor(hasTestTag("card-file-code"))
        assertTrue(!present(hasTestTag("card-file-markdown")))
    }

    @Test
    fun `an html file is previewed in the locked web view with its source one press away`() {
        name = "page.html"
        body = "<p>hi</p><img src=\"" + server.url("/outside.png") + "\">"
        show()
        waitFor(hasTestTag("card-file-html"))
        settle()
        assertEquals(fileOnly, asked.toList())
        assertTrue(webViewBlocksNetwork())
        compose.onNode(hasTestTag("card-file-source-toggle"), useUnmergedTree = true).performClick()
        waitFor(hasTestTag("card-file-code"))
    }

    private fun webViewBlocksNetwork(): Boolean {
        fun find(view: View): WebView? = view as? WebView
            ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        var web: WebView? = null
        compose.waitUntil(5_000) {
            // The viewer is a dialog, so there is more than one root.
            web = compose.onAllNodes(isRoot()).fetchSemanticsNodes()
                .firstNotNullOfOrNull { find((it.root as ViewRootForTest).view.rootView) }
            web != null
        }
        return web!!.settings.blockNetworkLoads
    }

    @Test
    fun `text that turns out longer than the limit is not shown`() {
        name = "big.txt"
        body = "x".repeat(2 * 1024 * 1024 + 1)
        show()
        waitFor(hasText("This file is too large to read here."))
    }

    @Test
    fun `a file listed over the limit is not even fetched`() {
        name = "big.log"
        size = 3L * 1024 * 1024
        show()
        waitFor(hasText("This file is too large to read here."))
        settle()
        assertEquals(listOf("GET /api/card-files/$id/info"), asked.toList())
    }

    @Test
    fun `a word document opens by the path the server answers`() {
        name = "report.docx"
        show()
        waitFor(hasTestTag("card-file-docx"))
        assertTrue(asked.contains("POST /api/card-files/$id/open"))
        assertTrue(asked.any { it.startsWith("GET /api/project/demo/files/docx-html") })
    }

    @Test
    fun `a document outside any project is read by its absolute path`() {
        name = "report.docx"
        opened = """{"projectName":null,"filePath":"/srv/out/report.docx"}"""
        show()
        waitFor(hasTestTag("card-file-docx"))
        assertTrue(asked.any { it.startsWith("GET /api/fs/docx-html") })
    }

    @Test
    fun `PPM's own copy is saved as a download instead`() {
        name = "report.docx"
        opened = """{"projectName":null,"filePath":"/home/u/.ppm/uploads/card-files/$id/report.docx"}"""
        show()
        waitFor(hasText("PPM's copy of this file cannot be previewed yet."))
    }

    @Test
    fun `a file with no viewer still says so`() {
        name = "bundle.zip"
        show()
        waitFor(hasText("This file has no preview in the browser."))
    }
}
